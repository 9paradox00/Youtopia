package io.github.youtopia.playback

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.manifest.DashManifest
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.CompositeMediaSource
import androidx.media3.exoplayer.source.ForwardingTimeline
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import io.github.youtopia.data.AppException
import io.github.youtopia.data.QuickStreams
import io.github.youtopia.data.StreamSource
import io.github.youtopia.data.Video
import io.github.youtopia.data.toAppError
import io.github.youtopia.downloads.DownloadRepository
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What's learnt about a video once its streams are found. */
class ResolvedVideo(
    val isLive: Boolean,
    /** Empty if there's no choice. */
    val voices: List<Voice>,
    /** The best first, empty if it's only known once it's loaded. The device may not play them all. */
    val qualities: List<Quality> = emptyList(),
    /** See [io.github.youtopia.data.VideoStreams.volume]. */
    val volume: Float = 1f,
)

/**
 * Plays [VideoItems]: from the device if the video is downloaded, or else looks up the streams of each once the player gets to it. Meanwhile the player is buffering, and
 * if they can't be found, it fails with an [AppException] among the causes.
 *
 * @param http where the streams are read from
 * @param kept reads them through another one, and keeps what has been read of the video for a while
 * @param scope where to look them up, on the main thread
 * @param onResolved called on the main thread once they're found, before the player gets them
 */
