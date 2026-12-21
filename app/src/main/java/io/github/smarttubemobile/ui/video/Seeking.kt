package io.github.smarttubemobile.ui.video

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.Player
import kotlinx.coroutines.delay

/**
 * Looking for a place in the video: the finger is on the seek bar, or the row of frames is open. The row stays after the
 * finger is lifted, with the video paused at the place it shows, until it's played from there or cancelled.
 */
@Stable
class Seeking(private val player: Player) {
    /** With a fraction, for slow moves to add up. */
    private var position by mutableDoubleStateOf(0.0)

    var isActive by mutableStateOf(false)
        private set

    /** The finger is on the seek bar. */
    private var isOnBar by mutableStateOf(false)

    /** Finer than the seek bar itself goes. */
    var isPrecise by mutableStateOf(false)
        private set

    var isRowOpen by mutableStateOf(false)
        private set

    private var startedAt = 0L
    private var wasPlaying = false

    val positionMs: Long get() = position.toLong()

    fun onBar(positionMs: Long, isPrecise: Boolean, hasFrames: Boolean) {
        if (!isActive) startedAt = player.currentPosition
        isActive = true
        isOnBar = true
        position = positionMs.toDouble()
        this.isPrecise = isPrecise
        if (isPrecise && hasFrames && !isRowOpen) {
            isRowOpen = true
            wasPlaying = player.playWhenReady
            player.pause()
        }
    }

    fun onBarEnd() {
        isOnBar = false
        if (isRowOpen) return
        if (isActive) player.seekTo(positionMs)
        isActive = false
    }

    /** @return false if it's already there */
    fun scrollBy(ms: Float): Boolean {
        val to = (position + ms).coerceIn(0.0, player.duration.takeIf { it != C.TIME_UNSET }?.toDouble() ?: position)
        if (isOnBar || to == position) return false
        position = to
        return true
    }

    fun play() {
        player.seekTo(positionMs)
        player.play()
        end()
    }

    fun cancel() {
        player.seekTo(startedAt)
        if (wasPlaying) player.play()
        end()
    }

    private fun end() {
        isActive = false
        isRowOpen = false
    }

    /** The picture itself follows the row, though not every move of it. */
    @Composable
    fun ShowPicture() {
        if (isRowOpen) LaunchedEffect(positionMs) {
            delay(120)
            player.seekTo(positionMs)
        }
    }
}
