package io.github.smarttubemobile.ui.video

import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.rememberPlayPauseButtonState
import androidx.media3.ui.compose.state.rememberProgressStateWithTickInterval
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.SkipSegment
import java.util.Locale

/** Laid over the picture. */
@OptIn(UnstableApi::class)
@Composable
fun PlayerControls(
    player: Player,
    state: PlayerUiState,
    segments: List<SkipSegment>,
    isFullscreen: Boolean,
    onSeeking: (Boolean) -> Unit,
    onSettings: () -> Unit,
    onFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))) {
        IconButton(onSettings, Modifier.align(Alignment.TopEnd)) {
            Icon(Icons.Default.Settings, stringResource(R.string.playback_settings), tint = Color.White)
        }

        if (!state.isBuffering) PlayPauseButton(player, state.isEnded, Modifier.align(Alignment.Center))

        Row(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val progress = rememberProgressStateWithTickInterval(player, tickIntervalMs = PROGRESS_TICK_MS)
            val duration = progress.durationMs.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
            /** Where the finger is, until the player gets there. */
            var seekPosition by remember { mutableStateOf<Long?>(null) }
            val position = seekPosition ?: progress.currentPositionMs

            TimeText(formatTime(position))
            SeekBar(
                positionMs = position,
                bufferedMs = progress.bufferedPositionMs,
                durationMs = duration,
                segments = segments,
                onSeeking = { onSeeking(true); seekPosition = it },
                onSeek = {
                    seekPosition?.let(player::seekTo)
                    seekPosition = null
                    onSeeking(false)
                },
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            TimeText(if (state.isLive) stringResource(R.string.live) else formatTime(duration))
            IconButton(onFullscreen) {
                Icon(
                    ImageVector.vectorResource(if (isFullscreen) R.drawable.ic_fullscreen_exit else R.drawable.ic_fullscreen),
                    stringResource(if (isFullscreen) R.string.exit_fullscreen else R.string.fullscreen),
                    tint = Color.White,
                )
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun PlayPauseButton(player: Player, isEnded: Boolean, modifier: Modifier) {
    // Also starts over once the video has ended.
    val button = rememberPlayPauseButtonState(player)
    IconButton(button::onClick, modifier.size(72.dp).hazeGlass(HazeInput.Sources(SpikeHaze), GlassStyle.clear.then { shape(CircleShape) }), enabled = button.isEnabled) {
        val (icon, text) = when {
            !button.showPlay -> ImageVector.vectorResource(R.drawable.ic_pause) to R.string.pause
            isEnded -> Icons.Default.Refresh to R.string.play
            else -> Icons.Default.PlayArrow to R.string.play
        }
        Icon(icon, stringResource(text), Modifier.size(56.dp), tint = Color.White)
    }
}

@Composable
fun PlayerSpinner(modifier: Modifier = Modifier) = CircularProgressIndicator(modifier, color = Color.White)

@Composable
private fun TimeText(text: String) =
    Text(text, color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1)

/** Shows what's buffered and what SponsorBlock skips. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeekBar(
    positionMs: Long,
    bufferedMs: Long,
    durationMs: Long,
    segments: List<SkipSegment>,
    onSeeking: (Long) -> Unit,
    onSeek: () -> Unit,
    modifier: Modifier,
) {
    if (durationMs <= 0) {
        Spacer(modifier.height(48.dp))
        return
    }
    val description = stringResource(R.string.playback_position)
    val state = remember(durationMs) { SliderState(0f, 0, 0f..durationMs.toFloat()) }
    // The player has the position, the slider only shows it.
    SideEffect { state.value = positionMs.toFloat().coerceIn(0f, durationMs.toFloat()) }
    Slider(
        state = state,
        onValueChange = { onSeeking(it.toLong()) },
        onValueChangeFinished = onSeek,
        modifier = modifier.semantics { contentDescription = description },
        thumb = { Box(Modifier.size(16.dp).background(Color.Red, CircleShape)) },
        track = {
            Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                fun bar(fromMs: Long, toMs: Long, color: Color) {
                    val from = size.width * (fromMs.toFloat() / durationMs).coerceIn(0f, 1f)
                    val to = size.width * (toMs.toFloat() / durationMs).coerceIn(0f, 1f)
                    drawRoundRect(color, Offset(from, 0f), Size(to - from, size.height), CornerRadius(size.height / 2))
                }
                bar(0, durationMs, Color.White.copy(alpha = 0.3f))
                bar(0, bufferedMs, Color.White.copy(alpha = 0.4f))
                bar(0, positionMs, Color.Red)
                segments.forEach { bar(it.startMs, it.endMs, SEGMENT_COLOR) }
            }
        },
    )
}

/** Like 3:07 or 1:02:45. */
fun formatTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return if (seconds >= 3600) {
        String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    } else {
        String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
    }
}

/** SponsorBlock's own. */
private val SEGMENT_COLOR = Color(0xFF00D400)

private const val PROGRESS_TICK_MS = 250L