@OptIn(UnstableApi::class)
class YouTubeMediaSourceFactory(
    private val streams: QuickStreams,
    private val downloads: DownloadRepository,
    private val scope: CoroutineScope,
    private val http: DataSource.Factory,
    private val kept: (Video, DataSource.Factory) -> DataSource.Factory,
    private val onResolved: (MediaItem, ResolvedVideo) -> Unit,
) : MediaSource.Factory {
    private val subtitlesMayFail = SubtitlesMayFail()
    private val dash = DashMediaSource.Factory(http).setLoadErrorHandlingPolicy(subtitlesMayFail)
    private val hls = HlsMediaSource.Factory(http)
    private val progressive = ProgressiveMediaSource.Factory(http)
    private val factories = listOf(dash, hls, progressive)

    override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider) = apply {
        factories.forEach { it.setDrmSessionManagerProvider(provider) }
    }

    override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy) = apply {
        factories.forEach { it.setLoadErrorHandlingPolicy(policy) }
    }

    override fun getSupportedTypes(): IntArray = intArrayOf(C.CONTENT_TYPE_DASH, C.CONTENT_TYPE_HLS, C.CONTENT_TYPE_OTHER)

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        require(VideoItems.isVideo(mediaItem)) { "Not a video of this app" }
        return ResolvingMediaSource(mediaItem)
    }

    /** Looks up the streams, then plays them through one of the factories. */
    private inner class ResolvingMediaSource(@Volatile private var item: MediaItem) : CompositeMediaSource<Int>() {
        // All of these are used on the playback thread.
        private var job: Job? = null
        private var isReleased = false
        private var child: MediaSource? = null
        private var error: IOException? = null
        @Volatile private var isFromStart = false
        /** Those reading for the player now. */
        private val reading = ConcurrentLinkedQueue<ReadOnDataSource>()

        override fun getMediaItem(): MediaItem = item

        /** Something may be learned about the video while it's playing. */
        override fun canUpdateMediaItem(mediaItem: MediaItem): Boolean = VideoItems.areSame(item, mediaItem)

        override fun updateMediaItem(mediaItem: MediaItem) {
            item = mediaItem
        }

        override fun prepareSourceInternal(mediaTransferListener: TransferListener?) {
            super.prepareSourceInternal(mediaTransferListener)
            isReleased = false
            error = null
            val playbackThread = Util.createHandlerForCurrentLooper()
            job = scope.launch {
                val result = try {
                    Result.success(resolve())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }
                playbackThread.post {
                    if (isReleased) return@post
                    result.fold(
                        onSuccess = { source ->
                            child = source
                            prepareChildSource(0, source)
                        },
                        onFailure = { e -> error = e as? IOException ?: AppException(e.toAppError(), e) },
                    )
                }
            }
        }

        private suspend fun resolve(): MediaSource = resolveDownloaded() ?: resolveOnline()

        private suspend fun resolveDownloaded(): MediaSource? {
            val source = downloads.mediaSource(VideoItems.video(item), item) ?: return null
            Log.d(TAG, "Playing the downloaded video")
            // Only one has been downloaded.
            onResolved(item, ResolvedVideo(isLive = false, voices = emptyList(), volume = downloads.streams(VideoItems.video(item))?.volume ?: 1f))
            return source
        }

        private suspend fun resolveOnline(): MediaSource {
            val video = VideoItems.video(item)
            val found = streams.streams(video)
            var voices = emptyList<Voice>()
            var qualities = emptyList<Quality>()
            val source = when (val source = found.source) {
                is StreamSource.DashManifest -> {
                    val manifest = withContext(Dispatchers.Default) {
                        ManifestParser().parse(Uri.EMPTY, source.xml.inputStream()).withSubtitles(source.subtitles)
                    }
                    voices = manifest.voices()
                    qualities = manifest.qualities()
                    val bytesOn = manifest.firstBytes()
                    val readOn = DataSource.Factory {
                        ReadOnDataSource(http.createDataSource()) { if (isFromStart) bytesOn[it.toString()] ?: 0 else 0 }.also(reading::add)
                    }
                    DashMediaSource.Factory(kept(video, readOn)).setLoadErrorHandlingPolicy(subtitlesMayFail).createMediaSource(manifest, item)
                }
                is StreamSource.DashUrl -> dash.createMediaSource(item.withUri(source.url))
                is StreamSource.Hls -> hls.createMediaSource(item.withUri(source.url))
                is StreamSource.Progressive -> progressive.createMediaSource(item.withUri(source.url))
            }
            onResolved(item, ResolvedVideo(found.isLive, voices, qualities, found.volume))
            return source
        }

        override fun maybeThrowSourceInfoRefreshError() {
            error?.let { throw it }
            super.maybeThrowSourceInfoRefreshError()
        }

        // The streams' own item would carry their signed address to whoever looks at the player.
        override fun onChildSourceInfoRefreshed(childSourceId: Int, mediaSource: MediaSource, newTimeline: Timeline) =
            refreshSourceInfo(ItemTimeline(newTimeline, item))

        override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, startPositionUs: Long): MediaPeriod {
            isFromStart = startPositionUs == 0L
            return checkNotNull(child).createPeriod(id, allocator, startPositionUs)
        }

        override fun releasePeriod(mediaPeriod: MediaPeriod) {
            checkNotNull(child).releasePeriod(mediaPeriod)
            val left = generateSequence(reading::poll).toList()
            if (left.isNotEmpty()) scope.launch(Dispatchers.IO) { left.forEach(ReadOnDataSource::leave) }
        }

        override fun releaseSourceInternal() {
            isReleased = true
            job?.cancel()
            child = null
            super.releaseSourceInternal()
        }
    }

    /** If YouTube refuses to give subtitles, asking again only makes it worse. */
    private class SubtitlesMayFail : DefaultLoadErrorHandlingPolicy() {
        override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
            if (loadErrorInfo.mediaLoadData.trackType == C.TRACK_TYPE_TEXT &&
                loadErrorInfo.exception is HttpDataSource.InvalidResponseCodeException
            ) C.TIME_UNSET else super.getRetryDelayMsFor(loadErrorInfo)
    }

    private class ItemTimeline(timeline: Timeline, private val item: MediaItem) : ForwardingTimeline(timeline) {
        override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window =
            super.getWindow(windowIndex, window, defaultPositionProjectionUs).also { it.mediaItem = item }
    }

    private fun MediaItem.withUri(url: String) = buildUpon().setUri(url).build()

    private companion object {
        const val TAG = "Playback"
    }
}
