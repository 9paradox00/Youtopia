package io.github.smarttubemobile.ui.video

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.rememberProgressStateWithTickInterval

/**
 * How much of the video has been played and how much is left, for the window over other apps. It's always there: the
 * buttons of that window are the system's, and it doesn't tell the app when they're shown.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayedTime(player: Player, state: PlayerUiState) {
    val progress = rememberProgressStateWithTickInterval(player, tickIntervalMs = 500)
    val duration = progress.durationMs
    if (duration == C.TIME_UNSET || duration <= 0 || state.isLive) return
    val position = progress.currentPositionMs.coerceIn(0, duration)
    BoxWithConstraints(Modifier.fillMaxSize(), Alignment.BottomCenter) {
        // It belongs to the picture, so it grows with the window and not with the font of the system.
        val size = with(LocalDensity.current) { (maxWidth * 0.05f).coerceIn(9.dp, 16.dp).toSp() }
        val style = TextStyle(Color.White, fontSize = size, fontWeight = FontWeight.Medium, shadow = OverPicture.shadow)
        Column(
            Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f))))
                // The system rounds the corners of the window.
                .padding(start = 14.dp, top = 12.dp, end = 14.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Text(formatTime(position), style = style, maxLines = 1)
                Text(formatTimeLeft(position, duration), style = style, maxLines = 1)
            }
            PlayedLine(position, duration, Modifier.clip(CircleShape))
        }
    }
}

@Composable
fun PlayedLine(positionMs: Long, durationMs: Long, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.3f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth((positionMs.toFloat() / durationMs).coerceIn(0f, 1f)).background(Color.Red))
    }
}

/** Together with [formatTime] of the position it always makes the whole duration, to the second. */
fun formatTimeLeft(positionMs: Long, durationMs: Long): String =
    "−" + formatTime((durationMs / 1000 - positionMs.coerceIn(0, durationMs) / 1000) * 1000)
