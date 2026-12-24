package io.github.youtopia.downloads

import android.content.Context
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.DatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.offline.DefaultDownloadIndex
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import io.github.youtopia.data.AppError
import io.github.youtopia.data.AppException
import io.github.youtopia.data.SkipSegment
import io.github.youtopia.data.StreamRepository
import io.github.youtopia.data.StreamSource
import io.github.youtopia.data.Video
import io.github.youtopia.data.VideoDetails
import io.github.youtopia.data.safeDescription
import io.github.youtopia.data.toAppError
import io.github.youtopia.playback.Quality
import io.github.youtopia.playback.Voice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull


/**
 * Videos kept on the device, to be watched without the internet. Media3 queues the downloads and remembers them, what
 * each of them does is up to [VideoDownloader].
 *
 * @param segments the parts of a video to skip, which are kept along with it
 * @param scope on the main thread
 */
@OptIn(UnstableApi::class, ExperimentalCoroutinesApi::class)
class DownloadRepository(
    private val context: Context,
    database: DatabaseProvider,
    private val streams: StreamRepository,
    private val http: DataSource.Factory,
    segments: suspend (videoId: String) -> List<SkipSegment>,
    private val scope: CoroutineScope,
) {
    private val files = DownloadFiles(context.filesDir.resolve("downloads"), database)
    private val index = DefaultDownloadIndex(database)

    /** Why they've failed. */
    private val errors = mutableMapOf<String, AppError>()
    private val changes = MutableStateFlow(0)

    /** To be used on the main thread. */
    val manager: DownloadManager by lazy {
        DownloadManager(context, index) { request ->
            VideoDownloader(DownloadInfo.from(request.data), files, http, streams, segments, ::playability)
        }.apply {
            maxParallelDownloads = PARALLEL
            addListener(object : DownloadManager.Listener {
                override fun onInitialized(downloadManager: DownloadManager) = changed()

                override fun onDownloadChanged(downloadManager: DownloadManager, download: Download, finalException: Exception?) {
                    val id = download.request.id
                    if (finalException != null) errors[id] = finalException.toAppError() else errors -= id
                    changed()
                }

                override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) = changed()

                override fun onWaitingForRequirementsChanged(downloadManager: DownloadManager, waitingForRequirements: Boolean) = changed()

                private fun changed() = changes.update { it + 1 }
            })
        }
    }

    /** The newest first, null until they're read. */
    val downloads: StateFlow<List<VideoDownload>?> = changes
        .transformLatest {
            val current = manager.currentDownloads.associateBy { it.request.id }
            // Read once: only how far they've got changes until the next time.
            val all = withContext(Dispatchers.IO) {
                // Of the current ones the manager knows more than what's stored: they're being downloaded.
                storedDownloads().map { current[it.request.id] ?: it }.filter { it.state !in GOING }.map { it to info(it) }
            }
            do {
                emit(all.map { (download, info) -> toVideoDownload(download, info) })
                delay(PROGRESS_MS)
            } while (current.values.any { it.state == Download.STATE_DOWNLOADING })
        }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), null)

    /** Not before they're read. */
    fun copies(videoId: String): Flow<KeptCopies> = downloads
        .filterNotNull()
        .map { all ->
            val (sounds, videos) = all.filter { it.video.id == videoId }.partition { it.video.isSoundOnly }
            KeptCopies(videos.firstOrNull(), sounds.firstOrNull())
        }
        .distinctUntilChanged()

    /**
     * @param voice which sound goes with the picture, null for the author's own
     * @throws AppException if it can't be downloaded
     */
    suspend fun options(videoId: String, voice: String?): DownloadOptions {
        val source = streams.streams(videoId, toKeep = true).source
        return withContext(Dispatchers.IO) {
            val (pictures, sound) = when (source) {
                is StreamSource.DashManifest -> {
                    val manifest = parseManifest(source.xml)
                    val chosen = voice?.let(::Voice)
                    manifest.choices(chosen, ::playability).map { DownloadOption(it.quality, it.bytes) } to
                        manifest.soundAlone(chosen)?.let { DownloadOption(null, it.bytes) }
                }
                is StreamSource.Progressive -> listOf(DownloadOption(SINGLE_FILE, source.url.toUri().contentLength)) to null
                else -> emptyList<DownloadOption>() to null
            }
            if (pictures.isEmpty() && sound == null) throw AppException(AppError.VideoUnavailable(null))
            DownloadOptions(pictures, sound, files.freeBytes)
        }
    }

    /** @param quality null for the sound alone */
    fun start(video: Video, quality: Quality?, details: VideoDetails?, voice: String?) =
        start(DownloadInfo(video, quality, details, voice))

    /**
     * For a video that hasn't been opened, so its details aren't there yet. It goes on when the screen it was asked for
     * on is gone.
     */
    fun start(video: Video, quality: Quality?, voice: String?, loadDetails: suspend () -> VideoDetails?) {
        scope.launch {
            // The video matters more than what there is to read about it.
            val details = try {
                withTimeoutOrNull(DETAILS_MS) { loadDetails() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "No details: ${e.safeDescription}")
                null
            }
            start(video, quality, details, voice)
        }
    }

    /** Goes on from where it failed. */
    fun retry(download: VideoDownload) = start(download.info)

    private fun start(info: DownloadInfo) {
        // The address is only there because there has to be one.
        val request = DownloadRequest.Builder(info.id, "https://youtu.be/${info.video.id}".toUri()).setData(info.toBytes()).build()
        DownloadService.sendAddDownload(context, VideoDownloadService::class.java, request, /* foreground= */ false)
    }

    /** Also stops one that's going on. */
    fun remove(download: VideoDownload) =
        DownloadService.sendRemoveDownload(context, VideoDownloadService::class.java, download.info.id, /* foreground= */ false)

    /** Goes on with what was left when the app was stopped. To be called while it's on screen. */
    suspend fun resume() {
        val isAnyLeft = withContext(Dispatchers.IO) { index.getDownloads(*UNFINISHED).use { it.count > 0 } }
        if (!isAnyLeft) return
        try {
            DownloadService.start(context, VideoDownloadService::class.java)
        } catch (e: IllegalStateException) {
            Log.w(TAG, "The app has been left already")
        }
    }

    /** The streams of a downloaded video, null if it isn't. */
    suspend fun streams(video: Video): KeptStreams? = withContext(Dispatchers.IO) {
        if (index.getDownload(video.downloadId)?.state != Download.STATE_COMPLETED) return@withContext null
        try {
            files.readStreams(video.downloadId)
        } catch (e: Exception) {
            Log.e(TAG, "A download can't be read", e)
            null
        }
    }

    /** What plays a downloaded video, null if it isn't. @param item what it's to be known as */
    suspend fun mediaSource(video: Video, item: MediaItem): MediaSource? {
        val kept = streams(video) ?: return null
        val data = dataSource(video)
        val manifest = withContext(Dispatchers.Default) { kept.dashManifest() }
        return when {
            manifest != null -> DashMediaSource.Factory(data).createMediaSource(manifest, item)
            kept.url != null -> ProgressiveMediaSource.Factory(data).createMediaSource(item.buildUpon().setUri(kept.url).build())
            else -> null
        }
    }

    /** What's told about a downloaded video, null if it isn't. */
    suspend fun details(videoId: String): VideoDetails? = withContext(Dispatchers.IO) {
        (index.getDownload(videoId) ?: index.getDownload(soundId(videoId)))?.let { DownloadInfo.from(it.request.data).details }
    }

    /** Reads a downloaded video. What isn't there, should anything be missing, is taken from YouTube. */
    fun dataSource(video: Video): DataSource.Factory = CacheDataSource.Factory()
        .setCache(files.cache)
        .setCacheKeyFactory(StreamCacheKeys(video.downloadId))
        .setUpstreamDataSourceFactory(http)
        .setCacheWriteDataSinkFactory(null)

    private fun storedDownloads(): List<Download> = index.getDownloads().use { cursor ->
        buildList { while (cursor.moveToNext()) add(cursor.download) }
    }.sortedByDescending { it.startTimeMs }

    /** With the picture that's on the device, if it's there already. */
    private fun info(download: Download): DownloadInfo {
        val info = DownloadInfo.from(download.request.data)
        val thumbnail = files.thumbnail(info.id)
        return if (thumbnail.exists()) info.copy(video = info.video.copy(thumbnailUrl = thumbnail.toUri().toString())) else info
    }

    private fun toVideoDownload(download: Download, info: DownloadInfo) =
        VideoDownload(
            info = info,
            state = when (download.state) {
                Download.STATE_COMPLETED -> DownloadState.Done
                Download.STATE_FAILED -> DownloadState.Failed(errors[download.request.id])
                Download.STATE_DOWNLOADING -> DownloadState.Running((download.percentDownloaded / 100).coerceIn(0f, 1f))
                else -> DownloadState.Waiting(isOffline = manager.notMetRequirements != 0)
            },
            totalBytes = download.contentLength.takeIf { it != C.LENGTH_UNSET.toLong() },
            downloadedBytes = download.bytesDownloaded,
        )

    private fun playability(format: Format): Int? {
        val support = MediaCodecVideoRenderer.supportsFormat(context, MediaCodecSelector.DEFAULT, format)
        return when {
            RendererCapabilities.getFormatSupport(support) != C.FORMAT_HANDLED -> null
            RendererCapabilities.getHardwareAccelerationSupport(support) ==
                RendererCapabilities.HARDWARE_ACCELERATION_SUPPORTED -> 1
            else -> 0
        }
    }

    private companion object {
        const val TAG = "Downloads"
        const val PARALLEL = 2
        const val PROGRESS_MS = 500L
        const val DETAILS_MS = 4_000L
        val GOING = setOf(Download.STATE_REMOVING, Download.STATE_RESTARTING)
        val UNFINISHED = intArrayOf(
            Download.STATE_QUEUED, Download.STATE_DOWNLOADING, Download.STATE_REMOVING, Download.STATE_RESTARTING,
        )

        /** What YouTube's single files are, see [StreamSource.Progressive]. */
        val SINGLE_FILE = Quality(360, 640, 360, 30)
    }
}
