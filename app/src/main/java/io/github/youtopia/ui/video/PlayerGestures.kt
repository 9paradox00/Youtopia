package io.github.youtopia.ui.video

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the gestures over the picture do, the same as in YouTube. */
interface PlayerGestures {
    /** Two fingers change the size of the picture. */
    val isZoomable: Boolean

    /** One finger moves the picture instead of the whole player. */
    val isZoomed: Boolean

    fun onTap()

    /** Two taps on a side, and each one more right after them. */
    fun onSeek(forward: Boolean)

    /** Two taps on a side with two fingers. */
    fun onChapter(forward: Boolean)

    /** A long press, [back] if it's on the left. [onHoldEnd] comes only if this returns true. */
    fun onHold(back: Boolean): Boolean
    fun onHoldEnd()

    /** Up or down. */
    fun onDrag(by: Float)
    fun onDragEnd(velocity: Float)

    fun onZoom(center: Offset, pan: Offset, by: Float)
    fun onZoomEnd()
}

/**
 * Follows the fingers over everything inside this element. A swipe may start on a button as well, but only what the
 * buttons leave alone is a tap or a long press.
 *
 * @param edge a swipe that starts this close to the top or the bottom, in pixels, is meant for the system
 * @param isEnabled whether to follow the next touch. Taking the modifier away instead would also end what goes on inside
 */
@Composable
fun Modifier.playerGestures(gestures: PlayerGestures, edge: Float, isEnabled: Boolean): Modifier {
    val current = rememberUpdatedState(gestures)
    val currentEdge = rememberUpdatedState(edge)
    val currentIsEnabled = rememberUpdatedState(isEnabled)
    return pointerInput(Unit) { detectPlayerGestures({ current.value }, { currentEdge.value }, { currentIsEnabled.value }) }
}

private enum class Gesture { Unknown, Hold, Drag, Zoom, None }

private enum class Side { Left, Middle, Right }

private class Tap(val time: Long, val side: Side, val fingers: Int, val isSeries: Boolean)

private suspend fun PointerInputScope.detectPlayerGestures(
    gestures: () -> PlayerGestures,
    edge: () -> Float,
    isEnabled: () -> Boolean,
) = coroutineScope {
    var lastTap: Tap? = null
    var singleTap: Job? = null

    fun onTap(time: Long, x: Float, fingers: Int) {
        val side = when {
            x < size.width * 0.4f -> Side.Left
            x > size.width * 0.6f -> Side.Right
            else -> Side.Middle
        }
        val last = lastTap?.takeIf {
            val timeout = if (it.isSeries) SERIES_TIMEOUT_MS else viewConfiguration.doubleTapTimeoutMillis
            it.fingers == fingers && it.side == side && time - it.time < timeout
        }
        val isSeries = last != null && side != Side.Middle
        lastTap = Tap(time, side, fingers, isSeries)
        singleTap?.cancel()
        when {
            isSeries && fingers == 2 -> gestures().onChapter(forward = side == Side.Right)
            isSeries -> gestures().onSeek(forward = side == Side.Right)
            fingers > 1 -> {}
            side == Side.Middle -> gestures().onTap()
            else -> singleTap = launch {
                delay(viewConfiguration.doubleTapTimeoutMillis)
                gestures().onTap()
            }
        }
    }

    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (!isEnabled()) return@awaitEachGesture
        val isOnButton = down.isConsumed
        val tracker = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
        var gesture = Gesture.Unknown
        var fingers = 1
        var moved = Offset.Zero
        var zoomed = 1f
        var time = down.uptimeMillis
        var center = down.position

        try {
            while (true) {
                val canHold = gesture == Gesture.Unknown && fingers == 1 && !isOnButton
                val holdIn = viewConfiguration.longPressTimeoutMillis - (time - down.uptimeMillis)
                val event = if (canHold) {
                    withTimeoutOrNull(holdIn.coerceAtLeast(1)) { awaitPointerEvent() }
                } else {
                    awaitPointerEvent()
                }
                if (event == null) {
                    gesture = if (gestures().onHold(back = down.position.x < size.width / 3f)) Gesture.Hold else Gesture.None
                    continue
                }
                time = event.changes.first().uptimeMillis
                val pressed = event.changes.filter { it.pressed }
                if (pressed.isEmpty()) break
                fingers = maxOf(fingers, pressed.size)

                if (gesture == Gesture.Unknown) {
                    // The seek bar has it.
                    if (event.changes.any { it.isConsumed && it.positionChange() != Offset.Zero }) gesture = Gesture.None
                    moved += event.calculatePan()
                    zoomed *= event.calculateZoom()
                    if (pressed.size > 1) center = event.calculateCentroid()
                    val slop = viewConfiguration.touchSlop
                    val hasMoved = moved.getDistance() > slop ||
                        pressed.size > 1 && abs(1 - zoomed) * event.calculateCentroidSize() > slop
                    if (gesture == Gesture.Unknown && hasMoved) {
                        val startsAtEdge = down.position.y < edge() || down.position.y > size.height - edge()
                        gesture = when {
                            fingers > 1 -> if (gestures().isZoomable) Gesture.Zoom else Gesture.None
                            gestures().isZoomed -> Gesture.Zoom
                            abs(moved.y) > abs(moved.x) && !startsAtEdge -> Gesture.Drag
                            else -> Gesture.None
                        }
                        if (gesture != Gesture.None) singleTap?.cancel()
                    }
                }
                when (gesture) {
                    Gesture.Drag -> {
                        val change = event.changes.find { it.id == down.id }?.takeIf { it.pressed } ?: break
                        tracker.addPosition(change.uptimeMillis, change.position)
                        gestures().onDrag(change.positionChange().y)
                    }
                    Gesture.Zoom ->
                        gestures().onZoom(event.calculateCentroid(), event.calculatePan(), event.calculateZoom())
                    else -> {}
                }
                // So that a button under the finger isn't pressed after all.
                if (gesture == Gesture.Drag || gesture == Gesture.Zoom || gesture == Gesture.Hold) {
                    event.changes.forEach { it.consume() }
                }
            }
            if (gesture == Gesture.Unknown && !isOnButton) onTap(time, center.x, fingers.coerceAtMost(2))
        } finally {
            when (gesture) {
                Gesture.Hold -> gestures().onHoldEnd()
                Gesture.Drag -> gestures().onDragEnd(tracker.calculateVelocity().y)
                Gesture.Zoom -> gestures().onZoomEnd()
                else -> {}
            }
        }
    }
}

/** Once a double tap has begun to seek, the next taps may take their time. */
private const val SERIES_TIMEOUT_MS = 650L
