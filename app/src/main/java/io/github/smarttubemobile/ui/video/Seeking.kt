package io.github.smarttubemobile.ui.video

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.media3.common.C
import androidx.media3.common.Player
import io.github.smarttubemobile.data.Chapter
import io.github.smarttubemobile.ui.touch.Touch
import io.github.smarttubemobile.ui.touch.play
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

    /** Chapters and the ends are felt as they're passed, and in the open row every frame is, like notches of a dial. */
    @Composable
    fun Felt(chapters: List<Chapter>, durationMs: Long, frameMs: Long?) {
        val haptic = LocalHapticFeedback.current
        if (isActive) LaunchedEffect(chapters, durationMs, frameMs, haptic) {
            var last: SeekPlace? = null
            snapshotFlow { seekPlace(positionMs, chapters, durationMs, frameMs.takeIf { isRowOpen }) }.collect { place ->
                val touch = last?.let(place::touchAfter)
                last = place
                if (touch != null) {
                    haptic.play(touch)
                    // Thrown, the row passes more of them than can be told apart. The last one is felt anyway.
                    delay(NOTCH_MS)
                }
            }
        }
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

/** What there's to feel of a place in the video. [frame] is only known while the row of frames is open. */
data class SeekPlace(val chapter: Int, val isAtEnd: Boolean, val frame: Long?) {
    /** @return null if there's nothing to feel on the way from [last] to here */
    fun touchAfter(last: SeekPlace): Touch? = when {
        // The row opens under the finger.
        last.frame == null && frame != null -> Touch.Threshold
        chapter != last.chapter || isAtEnd && !last.isAtEnd -> Touch.Choice
        frame != null && frame != last.frame -> Touch.Notch
        else -> null
    }
}

fun seekPlace(positionMs: Long, chapters: List<Chapter>, durationMs: Long, frameMs: Long?) = SeekPlace(
    chapter = chapters.indexOfLast { it.startMs <= positionMs },
    isAtEnd = durationMs > 0 && (positionMs <= 0 || positionMs >= durationMs),
    frame = frameMs?.takeIf { it > 0 }?.let { positionMs / it },
)

private const val NOTCH_MS = 35L
