package io.github.smarttubemobile.playback

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import io.github.smarttubemobile.data.AppError
import io.github.smarttubemobile.data.AppException
import io.github.smarttubemobile.data.SkipSegment
import io.github.smarttubemobile.data.StreamRepository
import io.github.smarttubemobile.data.Video
import io.github.smarttubemobile.data.YouTubeRepository
import io.github.smarttubemobile.data.safeDescription
import io.github.smarttubemobile.downloads.DownloadRepository
import io.github.smarttubemobile.settings.PlayerSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * What the player can't do itself: gets other streams when YouTube stops giving the current ones away, keeps the
 * chosen quality, prefers the author's own sound to a dub, skips sponsors.
 *
 * Whatever sets videos to the player, this follows. To be used on the main thread, [scope] included.
 */
@OptIn(UnstableApi::class)
class VideoPlayback(
    private val player: ExoPlayer,
    private val streams: StreamRepository,
    private val youTube: YouTubeRepository,
    private val downloads: DownloadRepository,
    settings: Flow<PlayerSettings>,
    private val scope: CoroutineScope,
    onSkipped: (SkipSegment) -> Unit,
    private val onRelated: (videoId: String, related: List<Video>) -> Unit,
) {
    private val _status = MutableStateFlow(PlaybackStatus())
    val status: StateFlow<PlaybackStatus> = _status.asStateFlow()

    private var settings = PlayerSettings()
    private val skipper = SponsorSkipper(player, onSkipped)
    private var videoId: String? = null
    private var segmentsJob: Job? = null
    private var relatedJob: Job? = null
    private var recoveryJob: Job? = null
    private var failures = 0
    private var lastFailurePositionMs = 0L

    init {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = onVideo(mediaItem?.mediaId)
            override fun onTracksChanged(tracks: Tracks) = applyQuality(tracks)
            override fun onPlayerError(error: PlaybackException) = handleError(error)
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                Log.d(TAG, "Video ${videoSize.width}x${videoSize.height} ${player.videoFormat?.codecs}, " +
                    "sound ${player.audioFormat?.codecs} ${player.audioFormat?.language}")
            }
        })
        scope.launch { settings.collect(::applySettings) }
    }

    /** See [YouTubeMediaSourceFactory]. */
    fun onResolved(item: MediaItem, video: ResolvedVideo) {
        if (item.mediaId != videoId) return
        // Otherwise the player would take a dub in the phone's language.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguage(video.originalAudioLanguage)
            .build()
    }

    /** Tries the current video again after an error, from where it was. */
    fun retry() {
        failures = 0
        reload(currentPosition())
    }

    private fun onVideo(id: String?) {
        val newId = id?.takeIf { it.isNotEmpty() }
        if (newId == videoId) return
        videoId = newId
        failures = 0
        lastFailurePositionMs = 0
        recoveryJob?.cancel()
        _status.value = PlaybackStatus()
        // A speed is for one video.
        player.setPlaybackSpeed(1f)
        loadSegments()
        loadRelated()
    }

    private fun loadRelated() {
        relatedJob?.cancel()
        val id = videoId ?: return
        relatedJob = scope.launch {
            try {
                onRelated(id, youTube.details(id).related)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // There's just no next video.
                Log.w(TAG, "No related videos: ${e.safeDescription}")
            }
        }
    }

    private fun applySettings(new: PlayerSettings) {
        val old = settings
        settings = new
        if (new.quality != old.quality) applyQuality(player.currentTracks)
        if (new.skipSponsors != old.skipSponsors) loadSegments()
    }

    private fun applyQuality(tracks: Tracks) {
        val qualities = tracks.qualities()
        // Between two sources there are no tracks.
        if (qualities.isEmpty()) return
        val selected = settings.quality?.let(qualities::closestTo)

        val parameters = player.trackSelectionParameters.buildUpon()
        if (selected == null) {
            parameters.setMinVideoSize(0, 0).clearVideoSizeConstraints()
                .setViewportSizeToPhysicalDisplaySize(/* viewportOrientationMayChange= */ true)
        } else {
            // Among the codecs of this size the player knows better.
            parameters.setMinVideoSize(selected.width, selected.height)
                .setMaxVideoSize(selected.width, selected.height)
                .clearViewportSizeConstraints()
        }
        player.trackSelectionParameters = parameters.build()
    }

    private fun loadSegments() {
        segmentsJob?.cancel()
        skipper.clear()
        _status.update { it.copy(segments = emptyList()) }
        val id = videoId ?: return
        if (!settings.skipSponsors) return

        segmentsJob = scope.launch {
            val segments = try {
                youTube.skipSegments(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "No SponsorBlock segments: ${e.safeDescription}")
                // A downloaded video has its own, any other plays without them.
                downloads.streams(id)?.segments ?: return@launch
            }
            Log.d(TAG, "Segments to skip: ${segments.size}")
            _status.update { it.copy(segments = segments) }
            skipper.setSegments(segments)
        }
    }

    private fun handleError(error: PlaybackException) {
        val chain = generateSequence<Throwable>(error) { it.cause }
        val httpStatus = chain.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
        Log.e(TAG, "Playback error ${error.errorCodeName}, HTTP status $httpStatus: ${error.safeDescription}")
        if (videoId == null) return

        if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            player.seekToDefaultPosition()
            player.prepare()
            return
        }

        val position = currentPosition()
        // YouTube has stopped giving the streams away: they have expired, or the client has fallen out of favour.
        if (httpStatus != null && canFailAgain(position ?: 0)) {
            recoveryJob = scope.launch {
                streams.switchClient(renewOnly = (position ?: 0) > 0)
                reload(position)
            }
            return
        }

        val appError = chain.filterIsInstance<AppException>().firstOrNull()?.error
            ?: if (httpStatus == null && chain.any { it is IOException }) AppError.Network else AppError.Unknown
        _status.update { it.copy(error = appError) }
    }

    /** Failures in a row are limited, but a long video may have a few. */
    private fun canFailAgain(positionMs: Long): Boolean {
        if (positionMs - lastFailurePositionMs > ENOUGH_PLAYED_MS) failures = 0
        lastFailurePositionMs = positionMs
        return ++failures <= MAX_FAILURES
    }

    /** Sets the current video anew, so that its streams are looked up again. */
    private fun reload(positionMs: Long?) {
        val item = player.currentMediaItem ?: return
        _status.update { it.copy(error = null) }
        player.setMediaItem(VideoItems.playable(item), positionMs ?: C.TIME_UNSET)
        player.prepare()
        skipper.arm()
    }

    /** Null for the default one: the beginning, or the live edge. */
    private fun currentPosition(): Long? =
        player.currentPosition.takeIf { it > 0 && !player.isCurrentMediaItemLive }

    private companion object {
        const val TAG = "Playback"
        const val MAX_FAILURES = 4
        const val ENOUGH_PLAYED_MS = 60_000L
    }
}
