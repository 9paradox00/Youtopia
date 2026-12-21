package io.github.smarttubemobile.ui.video

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.rememberPlayPauseButtonState
import androidx.media3.ui.compose.state.rememberProgressStateWithTickInterval
import io.github.smarttubemobile.R
import io.github.smarttubemobile.ui.touch.Touch
import io.github.smarttubemobile.ui.touch.felt
import io.github.smarttubemobile.ui.touch.play
import kotlin.math.abs


val MiniShape = RoundedCornerShape(16.dp)

/** How much of the small window is left in sight when it's behind a side of the screen. */
val MiniEdge = 32.dp

/**
 * Laid over the picture in the small window. A tap brings the video's screen back, two taps change the size, as do two
 * fingers, a drag moves the window: to another corner, behind a side, or down, which closes the video.
 */
@OptIn(UnstableApi::class)
@Composable
fun MiniPlayer(player: Player?, state: PlayerUiState?, window: MiniWindow, onExpand: () -> Unit, onClose: () -> Unit) {
    val expand by rememberUpdatedState(onExpand)
    val close by rememberUpdatedState(onClose)
    val name = stringResource(R.string.mini_player)
    val closeText = stringResource(R.string.close)
    val haptic by rememberUpdatedState(LocalHapticFeedback.current)
    Box(
        Modifier
            .fillMaxSize()
            .border(1.dp, Color.White.copy(alpha = 0.18f), MiniShape)
            .clip(MiniShape)
            .semantics {
                contentDescription = name
                onClick { expand(); true }
                customActions = listOf(CustomAccessibilityAction(closeText) { close(); true })
            }
            .pointerInput(window) {
                detectTapGestures(
                    onDoubleTap = {
                        haptic.play(Touch.Press)
                        if (window.isHidden) window.show() else window.toggleSize()
                    },
                    onTap = {
                        haptic.play(Touch.Press)
                        if (window.isHidden) window.show() else expand()
                    },
                )
            }
            .pointerInput(window) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val tracker = VelocityTracker().apply { addPosition(down.uptimeMillis, Offset.Zero) }
                    var moved = Offset.Zero
                    var zoomed = 1f
                    var isDragged = false
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.none { it.pressed }) break
                        val pan = event.calculatePan()
                        val zoom = event.calculateZoom()
                        moved += pan
                        zoomed *= zoom
                        if (!isDragged) {
                            isDragged = moved.getDistance() > viewConfiguration.touchSlop ||
                                abs(1 - zoomed) * event.calculateCentroidSize() > viewConfiguration.touchSlop
                        }
                        if (isDragged) {
                            // The window itself moves, so its own coordinates don't tell the speed.
                            tracker.addPosition(event.changes.first().uptimeMillis, moved)
                            window.move(pan, zoom)
                            event.changes.forEach { it.consume() }
                        }
                    }
                    if (isDragged) {
                        val wasHidden = window.isHidden
                        window.settle(tracker.calculateVelocity()) {
                            haptic.play(Touch.Threshold)
                            close()
                        }
                        if (window.isHidden && !wasHidden) haptic.play(Touch.Threshold)
                    }
                }
            },
    ) {
        if (window.isHidden) {
            HiddenEdge(isAtRight = window.isHiddenAtRight)
        } else if (player != null && state != null) {
            if (state.isBuffering) {
                PlayerSpinner(Modifier.align(Alignment.Center).size(36.dp))
            } else {
                PlayPause(player, state.isEnded, Modifier.align(Alignment.Center))
            }
            val progress = rememberProgressStateWithTickInterval(player, tickIntervalMs = 500)
            val duration = progress.durationMs
            if (duration != C.TIME_UNSET && duration > 0 && !state.isLive) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.3f))) {
                    Box(
                        Modifier.fillMaxHeight().fillMaxWidth((progress.currentPositionMs.toFloat() / duration).coerceIn(0f, 1f))
                            .background(Color.Red),
                    )
                }
            }
        }
    }
}

/** The arrow tells that there's something to pull out. */
@Composable
private fun BoxScope.HiddenEdge(isAtRight: Boolean) {
    Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.6f)))
    Box(
        Modifier.align(if (isAtRight) Alignment.CenterStart else Alignment.CenterEnd).width(MiniEdge).fillMaxHeight(),
        Alignment.Center,
    ) {
        Icon(
            if (isAtRight) Icons.AutoMirrored.Filled.KeyboardArrowLeft else Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = Color.White,
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun PlayPause(player: Player, isEnded: Boolean, modifier: Modifier) {
    val button = rememberPlayPauseButtonState(player)
    Box(
        modifier.padding(4.dp).size(44.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f))
            .clickable(onClick = button::onClick.felt(Touch.Key)),
        Alignment.Center,
    ) {
        Icon(
            when {
                !button.showPlay -> ImageVector.vectorResource(R.drawable.ic_pause)
                isEnded -> Icons.Default.Refresh
                else -> Icons.Default.PlayArrow
            },
            stringResource(if (button.showPlay) R.string.play else R.string.pause),
            Modifier.size(26.dp),
            tint = Color.White,
        )
    }
}
