package io.github.youtopia.playback

import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.trackselection.TrackSelector
import io.github.youtopia.data.AppError
import io.github.youtopia.data.AppException
import io.github.youtopia.data.NetworkRetry
import io.github.youtopia.data.SkipSegment
import io.github.youtopia.data.QuickStreams
import io.github.youtopia.data.StreamRepository
import io.github.youtopia.data.Subtitles
import io.github.youtopia.data.Video
import io.github.youtopia.data.VideoDetails
import io.github.youtopia.data.YouTubeRepository
import io.github.youtopia.data.choose
import io.github.youtopia.data.retryingNetwork
import io.github.youtopia.data.safeDescription
import io.github.youtopia.downloads.DownloadRepository
import io.github.youtopia.settings.PlayerSettings
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * What the player can't do itself: gets other streams when YouTube stops giving the current ones away, keeps the
 * chosen quality, sound and subtitles, skips sponsors.
 *
 * Whatever sets videos to the player, this follows. To be used on the main thread, [scope] included.
 */
@OptIn(UnstableApi::class)
class VideoPlayback(
    private val player: ExoPlayer,
    private val streams: StreamRepository,
    private val quick: QuickStreams,
    private val youTube: YouTubeRepository,
    private val downloads: DownloadRepository,
    settings: Flow<PlayerSettings>,
    private val scope: CoroutineScope,
    onSkipped: (SkipSegment) -> Unit,
    private val onSubtitlesRefused: () -> Unit,
    private val ahead: ShortsAhead,
    private val aheadSelector: TrackSelector,
    private val onDetails: (videoId: String, details: VideoDetails) -> Unit,
    private val volume: Volume,
    private val isOnline: Flow<Boolean>,
    private val decoders: SpareDecoders = SpareDecoders(),
    /** Before what the network has stopped goes on by itself. */
    private val beforeGoingOn: suspend () -> Unit = {},
    isVp9InHardware: () -> Boolean = ::isVp9InHardware,
) {
    /** Asked for in advance and aside: it takes some 50 ms, too long for the main thread. */
    private val hasVp9 = scope.async(Dispatchers.Default) { isVp9InHardware() }
    private val _status = MutableStateFlow(PlaybackStatus())
    val status: StateFlow<PlaybackStatus> = _status.asStateFlow()

    private var settings = PlayerSettings()
    private val skipper = SponsorSkipper(player, onSkipped)

    /** Whether a TV plays the same and leads: then nothing is skipped here that isn't skipped there. */
    var isAlong = false
        set(value) {
            if (field == value) return
            field = value
            applySegments()
        }
    private var videoId: String? = null
    private var segmentsJob: Job? = null
    /** All that SponsorBlock users have marked in the current video, null until it's known. */
    private var marked: List<SkipSegment>? = null
    private var detailsJob: Job? = null
    private var hasDetails = false
    private var recoveryJob: Job? = null
    private val refusals = Failures()
    /** Of the device itself: its decoders, sound or surfaces. */
    private val breakdowns = Failures()
    /** The most compatible codec is taken, since VP9 has failed here. */
    private var avoidsVp9 = false
    /** The best quality that's still tried of the current video. */
    private var maxLines = Int.MAX_VALUE
    private val networkRetry = NetworkRetry(isOnline)
    private var voices = emptyList<Voice>()
    /** What's known of the last videos, those loaded ahead among them. */
    private val resolved = object : LinkedHashMap<String, ResolvedVideo>() {
        override fun removeEldestEntry(eldest: Map.Entry<String, ResolvedVideo>) = size > MAX_RESOLVED
    }
    /** Subtitles of the current video that YouTube hasn't given. */
    private val refused = mutableSetOf<Subtitles>()
    /** Translations it refuses all at once, for any video and for some time. */
    private var noTranslationsUntilMs = 0L

    init {
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = onVideo(mediaItem?.mediaId)
            override fun onTracksChanged(tracks: Tracks) {
                applyQuality(tracks)
                applySubtitles(tracks)
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) networkRetry.reset()
            }
            override fun onPlayerError(error: PlaybackException) = handleError(error)
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                Log.d(TAG, "Video ${videoSize.width}x${videoSize.height} ${player.videoFormat?.codecs}, " +
                    "sound ${player.audioFormat?.codecs} ${player.audioFormat?.language}")
            }
        })
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onLoadError(
                eventTime: AnalyticsListener.EventTime,
                loadEventInfo: LoadEventInfo,
                mediaLoadData: MediaLoadData,
                error: IOException,
                wasCanceled: Boolean,
            ) {
                if (mediaLoadData.trackType == C.TRACK_TYPE_TEXT && error is HttpDataSource.InvalidResponseCodeException) {
                    onSubtitlesRefused(error.responseCode)
                }
            }
        })
        applySubtitles(player.currentTracks)
        scope.launch { settings.collect(::applySettings) }
    }

    /** See [YouTubeMediaSourceFactory]. */
    fun onResolved(item: MediaItem, video: ResolvedVideo) {
        resolved[item.mediaId] = video
        if (item.mediaId == videoId) {
            voices = video.voices
            volume.ofVideo = video.volume
            player.trackSelectionParameters = parametersFor(video)
        } else {
            // Loaded ahead. It has to be what the player will want, or it'd be loaded again.
            aheadSelector.parameters = parametersFor(video).buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        }
    }

    private fun parametersFor(video: ResolvedVideo): TrackSelectionParameters = player.trackSelectionParameters.buildUpon()
        .setVoice(video.voices)
        .setQuality(video.qualities)
        .build()

    /** Gives the player a video, with whatever has been loaded of it already. */
    fun open(item: MediaItem, positionMs: Long) {
        val source = ahead.open(item) ?: return player.setMediaItem(item, positionMs)
        // Before it's there, for the player to take what has been loaded.
        resolved[item.mediaId]?.let { player.trackSelectionParameters = parametersFor(it) }
        player.setMediaSource(source, positionMs)
    }

    private fun applyVoice() {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setVoice(voices).build()
    }

    /** Left to itself, the player would take a dub in the phone's language. */
    private fun TrackSelectionParameters.Builder.setVoice(voices: List<Voice>) =
        setPreferredAudioLanguage(voices.choose(settings.voice?.let(::Voice))?.tag)

    /** Tries the current video again after an error, from where it was. */
    fun retry() {
        refusals.reset()
        breakdowns.reset()
        recoveryJob?.cancel()
        // They may have been let down by the network as well.
        if (marked == null) loadSegments()
        if (!hasDetails) loadDetails()
        reload(currentPosition())
    }

    private fun onVideo(id: String?) {
        val newId = id?.takeIf { it.isNotEmpty() }
        if (newId == videoId) return
        videoId = newId
        refusals.reset()
        breakdowns.reset()
        maxLines = Int.MAX_VALUE
        voices = resolved[newId]?.voices.orEmpty()
        volume.ofVideo = resolved[newId]?.volume ?: 1f
        refused.clear()
        recoveryJob?.cancel()
        networkRetry.reset()
        _status.value = PlaybackStatus()
        applySoundOnly()
        // A speed is for one video.
        player.setPlaybackSpeed(1f)
        loadSegments()
        loadDetails()
    }

    /** Anew as well: another account has its own. */
    fun loadDetails() {
        detailsJob?.cancel()
        hasDetails = false
        val id = videoId ?: return
        detailsJob = scope.launch {
            try {
                val details = retryingNetwork(isOnline) { youTube.details(id) }
                hasDetails = true
                onDetails(id, details)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // There's just no next video, and no telling whether this one is liked.
                Log.w(TAG, "No details: ${e.safeDescription}")
            }
        }
    }

    private fun applySettings(new: PlayerSettings) {
        val old = settings
        settings = new
        if (new.soundOnly != old.soundOnly) applySoundOnly()
        if (new.quality != old.quality) applyQuality(player.currentTracks)
        if (new.voice != old.voice) applyVoice()
        if (new.skipCategories != old.skipCategories) if (marked != null) applySegments() else loadSegments()
        if (new.showSubtitles != old.showSubtitles || new.subtitleLanguage != old.subtitleLanguage ||
            new.automaticSubtitles != old.automaticSubtitles
        ) {
            // Asked for by hand, they're worth another try.
            refused.clear()
            noTranslationsUntilMs = 0
            applySubtitles(player.currentTracks)
        }
    }

    /**
     * Before anything of the picture is loaded. It's up to the screen to have it back, since it's also hidden while the
     * app is out of sight, see [io.github.youtopia.ui.video.HideVideoWhenUnseen].
     */
    private fun applySoundOnly() {
        val video = player.currentMediaItem?.let(VideoItems::video) ?: return
        if (settings.soundOnly && !video.isShorts) player.setVideoHidden(true)
    }

    private fun applySubtitles(tracks: Tracks) {
        val isShorts = player.currentMediaItem?.let(VideoItems::video)?.isShorts == true
        val areTranslationsRefused = SystemClock.elapsedRealtime() < noTranslationsUntilMs
        val offered = if (settings.showSubtitles && !isShorts) tracks.subtitles() else emptyList()
        val selected = offered.map { it.first }
            .filterNot { it in refused || areTranslationsRefused && it.kind == Subtitles.Kind.Translated }
            .choose(listOfNotNull(settings.subtitleLanguage) + phoneLanguages(), settings.automaticSubtitles)
        val group = offered.find { it.first == selected }?.second

        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, group == null)
            .apply { if (group != null) addOverride(TrackSelectionOverride(group.mediaTrackGroup, 0)) }
            .build()
    }

    /** Then others are shown, if there are any. */
    private fun onSubtitlesRefused(httpStatus: Int) {
        val shown = player.currentTracks.subtitles().firstOrNull { it.second.isSelected }?.first ?: return
        if (!refused.add(shown)) return
        if (shown.kind == Subtitles.Kind.Translated) noTranslationsUntilMs = SystemClock.elapsedRealtime() + NO_TRANSLATIONS_MS
        Log.w(TAG, "No subtitles ${shown.language} ${shown.kind}: HTTP status $httpStatus")
        onSubtitlesRefused()
        applySubtitles(player.currentTracks)
    }

    private fun applyQuality(tracks: Tracks) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setQuality(tracks.qualities()).build()
    }

    @kotlin.OptIn(ExperimentalCoroutinesApi::class)
    private fun TrackSelectionParameters.Builder.setQuality(qualities: List<Quality>) = apply {
        // Between two sources there are no tracks.
        if (qualities.isEmpty()) return@apply
        val selected = settings.quality?.let { qualities.closestTo(minOf(it, maxLines)) }
        val autoLines = minOf(AUTO_MAX_LINES, maxLines)
        // Left to itself, the player would take AV1. That takes a decoder twice the energy: https://arxiv.org/abs/2402.09001
        val isThrifty = !avoidsVp9 && hasVp9.isCompleted && hasVp9.getCompleted() && (selected ?: qualities.closestTo(autoLines))?.isInVp9 == true
        setPreferredVideoMimeType(
            when {
                avoidsVp9 -> MimeTypes.VIDEO_H264
                isThrifty -> MimeTypes.VIDEO_VP9
                else -> null
            },
        )
        if (selected == null) {
            // By the speed of the network, see SpeedTrackSelection. What's above Full HD has to be asked for.
            val best = qualities.closestTo(autoLines)
            setMinVideoSize(0, 0)
                .setMaxVideoSize(best?.width ?: Int.MAX_VALUE, best?.height ?: Int.MAX_VALUE)
                .setViewportSizeToPhysicalDisplaySize(/* viewportOrientationMayChange= */ true)
        } else {
            setMinVideoSize(selected.width, selected.height)
                .setMaxVideoSize(selected.width, selected.height)
                .clearViewportSizeConstraints()
        }
    }

    private fun loadSegments() {
        segmentsJob?.cancel()
        marked = null
        applySegments()
        val id = videoId ?: return
        if (settings.skipCategories.isEmpty()) return

        segmentsJob = scope.launch {
            val segments = try {
                // A downloaded video has its own.
                retryingNetwork(isOnline, onOffline = { keptSegments()?.let(::onMarked) }) { youTube.skipSegments(id) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "No SponsorBlock segments: ${e.safeDescription}")
                keptSegments() ?: return@launch
            }
            onMarked(segments)
        }
    }

    private suspend fun keptSegments(): List<SkipSegment>? =
        player.currentMediaItem?.let { downloads.streams(VideoItems.video(it)) }?.segments

    private fun onMarked(segments: List<SkipSegment>) {
        Log.d(TAG, "Segments marked: ${segments.size}")
        marked = segments
        applySegments()
    }

    /** Of those marked, the kinds the user skips. */
    private fun applySegments() {
        val skipped = marked.orEmpty().filter { it.category in settings.skipCategories }
        _status.update { it.copy(segments = skipped) }
        skipper.setSegments(if (isAlong) emptyList() else skipped)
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
        if (httpStatus != null && refusals.mayGoOn(position ?: 0)) {
            recoveryJob = scope.launch {
                if (!quick.refuse(videoId.orEmpty())) streams.switchClient(renewOnly = (position ?: 0) > 0)
                reload(position)
            }
            return
        }

        if (chain.none { it is IOException } && breakdowns.mayGoOn(position ?: 0)) {
            makeItEasier(error.isOfPicture, error.failedDecoder)
            recoveryJob = scope.launch {
                // Whatever has the decoder or the sound may let go of it meanwhile.
                delay(BREAKDOWN_PAUSE_MS * breakdowns.count)
                reload(position)
            }
            return
        }

        val appError = chain.filterIsInstance<AppException>().firstOrNull()?.error
            ?: if (httpStatus == null && chain.any { it is IOException }) AppError.Network else AppError.Unknown
        _status.update { it.copy(error = appError, report = if (appError == AppError.Unknown) error.report(httpStatus) else null) }
        if (appError == AppError.Network) {
            recoveryJob = scope.launch {
                networkRetry.await()
                beforeGoingOn()
                // Not if it has been opened anew meanwhile.
                if (player.playerError != null) reload(currentPosition())
            }
        }
    }

    /** The first time the same may do. After that each next try asks less of the device. */
    private fun makeItEasier(isOfPicture: Boolean, decoder: String?) {
        if (isOfPicture) {
            if (breakdowns.count >= 2) avoidsVp9 = true
            if (breakdowns.count >= 3) maxLines = EASY_LINES
        }
        // For a picture the others are likely to be slow.
        if (decoder != null && breakdowns.count >= (if (isOfPicture) 4 else 2)) decoders.putLast(decoder)
    }

    /** Sets the current video anew, so that its streams are looked up again. */
    private fun reload(positionMs: Long?) {
        val item = player.currentMediaItem ?: return
        _status.update { it.copy(error = null, report = null) }
        ahead.forget(item.mediaId)
        player.setMediaItem(VideoItems.playable(item), positionMs ?: C.TIME_UNSET)
        player.prepare()
        skipper.arm()
    }

    /** Null for the default one: the beginning, or the live edge. */
    private fun currentPosition(): Long? =
        player.currentPosition.takeIf { it > 0 && !player.isCurrentMediaItemLive }

    private companion object {
        const val TAG = "Playback"
        const val AUTO_MAX_LINES = 1080
        const val EASY_LINES = 720
        const val BREAKDOWN_PAUSE_MS = 300L
        const val MAX_RESOLVED = 8
        const val NO_TRANSLATIONS_MS = 30 * 60_000L
    }
}

/** Those in a row are limited, but a long video may have a few. */
private class Failures {
    var count = 0
        private set
    private var lastPositionMs = 0L

    /** Counts one more at [positionMs]. @return whether it's worth another try */
    fun mayGoOn(positionMs: Long): Boolean {
        if (positionMs - lastPositionMs > ENOUGH_PLAYED_MS) count = 0
        lastPositionMs = positionMs
        return ++count <= MAX
    }

    fun reset() {
        count = 0
        lastPositionMs = 0
    }

    private companion object {
        const val MAX = 4
        const val ENOUGH_PLAYED_MS = 60_000L
    }
}

/** Then none of it is loaded either. */
fun Player.setVideoHidden(hidden: Boolean) {
    val parameters = trackSelectionParameters
    if (C.TRACK_TYPE_VIDEO in parameters.disabledTrackTypes == hidden) return
    trackSelectionParameters = parameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, hidden).build()
}
