package io.github.smarttubemobile.ui.video

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.Chapter
import io.github.smarttubemobile.data.SkipSegment

/**
 * Shows what's buffered, where the chapters begin and what SponsorBlock skips. The finger seeks finer above the bar: as
 * fine as the row of frames that opens then, or the finer the higher if there are no frames.
 *
 * @param frameRowMsPerPx how far a pixel goes on the row of frames, null if there are none
 * @param onSeeking where the finger is, and whether it has gone up to seek finer
 * @param onSeek the finger is lifted
 */
@Composable
fun SeekBar(
    positionMs: Long,
    bufferedMs: Long,
    durationMs: Long,
    segments: List<SkipSegment>,
    chapters: List<Chapter>,
    frameRowMsPerPx: Float?,
    onSeeking: (positionMs: Long, isPrecise: Boolean) -> Unit,
    onSeek: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (durationMs <= 0) {
        Spacer(modifier.height(48.dp))
        return
    }
    val currentOnSeeking by rememberUpdatedState(onSeeking)
    val currentFrameRow by rememberUpdatedState(frameRowMsPerPx)
    val currentOnSeek by rememberUpdatedState(onSeek)
    val description = stringResource(R.string.playback_position)
    Canvas(
        modifier
            .height(48.dp)
            .semantics {
                contentDescription = description
                stateDescription = formatTime(positionMs)
                progressBarRangeInfo = ProgressBarRangeInfo(positionMs.toFloat().coerceIn(0f, durationMs.toFloat()), 0f..durationMs.toFloat())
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
        val thick = 4.dp.toPx()
        fun x(ms: Long) = size.width * (ms.toFloat() / durationMs).coerceIn(0f, 1f)
        fun bar(fromMs: Long, toMs: Long, color: Color) =
            drawRoundRect(color, Offset(x(fromMs), center.y - thick / 2), Size(x(toMs) - x(fromMs), thick), CornerRadius(thick / 2))
        bar(0, durationMs, Color.White.copy(alpha = 0.3f))
        bar(0, bufferedMs, Color.White.copy(alpha = 0.4f))
        bar(0, positionMs, Color.Red)
        segments.forEach { bar(it.startMs, it.endMs, SegmentColor) }
        chapters.forEach {
            if (it.startMs > 0) drawRect(Color.Black, Offset(x(it.startMs) - 1.dp.toPx(), center.y - thick / 2), Size(2.dp.toPx(), thick))
        }
        drawCircle(Color.Red, 8.dp.toPx(), Offset(x(positionMs), center.y))
    }
}

/** How far the video goes for the same way of the finger, compared to usual, with the finger [up] dp above the bar. */
fun seekPrecision(up: Float): Float = (1 / (1 + ((up - 48) / 24).coerceAtLeast(0f))).coerceAtLeast(1 / 20f)

/** SponsorBlock's own. */
private val SegmentColor = Color(0xFF00D400)
