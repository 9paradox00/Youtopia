package io.github.smarttubemobile.data

import com.liskovsoft.mediaserviceinterfaces.CommentsService
import com.liskovsoft.mediaserviceinterfaces.ContentService
import com.liskovsoft.mediaserviceinterfaces.MediaItemService
import com.liskovsoft.mediaserviceinterfaces.data.CommentItem
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata
import com.liskovsoft.mediaserviceinterfaces.data.SponsorSegment
import com.liskovsoft.youtubeapi.service.data.YouTubeMediaItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Feeds, search and what else there is to know about a video, from the core.
 *
 * @param account the selected account's id, null without one: YouTube tells them different things
 */
class YouTubeRepository(
    private val content: ContentService,
    private val mediaItems: MediaItemService,
    private val comments: CommentsService,
    private val account: () -> Int? = { null },
) : MarkService {
    private val detailsLock = Mutex()
    private var lastDetails: Pair<Any, VideoDetails>? = null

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

    /**
     * New ones from the subscriptions first, if there's an account, then the ones YouTube shows to everybody. The core
     * asks for each of them separately, so it takes a few seconds.
     */
    fun shorts(): Flow<List<FeedGroup>> = content.shortsObserve.asCoreFlow().map { listOf(it.toFeedGroup()) }

    /** What the account has watched, the last first. */
    fun history(): Flow<List<FeedGroup>> = flow {
        emit(listOfNotNull(content.historyObserve.awaitCore()?.toFeedGroup(title = null)))
    }

    /** Puts the video into the account's history, or changes how far it's been watched. */
    suspend fun tellWatched(videoId: String, positionMs: Long) {
        // For the core zero means watched to the end.
        mediaItems.updateHistoryPositionObserve(videoId, maxOf(positionMs, 3000) / 1000f).awaitCore()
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
        val key = videoId to account()
        lastDetails?.takeIf { it.first == key }?.second
            ?: loadDetails(videoId).also { lastDetails = key to it }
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
            channel = metadata.channelId?.let { id ->
                Channel(
                    id = id,
                    name = metadata.author?.takeIf { it.isNotBlank() } ?: return@let null,
                    avatarUrl = metadata.authorImageUrl,
                    subscribers = metadata.subscriberCount?.takeIf { it.isNotBlank() },
                    // For a guest the core tells of subscriptions of its own, which YouTube knows nothing of.
                    isSubscribed = metadata.isSubscribed && account() != null,
                )
            },
            likes = metadata.likeCount?.takeIf { it.isNotBlank() && it != "0" },
            isLiked = metadata.isLiked,
        )
    }

    private val MediaItemMetadata.isLiked get() = likeStatus == MediaItemMetadata.LIKE_STATUS_LIKE

    /**
     * The channel's sections: its videos, streams, Shorts and playlists. A few pages of them are enough, the core would
     * go on for long.
     */
    fun channel(id: String): Flow<List<FeedGroup>> = content.getChannelObserve(id).asCoreFlow()
        .take(CHANNEL_PAGES)
        .map { groups -> groups.mapNotNull { it?.toFeedGroup() } }

    override suspend fun marks(videoId: String): VideoMarks? =
        mediaItems.getMetadataObserve(videoId).awaitCore()?.let { VideoMarks(it.isLiked, it.isSubscribed) }

    override suspend fun setLiked(videoId: String, isLiked: Boolean) {
        val item = YouTubeMediaItem().also { it.videoId = videoId }
        (if (isLiked) mediaItems.setLikeObserve(item) else mediaItems.removeLikeObserve(item)).awaitCore()
    }

    override suspend fun setSubscribed(channelId: String, isSubscribed: Boolean) {
        (if (isSubscribed) mediaItems.subscribeObserve(channelId) else mediaItems.unsubscribeObserve(channelId)).awaitCore()
    }

    override suspend fun toggleCommentLike(key: String) {
        comments.toggleLikeObserve(key).awaitCore()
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
        isLiked = isLiked,
        likeKey = nestedCommentsKey,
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
            watched = toWatchPosition(),
        )
    }

    /** Of some feeds YouTube tells the second, of others just the percentage. */
    private fun MediaItem.toWatchPosition(): WatchPosition? {
        val durationMs = durationMs
        if (percentWatched <= 0 || durationMs <= 0) return null
        val positionMs = startTimeSeconds.takeIf { it > 0 && percentWatched < 100 }?.let { it * 1000L }
            ?: (durationMs * percentWatched.coerceAtMost(100) / 100)
        return WatchPosition(positionMs, durationMs, atMs = System.currentTimeMillis())
    }

    private companion object {
        const val HOME_VIDEOS = 60
        const val CHANNEL_PAGES = 3

        /** The core puts it between the parts of a subtitle on some feeds. */
        val WIDE_GAP = Regex(" +\u00A0 +")
    }
}
