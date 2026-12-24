package io.github.youtopia.ui.video

import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.observeState
import io.github.youtopia.data.Subtitles
import io.github.youtopia.playback.Quality
import io.github.youtopia.playback.qualityLines
import io.github.youtopia.playback.Voice
import io.github.youtopia.playback.playingVoice
import io.github.youtopia.playback.voices
import io.github.youtopia.playback.qualities
import io.github.youtopia.playback.subtitles

/** What the screen shows about the player beyond the position, updated as the player tells of changes. */
@OptIn(UnstableApi::class)
@Stable
class PlayerUiState(player: Player) {
    /** Loading, whether the streams or the next bit of them. */
    var isBuffering by mutableStateOf(false)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var isEnded by mutableStateOf(false)
        private set
    var isLive by mutableStateOf(false)
        private set
    /** Of the last picture: there's none while it's hidden. */
    var videoWidth by mutableIntStateOf(0)
        private set
    var videoHeight by mutableIntStateOf(0)
        private set
    val isPortrait: Boolean get() = videoHeight > videoWidth
    /** Null until it's known, and of a stream that is on now. */
    var durationMs by mutableStateOf<Long?>(null)
        private set
    var speed by mutableFloatStateOf(1f)
        private set
    var hasNext by mutableStateOf(false)
        private set
    var hasPrevious by mutableStateOf(false)
        private set

    /** The device can play them, the best first. Empty until the streams are loaded. */
    var qualities by mutableStateOf(emptyList<Quality>())
        private set

    /** The one on the screen now. */
    val playingQuality: Quality?
        get() = qualityLines(videoWidth, videoHeight).let { lines -> qualities.find { it.lines == lines } }

    var voices by mutableStateOf(emptyList<Voice>())
        private set
    var voice by mutableStateOf<Voice?>(null)
        private set

    /** None between two sources as well. */
    var subtitles by mutableStateOf(emptyList<Subtitles>())
        private set
    var shownSubtitles by mutableStateOf<Subtitles?>(null)
        private set

    private val observer = player.observeState(
        Player.EVENT_PLAYBACK_STATE_CHANGED,
        Player.EVENT_IS_PLAYING_CHANGED,
        Player.EVENT_PLAYBACK_SUPPRESSION_REASON_CHANGED,
        Player.EVENT_TIMELINE_CHANGED,
        Player.EVENT_MEDIA_ITEM_TRANSITION,
        Player.EVENT_VIDEO_SIZE_CHANGED,
        Player.EVENT_PLAYBACK_PARAMETERS_CHANGED,
        Player.EVENT_TRACKS_CHANGED,
        Player.EVENT_AVAILABLE_COMMANDS_CHANGED,
    ) {
        // On the way back it neither plays nor waits as far as the player is concerned, but the picture moves.
        val isRewinding = it.playWhenReady && it.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_SCRUBBING
        isBuffering = it.playbackState == Player.STATE_BUFFERING && !isRewinding
        isPlaying = it.isPlaying || isRewinding
        isEnded = it.playbackState == Player.STATE_ENDED
        isLive = it.isCurrentMediaItemLive
        durationMs = it.duration.takeIf { ms -> ms != C.TIME_UNSET && !isLive }
        if (it.videoSize.width > 0 && it.videoSize.height > 0) {
            videoWidth = it.videoSize.width
            videoHeight = it.videoSize.height
        }
        speed = it.playbackParameters.speed
        hasNext = it.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT)
        hasPrevious = it.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS)
        // Between two sources there are none: keep the old ones.
        it.currentTracks.qualities().takeIf(List<Quality>::isNotEmpty)?.let { found -> qualities = found }
        voices = it.currentTracks.voices()
        voice = it.currentTracks.playingVoice()
        val found = it.currentTracks.subtitles()
        subtitles = found.map { (subtitles, _) -> subtitles }
        shownSubtitles = found.find { (_, group) -> group.isSelected }?.first
    }

    suspend fun observe(): Nothing = observer.observe()
}

@Composable
fun rememberPlayerUiState(player: Player): PlayerUiState {
    val state = remember(player) { PlayerUiState(player) }
    LaunchedEffect(state) { state.observe() }
    return state
}
