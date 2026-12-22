package io.github.youtopia.ui.video

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.youtopia.R
import io.github.youtopia.data.Chapter
import io.github.youtopia.data.SkipSegment

/**
 * Shows what's buffered, where the chapters begin and what SponsorBlock skips. The finger seeks finer above the bar: as
 * fine as the row of frames that opens then, or the finer the higher if there are no frames.
 *
 * @param isPlaying whether the position goes on by itself, which isn't read out each second
 * @param frameRowMsPerPx how far a pixel goes on the row of frames, null if there are none
 * @param onSeeking where the finger is, and whether it has gone up to seek finer
 * @param onSeek the finger is lifted
 */
@Composable
fun SeekBar(
    positionMs: Long,
    bufferedMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    segments: List<SkipSegment>,
    chapters: List<Chapter>,
    frameRowMsPerPx: Float?,
    onSeeking: (positionMs: Long, isPrecise: Boolean) -> Unit,
    onSeek: () -> Unit,
    modifier: Modifier = Modifier,
    thickness: Dp = 3.dp,
    knob: Dp = 6.dp,
    color: Color = Color.Red,
) {
    if (durationMs <= 0) {
        Spacer(modifier)
        return
    }
    val currentOnSeeking by rememberUpdatedState(onSeeking)
    val currentFrameRow by rememberUpdatedState(frameRowMsPerPx)
    val currentOnSeek by rememberUpdatedState(onSeek)
    val description = stringResource(R.string.playback_position)
    val spoken = remember { SpokenPosition() }
    val spokenMs = spoken.at(positionMs, isPlaying)
    Canvas(
        modifier
            .semantics {
                contentDescription = description
                stateDescription = formatTime(spokenMs)
                progressBarRangeInfo = ProgressBarRangeInfo(spokenMs.toFloat().coerceIn(0f, durationMs.toFloat()), 0f..durationMs.toFloat())
                setProgress {
                    currentOnSeeking(it.toLong().coerceIn(0, durationMs), false)
                    currentOnSeek()
                    true
                }
            }
            .pointerInput(durationMs) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    var position = (down.position.x / size.width).coerceIn(0f, 1f)
                    // Once open it stays, and moves the bar up under the finger.
                    var isRowOpen = false
                    currentOnSeeking((position * durationMs).toLong(), false)
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes.find { it.id == down.id }?.takeIf { it.pressed } ?: break
                            val byHeight = seekPrecision((down.position.y - change.position.y).toDp().value)
                            val frameRow = currentFrameRow
                            if (frameRow != null && byHeight < 1f) isRowOpen = true
                            val precision = when {
                                frameRow == null -> byHeight
                                isRowOpen -> (frameRow * size.width / durationMs).coerceAtMost(1f)
                                else -> 1f
                            }
                            position = (position + change.positionChange().x / size.width * precision).coerceIn(0f, 1f)
                            change.consume()
                            currentOnSeeking((position * durationMs).toLong(), isRowOpen || precision < 1f)
                        }
                    } finally {
                        currentOnSeek()
                    }
                }
            },
    ) {
        val thick = thickness.toPx()
        fun x(ms: Long) = size.width * (ms.toFloat() / durationMs).coerceIn(0f, 1f)
        fun bar(fromMs: Long, toMs: Long, color: Color) =
            drawRoundRect(color, Offset(x(fromMs), center.y - thick / 2), Size(x(toMs) - x(fromMs), thick), CornerRadius(thick / 2))
        bar(0, durationMs, Color.White.copy(alpha = 0.3f))
        bar(0, bufferedMs, Color.White.copy(alpha = 0.4f))
        bar(0, positionMs, color)
        segments.forEach { bar(it.startMs, it.endMs, SegmentColor) }
        chapters.forEach {
            if (it.startMs > 0) drawRect(Color.Black, Offset(x(it.startMs) - 1.dp.toPx(), center.y - thick / 2), Size(2.dp.toPx(), thick))
        }
        drawCircle(color, knob.toPx(), Offset(x(positionMs), center.y))
    }
}

/** How far the video goes for the same way of the finger, compared to usual, with the finger [up] dp above the bar. */
fun seekPrecision(up: Float): Float = (1 / (1 + ((up - 48) / 24).coerceAtLeast(0f))).coerceAtLeast(1 / 20f)

/** SponsorBlock's own. */
private val SegmentColor = Color(0xFF00D400)

/**
 * The position for a screen reader. It says every change of what it's at, so it would talk over the video each second.
 * While the video plays the position is only told anew now and then, and at once after a jump.
 */
internal class SpokenPosition {
    private var spokenMs = 0L
    private var lastMs = 0L

    fun at(positionMs: Long, isPlaying: Boolean): Long {
        val isJump = positionMs - lastMs !in 0..JUMP_MS
        lastMs = positionMs
        if (!isPlaying || isJump || positionMs - spokenMs >= SPEAK_EVERY_MS) spokenMs = positionMs
        return spokenMs
    }
}

/** More than passes between two ticks at the highest speed. */
private const val JUMP_MS = 4_000L
private const val SPEAK_EVERY_MS = 30_000L
