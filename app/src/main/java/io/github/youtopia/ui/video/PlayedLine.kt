package io.github.youtopia.ui.video

import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.rememberProgressStateWithTickInterval

/** How much of the video has been played, in the window over other apps: there while its buttons are. */
@Composable
fun PlayedLineWithButtons(player: Player, state: PlayerUiState) {
    val areButtonsShown by rememberArePictureInPictureButtonsShown()
    Box(Modifier.fillMaxSize(), Alignment.BottomCenter) {
        AnimatedVisibility(areButtonsShown && !state.isLive, enter = fadeIn(), exit = fadeOut(tween(100))) {
            // The system rounds the corners of the window.
            PlayedLineOf(player, Modifier.padding(horizontal = 14.dp, vertical = 8.dp).height(4.dp).clip(CircleShape))
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun PlayedLineOf(player: Player, modifier: Modifier) {
    val progress = rememberProgressStateWithTickInterval(player, tickIntervalMs = 500)
    val duration = progress.durationMs
    if (duration != C.TIME_UNSET && duration > 0) PlayedLine(progress.currentPositionMs, duration, modifier, UnderButtons)
}

@Composable
fun PlayedLine(positionMs: Long, durationMs: Long, modifier: Modifier = Modifier, played: Color = Color.Red) {
    Box(modifier.fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.3f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth((positionMs.toFloat() / durationMs).coerceIn(0f, 1f)).background(played))
    }
}

/** The system darkens the window by half under its buttons, and pure red would be hard to see. */
private val UnderButtons = Color(0xFFFF4D4D)
