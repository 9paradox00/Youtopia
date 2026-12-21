package io.github.smarttubemobile.data

import com.liskovsoft.mediaserviceinterfaces.CommentsService
import com.liskovsoft.mediaserviceinterfaces.ContentService
import com.liskovsoft.mediaserviceinterfaces.MediaItemService
import com.liskovsoft.mediaserviceinterfaces.data.CommentItem
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.mediaserviceinterfaces.data.SponsorSegment
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Feeds, search and what else there is to know about a video, from the core. */
class YouTubeRepository(
    private val content: ContentService,
    private val mediaItems: MediaItemService,
    private val comments: CommentsService,
) {
    private val detailsLock = Mutex()
    private var lastDetails: Pair<String, VideoDetails>? = null

    /**
     * Recommendations, empty for a guest: YouTube has none without an account.
     *
     * The core goes on to load up to 50 pages of groups unless stopped, so this stops once there are
     * [HOME_VIDEOS]. More come from [FeedGroup.next].
     */
    fun home(): Flow<List<FeedGroup>> {
        var count = 0
        return content.homeObserve.asCoreFlow()
            .map { groups -> groups.mapNotNull { it?.toFeedGroup() } }
            .transformWhile { groups ->
                emit(groups)
                count += groups.sumOf { it.videos.size }
                count < HOME_VIDEOS
            }
    }

    /** The newest first, empty for a guest. */
    fun subscriptions(): Flow<List<FeedGroup>> = flow {
        emit(listOfNotNull(content.subscriptionsObserve.awaitCore()?.toFeedGroup()))
    }

    fun search(query: String): Flow<List<FeedGroup>> = flow {
        val groups = content.getSearchObserve(query).awaitCore().orEmpty().filterNotNull()
        // The title of the first group only repeats the query.
        emit(groups.mapIndexed { index, group -> group.toFeedGroup(if (index == 0) null else group.title) })
    }

    /** For an empty query, the previous queries. */
    suspend fun suggestions(query: String): List<String> =
        content.getSearchTagsObserve(query).awaitCore().orEmpty().filterNotNull()

    /** Both the player and its screen need them, so the last ones are kept. */
    suspend fun details(videoId: String): VideoDetails = detailsLock.withLock {
        lastDetails?.takeIf { (id, _) -> id == videoId }?.second
            ?: loadDetails(videoId).also { lastDetails = videoId to it }
    }

    private suspend fun loadDetails(videoId: String): VideoDetails {
        val metadata = mediaItems.getMetadataObserve(videoId).awaitCore() ?: return VideoDetails()
        val suggested = metadata.suggestions.orEmpty().filterNotNull()
            .flatMap { it.mediaItems.orEmpty() }.mapNotNull { it?.toVideo() }
        // The one YouTube itself would play next has less told about it than the same one among the suggestions.
        val next = metadata.nextVideo?.toVideo()?.let { next -> suggested.find { it.id == next.id } ?: next }
        return VideoDetails(
            description = metadata.description?.takeIf { it.isNotBlank() },
            chapters = metadata.chapters.orEmpty().filterNotNull()
                .filter { it.startTimeMs >= 0 }
                .map { Chapter(it.title.orEmpty(), it.startTimeMs) }
                .distinctBy { it.startMs }
                .sortedBy { it.startMs },
            related = (listOfNotNull(next) + suggested).distinctBy { it.id }
                .filter { it.id != videoId && !it.isShorts && it.title.isNotBlank() },
            commentsKey = metadata.commentsKey,
        )
    }

    /** @param key from [VideoDetails.commentsKey], [CommentPage.nextKey] or [Comment.repliesKey] */
    suspend fun comments(key: String): CommentPage {
        val group = comments.getCommentsObserve(key).awaitCore()
        return CommentPage(
            // Replies begin with an empty one: it stands for the comment they belong to.
            comments = group?.comments.orEmpty().mapNotNull { it?.toComment() },
            nextKey = group?.nextCommentsKey,
        )
    }

    private fun CommentItem.toComment(): Comment? = Comment(
        id = id ?: return null,
        text = message?.trim()?.takeIf { it.isNotEmpty() } ?: return null,
        author = authorName?.takeIf { it.isNotBlank() },
        authorPhotoUrl = authorPhoto,
        date = publishedDate,
        likes = likeCount?.takeIf { it.isNotBlank() && it != "0" },
        replies = replyCount,
        repliesKey = nestedCommentsKey?.takeUnless { isEmpty },
    )

    /**
     * Null if there's none. The core takes it from what it has got to play the video, so this is quick for the one that's
     * playing.
     */
    suspend fun storyboard(videoId: String): Storyboard? {
        val storyboard = mediaItems.getStoryboardObserve(videoId).awaitCore() ?: return null
        // To be asked for before any URL: the core needs it for them.
        val size = storyboard.groupSize
        if (minOf(size.durationEachMS, size.colCount, size.rowCount, size.width, size.height) <= 0) return null
        return Storyboard(
            frameMs = size.durationEachMS.toLong(),
            columns = size.colCount,
            rows = size.rowCount,
            frameWidth = size.width,
            frameHeight = size.height,
            sheetUrl = storyboard::getGroupUrl,
        )
    }

    /** The parts to skip, in order, empty if nobody has marked any. */
    suspend fun skipSegments(videoId: String): List<SkipSegment> =
        mediaItems.getSponsorSegmentsObserve(videoId, SkipCategory.entries.map { it.id }.toSet())
            .awaitCore().orEmpty()
            .mapNotNull { segment ->
                val category = SkipCategory.entries.find { it.id == segment?.category }
                if (segment == null || category == null || segment.action != SponsorSegment.ACTION_SKIP) null
                else SkipSegment(segment.startMs, segment.endMs, category)
            }
            .filter { it.endMs > it.startMs }
            .sortedBy { it.startMs }

    private fun MediaGroup.toFeedGroup(title: String? = this.title): FeedGroup = FeedGroup(
        title = title?.takeIf { it.isNotBlank() },
        videos = mediaItems.orEmpty().mapNotNull { it?.toVideo() },
        next = nextPageKey?.let { { content.continueGroupObserve(this).awaitCore()?.toFeedGroup(title) } },
    )

    /** Null for channels, playlists and YouTube's own hints, which come among the videos. */
    private fun MediaItem.toVideo(): Video? {
        val id = videoId ?: return null
        return Video(
            id = id,
            title = title.orEmpty(),
            author = author?.takeIf { it.isNotBlank() },
            subtitle = secondTitle?.toString()?.replace(WIDE_GAP, " • ")?.takeIf { it.isNotBlank() },
            thumbnailUrl = cardImageUrl,
            badge = badgeText?.takeIf { it.isNotBlank() },
            isLive = isLive,
            isShorts = isShorts,
            progress = percentWatched.takeIf { it > 0 }?.let { it.coerceAtMost(100) / 100f },
        )
    }

    private companion object {
        const val HOME_VIDEOS = 60

        /** The core puts it between the parts of a subtitle on some feeds. */
        val WIDE_GAP = Regex(" +\u00A0 +")
    }
}
