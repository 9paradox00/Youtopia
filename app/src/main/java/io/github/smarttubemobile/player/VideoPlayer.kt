package io.github.smarttubemobile.player

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.manifest.DashManifest
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.liskovsoft.googlecommon.common.helpers.DefaultHeaders
import io.github.smarttubemobile.data.SkipSegment
import io.github.smarttubemobile.data.StreamSource
import io.github.smarttubemobile.data.VideoUnavailableException
import io.github.smarttubemobile.data.YouTubeRepository
import io.github.smarttubemobile.data.isNetworkError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What there is to know about a video before it's loaded, for the notification. */
data class VideoInfo(val id: String, val title: String, val author: String?, val thumbnailUrl: String?)

data class VideoState(
    val videoId: String? = null,
    val description: String? = null,
    val isLive: Boolean = false,
    /** Whether the streams are being looked for, the player itself is idle meanwhile. */
    val isLoading: Boolean = false,
    val error: VideoError? = null,
    /** Empty until they're known, the best first. */
    val qualities: List<Quality> = emptyList(),
    /** Null for the automatic choice. */
    val selectedQuality: Quality? = null,
    val segments: List<SkipSegment> = emptyList(),
    val skipSponsors: Boolean = true,
)

sealed interface VideoError {
    data object Network : VideoError
    data object Playback : VideoError
    /** @property reason given by YouTube, if any */
    data class Unavailable(val reason: String?) : VideoError
}

/**
 * Plays one video at a time: gets its streams from the core, looks for others when they fail, skips sponsors.
 *
 * There's one for the whole app. Like [player], it's to be used on the main thread.
 */
