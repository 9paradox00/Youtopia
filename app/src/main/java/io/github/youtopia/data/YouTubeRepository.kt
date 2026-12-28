package io.github.youtopia.data

import com.liskovsoft.mediaserviceinterfaces.CommentsService
import com.liskovsoft.mediaserviceinterfaces.ContentService
import com.liskovsoft.mediaserviceinterfaces.LiveChatService
import com.liskovsoft.mediaserviceinterfaces.MediaItemService
import com.liskovsoft.mediaserviceinterfaces.data.CommentItem
import com.liskovsoft.mediaserviceinterfaces.data.FeedbackEndpoint
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemStoryboard
import com.liskovsoft.mediaserviceinterfaces.data.SponsorSegment
import com.liskovsoft.youtubeapi.service.data.YouTubeMediaItem
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive

/**
 * Feeds, search and what else there is to know about a video, from the core.
 *
 * @param account the selected account's id, null without one: YouTube tells them different things
 * @param commentCount see [CommentCounts.of]
 */
class YouTubeRepository(
    private val content: ContentService,
    private val mediaItems: MediaItemService,
    private val comments: CommentsService,
    private val chats: LiveChatService,
    private val account: () -> Int? = { null },
    private val commentCount: (videoId: String) -> String? = { null },
) : MarkService {
    private val detailsLock = Mutex()
    private val lastDetails = object : LinkedHashMap<Any, VideoDetails>() {
        override fun removeEldestEntry(eldest: Map.Entry<Any, VideoDetails>) = size > MAX_DETAILS
    }

    /**
     * Recommendations, empty for a guest: YouTube has none without an account. See [GuestHome].
     *
     * The core goes on to load up to 50 pages of groups unless stopped, so this stops once there are
     * [HOME_VIDEOS]. More come from [FeedGroup.next].
     */
    fun home(): Flow<List<FeedGroup>> {
        var count = 0
        return content.homeObserve.asCoreFlow()
            .map { groups -> groups.mapNotNull { it?.toFeedGroup(isRecommended = true) } }
            .transformWhile { groups ->
                emit(groups)
                count += groups.sumOf { it.videos.size }
                count < HOME_VIDEOS
            }
    }

    /** Popular with everybody: music, games and sports. YouTube has no feed for all of it at once. */
    suspend fun popular(): List<FeedGroup> = coroutineScope {
        val feeds = listOf(content.musicObserve, content.gamingObserve, content.sportsObserve)
            .map { async { attempt { it.awaitCore().orEmpty().mapNotNull { group -> group?.toFeedGroup(title = null) } } } }
            .awaitAll()
        if (feeds.all { it.isFailure }) feeds.first().getOrThrow()

        val groups = feeds.map { feed -> feed.getOrDefault(emptyList()).filter { group -> group.videos.any { !it.isLive } } }
        val videos = mixed(groups.map { feed -> feed.flatMap { it.videos }.filter { !it.isLive && !it.isShorts } })
        listOf(FeedGroup(title = null, videos, next = null)) +
            // The rest of each comes after all of that.
            mixed(groups).filter { it.next != null }.map { FeedGroup(title = null, emptyList(), it.next) }
    }

    /** What YouTube shows beside the video. */
    suspend fun related(videoId: String): List<Video> =
        mediaItems.getMetadataObserve(videoId).awaitCore()?.related(videoId).orEmpty()

    /** The newest first, empty for a guest. */
    fun subscriptions(): Flow<List<FeedGroup>> = flow {
        emit(listOfNotNull(content.subscriptionsObserve.awaitCore()?.toFeedGroup()))
    }

    /** The videos from the subscriptions that can be watched already, page by page, the newest first but for streams. */
    fun uploads(): Flow<List<Video>> = flow {
        var page = content.subscriptionsObserve.awaitCore()
        while (page != null) {
            emit(page.mediaItems.orEmpty().filter { it?.isUpcoming == false }.mapNotNull { it?.toVideo() })
            page = if (page.nextPageKey == null) null else content.continueGroupObserve(page).awaitCore()
        }
    }

    /** How old the same videos are, page by page. Null where YouTube doesn't tell. */
    fun uploadAges(): Flow<Map<String, Duration?>> = flow {
        var page = UploadRequests.page(null)
        while (page != null) {
            emit(page.mediaItems.orEmpty().mapNotNull { item -> item?.videoId?.let { it to ageOf(item.secondTitle?.toString()) } }.toMap())
            page = page.nextPageKey?.let(UploadRequests::page)
        }
    }.flowOn(Dispatchers.IO)

    /** The videos of the channel page by page, the newest first. There are no pages if YouTube doesn't tell. */
    fun videosOf(channelId: String): Flow<List<Video>> = flow {
        var page = withContext(Dispatchers.IO) { UploadRequests.ofChannel(channelId) }
        while (page != null) {
            emit(page.mediaItems.orEmpty().filter { it?.isUpcoming == false }.mapNotNull { it?.toVideo() })
            page = if (page.nextPageKey == null) null else content.continueGroupObserve(page).awaitCore()
        }
    }

    /** Those with new videos first, then the ones the user has looked at last. Empty for a guest. */
    suspend fun subscribedChannels(): List<SubscribedChannel> =
        content.subscribedChannelsByLastViewedObserve.awaitCore()?.mediaItems.orEmpty()
            .mapNotNull { it?.toSubscribedChannel() }
            .distinctBy { it.key }
            .sortedByDescending { it.hasNew }

    /**
     * New ones from the subscriptions first, if there's an account, then the ones YouTube shows to everybody.
     *
     * @param page see [QuickClient.page]
     */
    fun shorts(hasAccount: Boolean, page: suspend (token: String?) -> ShortsPage): Flow<List<FeedGroup>> = channelFlow {
        val others = async { shortsPage(null, page) }
        // Without them the others will do.
        val subscribed = if (hasAccount) attempt { subscribedShorts() }.getOrDefault(emptyList()) else emptyList()
        if (subscribed.isNotEmpty()) send(listOf(FeedGroup(title = null, subscribed, next = null)))
        val more = others.await()
        if (more != null) send(listOf(more)) else usualShorts().collect { send(it) }
    }

    /** Null if YouTube doesn't tell of any of them. */
    private suspend fun shortsPage(token: String?, page: suspend (token: String?) -> ShortsPage): FeedGroup? = coroutineScope {
        val found = page(token)
        val videos = found.entries.map { entry ->
            async(Dispatchers.IO) {
                attempt { QuickRequests.details(entry.id, entry.params, entry.pictureUrl) }.getOrNull()?.let { item -> item.toVideo()?.copy(dismissal = item.toDismissal(), isRecommended = true) }
            }
        }.awaitAll().filterNotNull()
        if (videos.isEmpty()) null else FeedGroup(title = null, videos, next = found.next?.let { { shortsPage(it, page) } })
    }

    /** The core's way: it asks for each of them separately, so it takes a few seconds. Advertising comes among them. */
    private fun usualShorts(): Flow<List<FeedGroup>> = content.shortsObserve.asCoreFlow().map { listOf(it.toFeedGroup(isRecommended = true)) }

    /** Both in no order, those from the subscriptions among the others. They come all at once. Only for when [EndlessShorts] has no other way. */
    fun anyShorts(): Flow<List<FeedGroup>> = flow {
        val groups = mutableListOf<FeedGroup>()
        usualShorts().catch { if (groups.isEmpty()) throw it }.collect { groups += it }
        val videos = mixed(groups.map { it.videos.shuffled() }.shuffled())
        emit(listOf(FeedGroup(title = null, videos, next = groups.firstNotNullOfOrNull { it.next })))
    }

    /** Only the new ones from the subscriptions. */
    suspend fun subscribedShorts(): List<Video> = withContext(Dispatchers.IO) { QuickRequests.subscribed()?.toFeedGroup(isRecommended = true)?.videos.orEmpty() }

    /** What the account has watched, the last first. */
    fun history(): Flow<List<FeedGroup>> = flow {
        emit(listOfNotNull(content.historyObserve.awaitCore()?.toFeedGroup(title = null)))
    }

    /** The same page by page, from any on. Null if YouTube doesn't give it. */
    suspend fun historyPage(token: String?): HistoryPage? {
        val page = if (token == null) content.historyObserve.awaitCore() else withContext(Dispatchers.IO) { HistoryRequests.page(token) }
        return page?.let { HistoryPage(it.mediaItems.orEmpty().mapNotNull { item -> item?.toVideo() }, it.nextPageKey) }
    }

    /** The account's own and those it has saved. All of them come at once, or page by page if there are many. */
    fun playlists(): Flow<List<Playlist>> = flow {
        var group = content.playlistsObserve.awaitCore()
        var all = emptyList<Playlist>()
        for (page in 1..PLAYLIST_PAGES) {
            val more = group?.mediaItems.orEmpty().mapNotNull { it?.toPlaylist() }
            all = (all + more).distinctBy { it.id }
            emit(all)
            if (more.isEmpty() || group?.nextPageKey == null) break
            group = content.continueGroupObserve(group).awaitCore()
        }
    }

    /** The videos in their order. */
    fun playlist(playlist: Playlist): Flow<List<FeedGroup>> {
        // The core opens it the way it opens a channel.
        val item = YouTubeMediaItem().also {
            it.channelId = playlist.browseId
            it.params = playlist.params
        }
        return content.getChannelObserve(item).asCoreFlow()
            .map { groups -> groups.mapNotNull { it?.toFeedGroup(title = null) } }
    }

    override suspend fun playlistsFor(videoId: String): List<PlaylistMark>? =
        mediaItems.getPlaylistsInfoObserve(videoId).awaitCore()?.mapNotNull { info ->
            PlaylistMark(info?.playlistId ?: return@mapNotNull null, info.title.orEmpty(), info.isSelected)
        }

    override suspend fun setInPlaylist(playlistId: String, video: Video, isIn: Boolean) {
        (
            if (isIn) mediaItems.addToPlaylistObserve(playlistId, video.toMediaItem())
            else mediaItems.removeFromPlaylistObserve(playlistId, video.id)
        ).awaitCore()
    }

    /**
     * Throws [Refused] if YouTube doesn't take it.
     *
     * @param video the first one in it, null to leave it empty
     * @return its id
     */
    suspend fun createPlaylist(title: String, video: Video?): String = withContext(Dispatchers.IO) {
        PlaylistRequests.create(title.trim(), listOfNotNull(video?.id))
    }

    /** Puts a [Playlist.isLocal] one on YouTube with all its videos, and leaves none on the phone. */
    suspend fun moveToYouTube(playlist: Playlist): String = withContext(Dispatchers.IO) {
        PlaylistRequests.create(playlist.title, PlaylistRequests.localVideos(playlist.id)).also { PlaylistRequests.removeLocal(playlist.id) }
    }

    /** Deletes one of the account's own, or takes one it has saved off its list. Throws [Refused] if YouTube doesn't. */
    suspend fun removePlaylist(playlist: Playlist) = withContext(Dispatchers.IO) { PlaylistRequests.remove(playlist.id) }

    /**
     * Only for an account. YouTube doesn't tell whether it has taken it.
     *
     * @param isChannel whether it's all of the video's channel that isn't wanted
     */
    suspend fun dismiss(dismissal: Dismissal, isChannel: Boolean) {
        val token = if (dismissal.panelId == null) dismissal.token.takeIf { !isChannel } else {
            val endpoint = object : FeedbackEndpoint {
                override fun getPanelId() = dismissal.panelId
                override fun getParams() = dismissal.params
            }
            // The second one is for the whole channel.
            mediaItems.getFeedbackTokensObserve(endpoint).awaitCore()?.getOrNull(if (isChannel) 1 else 0)
        }
        mediaItems.markAsNotInterestedObserve(token ?: throw AppException(AppError.Unknown)).awaitCore()
    }

    /** Puts the video into the account's history, or changes how far it's been watched. */
    suspend fun tellWatched(videoId: String, positionMs: Long) {
        // For the core zero means watched to the end. Its own way to tell would ask for the whole video anew, see CoreClients.
        runInterruptible(Dispatchers.IO) { CoreClients.tellWatched(videoId, maxOf(positionMs, 3000) / 1000f) }
    }

    fun search(query: String): Flow<List<FeedGroup>> = flow {
        // The core only escapes quotes for JSON: a backslash at the end would break the request.
        val groups = content.getSearchObserve(query.replace("\\", "\\\\")).awaitCore().orEmpty().filterNotNull()
        // The title of the first group only repeats the query.
        emit(groups.mapIndexed { index, group -> group.toFeedGroup(if (index == 0) null else group.title) })
    }

    /** What the selected account, or a guest, has searched for on this phone, the last one first. */
    suspend fun pastSearches(): List<String> = withContext(Dispatchers.IO) { PastSearches.all().map { it.replace("\\\\", "\\") }.distinct() }

    suspend fun forgetSearch(query: String) = withContext(Dispatchers.IO) { PastSearches.remove(query.replace("\\", "\\\\")) }

    /** Those on YouTube itself stay. */
    suspend fun forgetSearches() = withContext(Dispatchers.IO) { PastSearches.clear() }

    suspend fun suggestions(query: String): List<String> =
        content.getSearchTagsObserve(query).awaitCore().orEmpty().filterNotNull()

    /** Both the player and its screen need them, so the last ones are kept. */
    suspend fun details(videoId: String): VideoDetails = detailsLock.withLock {
        val key = videoId to account()
        lastDetails[key] ?: loadDetails(videoId).also { lastDetails[key] = it }
    }

    private suspend fun loadDetails(videoId: String): VideoDetails {
        val metadata = metadata(videoId) ?: throw AppException(AppError.Unknown)
        return VideoDetails(
            description = metadata.description?.takeIf { it.isNotBlank() },
            views = metadata.viewCount?.takeIf { it.isNotBlank() },
            published = metadata.publishedDate?.takeIf { it.isNotBlank() },
            chapters = metadata.chapters.orEmpty().filterNotNull()
                .filter { it.startTimeMs >= 0 }
                .map { Chapter(it.title.orEmpty(), it.startTimeMs) }
                .distinctBy { it.startMs }
                .sortedBy { it.startMs },
            related = metadata.related(videoId),
            commentsKey = metadata.commentsKey,
            comments = commentCount(videoId),
            chatKey = metadata.liveChatKey?.takeIf { metadata.isLive },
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
            video = metadata.title?.takeIf { it.isNotBlank() }?.let { title ->
                Video(
                    id = videoId,
                    title = title,
                    author = metadata.author?.takeIf { it.isNotBlank() },
                    subtitle = metadata.secondTitle?.toString()?.takeIf { it.isNotBlank() },
                    thumbnailUrl = pictureOf(videoId),
                    badge = metadata.badgeText?.takeIf { it.isNotBlank() },
                    isLive = metadata.isLive,
                )
            },
        )
    }

    private fun MediaItemMetadata.related(videoId: String): List<Video> {
        val suggested = suggestions.orEmpty().filterNotNull()
            .flatMap { it.mediaItems.orEmpty() }.mapNotNull { it?.toVideo()?.copy(dismissal = it.toDismissal()) }
        // The one YouTube itself would play next has less told about it than the same one among the suggestions.
        val next = nextVideo?.toVideo()?.let { next -> suggested.find { it.id == next.id } ?: next }
        return (listOfNotNull(next) + suggested).distinctBy { it.id }
            .filter { it.id != videoId && !it.isShorts && it.title.isNotBlank() }
            .map { it.copy(isRecommended = true) }
    }

    /** At times YouTube refuses for a few seconds, for which the core has nothing to return, and then answers again. */
    private suspend fun metadata(videoId: String): MediaItemMetadata? {
        for (pause in DETAILS_RETRY_PAUSES) {
            mediaItems.getMetadataObserve(videoId).awaitCore()?.let { return it }
            delay(pause)
        }
        return mediaItems.getMetadataObserve(videoId).awaitCore()
    }

    private val MediaItemMetadata.isLiked get() = likeStatus == MediaItemMetadata.LIKE_STATUS_LIKE

    /**
     * The channel's sections: its videos, streams, Shorts and playlists. A few pages of them are enough, the core would
     * go on for long.
     */
    fun channel(id: String): Flow<List<FeedGroup>> = content.getChannelObserve(id).asCoreFlow()
        .take(CHANNEL_PAGES)
        .map { groups -> groups.mapNotNull { it?.toFeedGroup() } }

    /**
     * The orders the channel's videos may be put in, like "Popular", the usual one first. Each has a title and no videos
     * yet, they come from [FeedGroup.next]. Empty if there's nothing to choose from.
     */
    suspend fun channelOrders(channel: Channel): List<FeedGroup> {
        val orders = content.getChannelSortingOptionsObserve(channel.id).awaitCore().orEmpty()
            .mapNotNull { it?.toFeedGroup(author = channel.name) }
            .filter { it.title != null && it.next != null }
        return if (orders.size > 1) orders else emptyList()
    }

    /** Videos of the channel only. */
    fun searchChannel(channel: Channel, query: String): Flow<List<FeedGroup>> = flow {
        // The core puts the query into JSON as it is: a quote in it would break the request.
        val escaped = JsonPrimitive(query).toString().removeSurrounding("\"")
        emit(listOfNotNull(content.getChannelSearchObserve(channel.id, escaped).awaitCore()?.toFeedGroup(title = null, author = channel.name)))
    }

    /**
     * The channel an address leads to, along with a video of it. Null if there's none, or if it has no videos: the core
     * tells of a channel only along with a video.
     *
     * @param name the channel's id, or "@" and what follows youtube.com/ in its address
     */
    suspend fun findChannel(name: String): Pair<Channel, String>? {
        val videos = channel(name).firstOrNull().orEmpty().flatMap { it.videos }
        return if (name.startsWith("@")) findChannel(videos) else findChannel(videos, isSure = true) { it.id == name }
    }

    /** @param videos of the channel */
    suspend fun findChannel(channel: SubscribedChannel, videos: List<Video>): Pair<Channel, String>? =
        findChannel(videos) { it.name == channel.name }

    /** @param isSure whether it can't be any other than [isIt] tells */
    private suspend fun findChannel(
        videos: List<Video>,
        isSure: Boolean = false,
        isIt: (Channel) -> Boolean = { false },
    ): Pair<Channel, String>? {
        // A video made together with others may be told of as theirs.
        val found = ArrayList<Pair<Channel, String>>()
        for (video in videos.take(CHANNEL_VIDEOS)) {
            val channel = details(video.id).channel ?: continue
            if (isIt(channel) || !isSure && found.any { it.first.id == channel.id }) return channel to video.id
            found += channel to video.id
        }
        return found.firstOrNull()?.takeIf { !isSure }
    }

    /** Null if YouTube doesn't tell. */
    suspend fun playlistTitle(id: String): String? =
        mediaItems.getMetadataObserve(null, id, 0, null).awaitCore()?.playlistInfo?.title?.takeIf { it.isNotBlank() }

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

    /**
     * The recent messages, then the new ones as they come, until cancelled.
     *
     * @param key from [VideoDetails.chatKey]
     */
    fun chat(key: String): Flow<ChatMessage> = chats.openLiveChatObserve(key).asCoreFlow().mapNotNull {
        // There's more in a chat than messages, and of some there's nothing left: the core drops channels' own emoji.
        val text = it.message?.trim()?.ifEmpty { null } ?: return@mapNotNull null
        ChatMessage(it.id ?: return@mapNotNull null, it.authorName, it.authorPhoto, text)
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

    /** Throws [Refused] if YouTube doesn't take it. */
    suspend fun sendComment(videoId: String, text: String): Comment = withContext(Dispatchers.IO) { CommentRequests.create(videoId, text) }

    /** @param parent the comment itself, also if it's to another reply. Throws [Refused] if YouTube doesn't take it. */
    suspend fun sendReply(videoId: String, parent: Comment, text: String): Comment = withContext(Dispatchers.IO) {
        CommentRequests.reply(videoId, parent.id, text)
    }

    /** Only the user's own one. Throws [Refused] if YouTube doesn't take it. */
    suspend fun changeComment(videoId: String, comment: Comment, text: String): Comment = withContext(Dispatchers.IO) {
        val changed = CommentRequests.update(videoId, comment.id, text)
        comment.copy(text = changed.text, date = changed.date ?: comment.date)
    }

    /** Only the user's own one. Throws [Refused] if YouTube doesn't do it. */
    suspend fun deleteComment(videoId: String, comment: Comment) = withContext(Dispatchers.IO) { CommentRequests.delete(videoId, comment.id) }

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

    /**
     * @param isRecommended whether YouTube has chosen the videos itself: elsewhere a dismissal does something else
     * @param author whose all the videos are, for where YouTube tells something else in place of the author
     */
    private fun MediaGroup.toFeedGroup(
        title: String? = this.title,
        isRecommended: Boolean = false,
        author: String? = null,
    ): FeedGroup = FeedGroup(
        title = title?.takeIf { it.isNotBlank() },
        videos = mediaItems.orEmpty().mapNotNull { item ->
            val video = item?.toVideo() ?: return@mapNotNull null
            video.copy(author = author ?: video.author, dismissal = if (isRecommended) item.toDismissal() else null, isRecommended = isRecommended)
        },
        next = nextPageKey?.let { { content.continueGroupObserve(this).awaitCore()?.toFeedGroup(title, isRecommended, author) } },
    )

    private fun MediaItem.toDismissal(): Dismissal? {
        val endpoint = feedbackEndpoint
        return when {
            endpoint?.panelId != null -> Dismissal(token = null, endpoint.panelId, endpoint.params)
            else -> feedbackToken?.let(::Dismissal)
        }
    }

    private fun MediaItem.toSubscribedChannel(): SubscribedChannel? {
        val name = title?.takeIf { it.isNotBlank() } ?: return null
        return SubscribedChannel(
            key = reloadPageKey ?: channelId ?: return null,
            name = name,
            avatarUrl = cardImageUrl,
            hasNew = hasNewContent(),
            videos = { content.getGroupObserve(this).awaitCore()?.toFeedGroup(title = null) },
        )
    }

    private fun MediaItem.toPlaylist(): Playlist? {
        if (videoId != null) return null
        val browseId = channelId ?: playlistId?.let { "VL$it" } ?: return null
        return Playlist(
            id = playlistId ?: browseId.removePrefix("VL"),
            title = title?.takeIf { it.isNotBlank() } ?: return null,
            browseId = browseId,
            params = params,
            thumbnailUrl = cardImageUrl,
            // The core puts it like this, whatever the language, for one that's still empty.
            note = badgeText?.takeIf { it.isNotBlank() && it != "0 videos" },
            isLocal = playlistId?.let(PlaylistRequests::isLocal) == true,
        )
    }

    /** The core remembers what it's told here, and has less to ask YouTube for. */
    private fun Video.toMediaItem(): MediaItem = YouTubeMediaItem().also {
        it.videoId = id
        it.title = title
        it.secondTitle = subtitle
        it.cardImageUrl = thumbnailUrl
        it.badgeText = badge
    }

    /** Null for channels, playlists and YouTube's own hints, which come among the videos. */
    private fun MediaItem.toVideo(): Video? {
        val id = videoId ?: return null
        return Video(
            id = id,
            title = title.orEmpty(),
            author = author?.takeIf { it.isNotBlank() },
            subtitle = secondTitle?.toString()?.replace(WIDE_GAP, Video.SUBTITLE_GAP)?.takeIf { it.isNotBlank() },
            thumbnailUrl = cardImageUrl,
            badge = badgeText?.takeIf { it.isNotBlank() },
            isLive = isLive,
            isShorts = isShorts,
            watched = toWatchPosition(),
            channelId = channelId?.takeIf { it.startsWith(CHANNEL_ID) },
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
        /** Those of the next Shorts are loaded in advance. */
        const val MAX_DETAILS = 6
        const val HOME_VIDEOS = 60
        const val CHANNEL_PAGES = 3
        const val CHANNEL_ID = "UC"
        const val CHANNEL_VIDEOS = 3
        const val PLAYLIST_PAGES = 10
        val DETAILS_RETRY_PAUSES = listOf(1.seconds, 3.seconds, 6.seconds)

        /** The core puts it between the parts of a subtitle on some feeds. */
        val WIDE_GAP = Regex(" +\u00A0 +")
    }
}

internal fun MediaItemStoryboard.toStoryboard(): Storyboard? {
    // To be asked for before any URL: the core needs it for them.
    val size = groupSize
    if (minOf(size.durationEachMS, size.colCount, size.rowCount, size.width, size.height) <= 0) return null
    return Storyboard(
        frameMs = size.durationEachMS.toLong(),
        columns = size.colCount,
        rows = size.rowCount,
        frameWidth = size.width,
        frameHeight = size.height,
        sheetUrl = ::getGroupUrl,
    )
}

/** The picture that every video has. */
fun pictureOf(videoId: String) = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
