package io.github.smarttubemobile.data

import android.util.Log
import com.liskovsoft.mediaserviceinterfaces.ServiceManager
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import com.liskovsoft.mediaserviceinterfaces.data.SponsorSegment
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import io.reactivex.Observable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.rx2.asFlow
import kotlinx.coroutines.rx2.awaitFirstOrNull
import kotlinx.coroutines.withContext

/**
 * The only way to the core for the rest of the app: turns its RxJava calls into coroutines.
 *
 * The core does its work on its own threads.
 */
class YouTubeRepository(
    private val service: ServiceManager = YouTubeServiceManager.instance(),
) {
    /**
     * Recommendations, empty without an account: YouTube has none for guests.
     *
     * The core goes on to load up to 50 pages of groups unless it's stopped, so this one stops at
     * [HOME_VIDEOS]. The rest comes from [FeedGroup.loadMore].
     */
    fun home(): Flow<List<FeedGroup>> = flow {
        var count = 0
        val pages = service.contentService.homeObserve.asFlow()
            .map { groups -> groups.filterNotNull().map { it.toFeedGroup() } }
            .transformWhile { groups ->
                emit(groups)
                count += groups.sumOf { it.videos.size }
                count < HOME_VIDEOS
            }
        pages.collect { emit(it) }
    }.flowOn(Dispatchers.Default)

    /** Newest first, empty without an account. */
    fun subscriptions(): Flow<List<FeedGroup>> = flow {
        emit(listOfNotNull(service.contentService.subscriptionsObserve.awaitOrNull()?.toFeedGroup()))
    }.flowOn(Dispatchers.Default)

    fun search(query: String): Flow<List<FeedGroup>> = flow {
        val groups = service.contentService.getSearchObserve(query).awaitOrNull().orEmpty().filterNotNull()
        // The title of the first group only repeats the query.
        emit(groups.mapIndexed { index, group -> group.toFeedGroup(if (index == 0) null else group.title) })
    }.flowOn(Dispatchers.Default)

    /** For an empty query these are the previous ones. */
    suspend fun suggestions(query: String): List<String> =
        service.contentService.getSearchTagsObserve(query).awaitOrNull().orEmpty()

    /**
     * Where to get the video from, for the player.
     *
     * The core asks YouTube on behalf of one of its apps (a TV, a browser and so on), here called a client. To some
     * of them YouTube only offers SABR, a protocol of its own that Media3 can't play, so this goes through the
     * clients until there's something else. The core then starts with the one that worked.
     *
     * @throws VideoUnavailableException if YouTube refuses to play it
     */
    suspend fun streams(videoId: String): VideoStreams = withContext(Dispatchers.Default) {
        var lowQuality: VideoStreams? = null
        for (attempt in 1..MAX_CLIENTS) {
            val info = service.mediaItemService.getFormatInfoObserve(videoId).awaitOrNull()
            // By now the core has tried all the clients itself.
            if (info == null || info.isUnplayable || !info.containsMedia()) {
                throw VideoUnavailableException(info?.playabilityReason)
            }

            val source = info.toSource()
            Log.d(TAG, "Client ${info.clientInfo?.clientName}: ${source?.javaClass?.simpleName ?: "nothing to play"}")
            if (source != null) {
                val streams = VideoStreams(source, info.isLive)
                if (source !is StreamSource.File) return@withContext streams
                lowQuality = lowQuality ?: streams
            }

            service.switchNextClientNow()
        }
        lowQuality ?: throw VideoUnavailableException(null)
    }

    /**
     * To be called when the streams have turned out not to work.
     *
     * @param havePlayed whether they did at first, then it may be enough to renew them
     */
    suspend fun dropStreams(havePlayed: Boolean) = withContext(Dispatchers.IO) {
        if (havePlayed) service.switchNextClient() else service.switchNextClientNow()
    }

    suspend fun description(videoId: String): String? =
        service.mediaItemService.getMetadataObserve(videoId).awaitOrNull()?.description?.takeIf { it.isNotBlank() }

    /** Parts to skip according to SponsorBlock users, empty if nobody has marked any. */
    suspend fun sponsorSegments(videoId: String): List<SkipSegment> =
        service.mediaItemService.getSponsorSegmentsObserve(videoId, SkipCategory.entries.map { it.id }.toSet())
            .awaitOrNull().orEmpty()
            .mapNotNull { segment ->
                val category = SkipCategory.entries.find { it.id == segment.category }
                if (category == null || segment.action != SponsorSegment.ACTION_SKIP) null
                else SkipSegment(segment.startMs, segment.endMs, category)
            }
            .filter { it.endMs > it.startMs }
            .sortedBy { it.startMs }

    private fun MediaItemFormatInfo.toSource(): StreamSource? = when {
        // For a stream that's on now the core makes a manifest that changes, which Media3 can only load itself.
        isLive && containsHlsUrl() -> StreamSource.Hls(hlsManifestUrl)
        isLive && containsDashUrl() -> StreamSource.DashUrl(dashManifestUrl)
        isLive -> null
        containsDashFormats() -> StreamSource.DashManifest(createMpdStream().use { it.readBytes() })
        containsHlsUrl() -> StreamSource.Hls(hlsManifestUrl)
        containsUrlFormats() -> createUrlList()?.firstOrNull()?.let { StreamSource.File(it) }
        else -> null
    }

    private fun MediaGroup.toFeedGroup(title: String? = this.title): FeedGroup = FeedGroup(
        title = title?.takeIf { it.isNotBlank() },
        videos = mediaItems.orEmpty().mapNotNull { it?.toVideo() },
        loadMore = nextPageKey?.let { { loadMore(this, title) } },
    )

    private suspend fun loadMore(group: MediaGroup, title: String?): FeedGroup? = withContext(Dispatchers.Default) {
        service.contentService.continueGroupObserve(group).awaitOrNull()?.toFeedGroup(title)
    }

    /** Null for channels, playlists and YouTube's own hints, which come among the videos. */
    private fun MediaItem.toVideo(): Video? {
        val id = videoId ?: return null
        return Video(
            id = id,
            title = title.orEmpty(),
            subtitle = secondTitle?.toString()?.replace(WIDE_GAP, " • ")?.takeIf { it.isNotBlank() },
            author = author?.takeIf { it.isNotBlank() },
            thumbnailUrl = cardImageUrl,
            badge = badgeText?.takeIf { it.isNotBlank() },
            isLive = isLive,
            isShorts = isShorts,
            progress = percentWatched.takeIf { it > 0 }?.let { it.coerceAtMost(100) / 100f },
        )
    }

    /**
     * Where the core has nothing to return, it throws an IllegalStateException. It also does for connection
     * errors, but those have a cause and go on to the caller.
     */
    private suspend fun <T : Any> Observable<T>.awaitOrNull(): T? = try {
        awaitFirstOrNull()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e // also an IllegalStateException
    } catch (e: IllegalStateException) {
        if (e.isNetworkError) throw e
        Log.w(TAG, "The core returned nothing")
        null
    }

    private companion object {
        const val TAG = "YouTubeRepository"
        const val HOME_VIDEOS = 60
        /** That's how many the core has. */
        const val MAX_CLIENTS = 11

        /** The core puts it between the parts of a subtitle on some screens. */
        val WIDE_GAP = Regex(" +\u00A0 +")
    }
}
