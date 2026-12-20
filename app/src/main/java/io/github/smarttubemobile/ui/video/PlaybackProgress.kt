package io.github.smarttubemobile.ui.video

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.media3.common.C
import androidx.media3.common.Player
import kotlinx.coroutines.delay
import java.util.Locale

/** What the controls show, read from the player. */
data class PlaybackProgress(
    val positionMs: Long = 0,
    val bufferedMs: Long = 0,
    /** 0 while unknown. */
    val durationMs: Long = 0,
    /** Whether the button should offer a pause: true while buffering as well. */
    val isPlayRequested: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isEnded: Boolean = false,
    val speed: Float = 1f,
)

@Composable
fun rememberPlaybackProgress(player: Player): State<PlaybackProgress> =
    produceState(player.progress(), player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                value = player.progress()
            }
        }
        player.addListener(listener)
        try {
            while (true) {
                value = player.progress()
                delay(UPDATE_INTERVAL_MS)
            }
        } finally {
            player.removeListener(listener)
        }
    }

private fun Player.progress() = PlaybackProgress(
    positionMs = currentPosition.coerceAtLeast(0),
    bufferedMs = bufferedPosition.coerceAtLeast(0),
    durationMs = duration.takeIf { it != C.TIME_UNSET }?.coerceAtLeast(0) ?: 0,
    isPlayRequested = playWhenReady && playbackState != Player.STATE_ENDED,
    isPlaying = isPlaying,
    isBuffering = playbackState == Player.STATE_BUFFERING,
    isEnded = playbackState == Player.STATE_ENDED,
    speed = playbackParameters.speed,
)

/** Like 3:07 or 1:02:45. */
fun formatTime(ms: Long): String {
    val seconds = ms / 1000
    return if (seconds >= 3600) {
        String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    } else {
        String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
    }
}

private const val UPDATE_INTERVAL_MS = 250L