@OptIn(UnstableApi::class)
class VideoPlayer(
    private val context: Context,
    private val repository: YouTubeRepository,
    private val settings: PlayerSettings,
) {
    private val scope: CoroutineScope = MainScope()
    private val http = DefaultHttpDataSource.Factory()
        .setUserAgent(DefaultHeaders.APP_USER_AGENT)
        .setAllowCrossProtocolRedirects(true)

    private val exoPlayer = ExoPlayer.Builder(context)
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            /* handleAudioFocus= */ true,
        )
        .setHandleAudioBecomingNoisy(true)
        .setSeekBackIncrementMs(SEEK_MS)
        .setSeekForwardIncrementMs(SEEK_MS)
        .build()

    /** For the controls and the picture. What to play is up to this class. */
    val player: Player get() = exoPlayer

    private val _state = MutableStateFlow(VideoState(skipSponsors = settings.skipSponsors))
    val state = _state.asStateFlow()

    private val _skipped = MutableSharedFlow<SkipSegment>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    /** Segments that have just been skipped. */
    val skipped = _skipped.asSharedFlow()

    private var mediaItem = MediaItem.EMPTY
    private var loadJob: Job? = null
    private var descriptionJob: Job? = null
    private var sponsorJob: Job? = null
    private var failures = 0
    private var lastFailurePositionMs = 0L

    init {
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        exoPlayer.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) = handleError(error)
            override fun onTracksChanged(tracks: Tracks) = applyQuality(tracks)
            override fun onVideoSizeChanged(size: VideoSize) {
                val format = exoPlayer.videoFormat
                Log.d(TAG, "Video ${size.width}x${size.height} ${format?.codecs}, sound ${exoPlayer.audioFormat?.codecs} ${exoPlayer.audioFormat?.language}")
            }
        })
    }

    /** Starts the video unless it's the current one already. */
    fun open(video: VideoInfo) {
        val videoId = video.id
        if (videoId == _state.value.videoId) return
        close()
        mediaItem = MediaItem.Builder()
            .setMediaId(videoId)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(video.title)
                    .setArtist(video.author)
                    .setArtworkUri(video.thumbnailUrl?.let(Uri::parse))
                    .build(),
            )
            .build()
        _state.update { it.copy(videoId = videoId) }
        load(videoId, startPositionMs = null)
        loadDescription(videoId)
        watchSponsors(videoId)
    }

    fun close() {
        loadJob?.cancel()
        descriptionJob?.cancel()
        sponsorJob?.cancel()
        failures = 0
        lastFailurePositionMs = 0
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        exoPlayer.setPlaybackSpeed(1f)
        setVideoHidden(false)
        _state.value = VideoState(skipSponsors = settings.skipSponsors)
    }

    fun retry() {
        val videoId = _state.value.videoId ?: return
        failures = 0
        if (exoPlayer.mediaItemCount > 0 && _state.value.error == VideoError.Network) {
            _state.update { it.copy(error = null) }
            exoPlayer.prepare()
            exoPlayer.play()
        } else {
            load(videoId, currentPosition())
        }
    }

    /** Plays only the sound while nobody sees the picture. */
    fun setVideoHidden(hidden: Boolean) {
        if (exoPlayer.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO) == hidden) return
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, hidden)
            .build()
    }

    /** @param quality null to let the player decide */
    fun selectQuality(quality: Quality?) {
        settings.quality = quality?.lines
        applyQuality(exoPlayer.currentTracks)
    }

    fun setSkipSponsors(enabled: Boolean) {
        settings.skipSponsors = enabled
        _state.update { it.copy(skipSponsors = enabled, segments = if (enabled) it.segments else emptyList()) }
        val videoId = _state.value.videoId
        if (videoId != null) watchSponsors(videoId)
    }

    private fun load(videoId: String, startPositionMs: Long?, dropStreams: (suspend () -> Unit)? = null) {
        loadJob?.cancel()
        _state.update { it.copy(isLoading = true, error = null) }
        loadJob = scope.launch {
            try {
                dropStreams?.invoke()
                val streams = repository.streams(videoId)
                val source = createMediaSource(streams.source)
                _state.update { it.copy(isLive = streams.isLive) }
                exoPlayer.setMediaSource(source, startPositionMs ?: C.TIME_UNSET)
                exoPlayer.prepare()
                exoPlayer.play()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Not the message: there may be a signed address in it.
                Log.e(TAG, "Couldn't load the video: ${e.javaClass.simpleName}")
                val error = when {
                    e is VideoUnavailableException -> VideoError.Unavailable(e.reason)
                    e.isNetworkError -> VideoError.Network
                    else -> VideoError.Playback
                }
                _state.update { it.copy(error = error) }
            }
            _state.update { it.copy(isLoading = false) }
        }
    }

    private suspend fun createMediaSource(source: StreamSource): MediaSource = when (source) {
        is StreamSource.DashManifest -> {
            val manifest = withContext(Dispatchers.Default) {
                DashManifestParser().parse(Uri.EMPTY, source.xml.inputStream())
            }
            preferOriginalAudio(manifest)
            DashMediaSource.Factory(http).createMediaSource(manifest, mediaItem)
        }
        is StreamSource.DashUrl -> DashMediaSource.Factory(http).createMediaSource(mediaItem.withUri(source.url))
        is StreamSource.Hls -> HlsMediaSource.Factory(http).createMediaSource(mediaItem.withUri(source.url))
        is StreamSource.File -> ProgressiveMediaSource.Factory(http).createMediaSource(mediaItem.withUri(source.url))
    }

    private fun MediaItem.withUri(url: String) = buildUpon().setUri(url).build()

    /** Or the player would take a dub in the language of the phone. The core names the tracks like "en (original)". */
    private fun preferOriginalAudio(manifest: DashManifest) {
        val original = (0 until manifest.periodCount).asSequence()
            .flatMap { manifest.getPeriod(it).adaptationSets }
            .filter { it.type == C.TRACK_TYPE_AUDIO }
            .flatMap { it.representations }
            .mapNotNull { it.format.language }
            .firstOrNull { it.contains("original") }
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguage(original)
            .build()
    }

    private fun applyQuality(tracks: Tracks) {
        val qualities = tracks.qualities()
        // Between two sources there are no tracks, keep what was there.
        if (qualities.isEmpty()) return

        val selected = settings.quality?.let(qualities::closestTo)
        _state.update { it.copy(qualities = qualities, selectedQuality = selected) }

        val parameters = exoPlayer.trackSelectionParameters.buildUpon()
        if (selected == null) {
            parameters.setMinVideoSize(0, 0).clearVideoSizeConstraints()
                .setViewportSizeToPhysicalDisplaySize(/* viewportOrientationMayChange= */ true)
        } else {
            // Among the codecs of this size the player knows better.
            parameters.setMinVideoSize(selected.width, selected.height)
                .setMaxVideoSize(selected.width, selected.height)
                .clearViewportSizeConstraints()
        }
        exoPlayer.trackSelectionParameters = parameters.build()
    }

    private fun handleError(error: PlaybackException) {
        val status = generateSequence<Throwable>(error) { it.cause }
            .filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
        Log.e(TAG, "Playback error ${error.errorCodeName}, HTTP status $status")

        val videoId = _state.value.videoId ?: return
        if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            exoPlayer.seekToDefaultPosition()
            exoPlayer.prepare()
            return
        }

        val position = currentPosition()
        // YouTube has stopped giving the stream away: it has expired, or the client has got out of favour.
        if (status != null && canFailAgain(position ?: 0)) {
            val havePlayed = (position ?: 0) > 0
            load(videoId, position) { repository.dropStreams(havePlayed) }
            return
        }
        _state.update {
            it.copy(error = if (status == null && error.isNetworkError) VideoError.Network else VideoError.Playback)
        }
    }

    /** Failures in a row are limited, but a long video may have a few. */
    private fun canFailAgain(positionMs: Long): Boolean {
        if (positionMs - lastFailurePositionMs > ENOUGH_PLAYED_MS) failures = 0
        lastFailurePositionMs = positionMs
        return ++failures <= MAX_FAILURES
    }

    /** Null to start from the default one: the beginning, or the live edge. */
    private fun currentPosition(): Long? =
        exoPlayer.currentPosition.takeIf { it > 0 && !exoPlayer.isCurrentMediaItemLive }

    private fun loadDescription(videoId: String) {
        descriptionJob = scope.launch {
            try {
                val description = repository.description(videoId)
                _state.update { it.copy(description = description) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "No description: ${e.javaClass.simpleName}")
            }
        }
    }

    private fun watchSponsors(videoId: String) {
        sponsorJob?.cancel()
        if (!settings.skipSponsors) return

        sponsorJob = scope.launch {
            val segments = try {
                repository.sponsorSegments(videoId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "No SponsorBlock: ${e.javaClass.simpleName}")
                return@launch
            }
            Log.d(TAG, "Segments to skip: ${segments.size}")
            if (segments.isEmpty()) return@launch

            _state.update { it.copy(segments = segments) }
            val skipper = SponsorSkipper(segments)
            while (isActive) {
                delay(SPONSOR_CHECK_INTERVAL_MS)
                if (!exoPlayer.isPlaying) continue
                val segment = skipper.segmentToSkip(exoPlayer.currentPosition, exoPlayer.playbackParameters.speed)
                    ?: continue
                val duration = exoPlayer.duration
                Log.d(TAG, "Skipping ${segment.category} from ${exoPlayer.currentPosition} to ${segment.endMs}")
                exoPlayer.seekTo(if (duration > 0) segment.endMs.coerceAtMost(duration) else segment.endMs)
                _skipped.tryEmit(segment)
            }
        }
    }

    private companion object {
        const val TAG = "VideoPlayer"
        const val SEEK_MS = 10_000L
        const val SPONSOR_CHECK_INTERVAL_MS = 250L
        const val MAX_FAILURES = 4
        const val ENOUGH_PLAYED_MS = 60_000L
    }
}
