package io.github.smarttubemobile.ui.video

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
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.SkipSegment

/** Laid over the picture. */
@Composable
fun PlayerControls(
    progress: PlaybackProgress,
    segments: List<SkipSegment>,
    isLive: Boolean,
    isLoading: Boolean,
    isFullscreen: Boolean,
    onPlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onSeeking: (Boolean) -> Unit,
    onSettings: () -> Unit,
    onFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))) {
        IconButton(onSettings, Modifier.align(Alignment.TopEnd)) {
            Icon(Icons.Default.Settings, stringResource(R.string.playback_settings), tint = Color.White)
        }

        if (!isLoading && !progress.isBuffering) {
            IconButton(onPlayPause, Modifier.align(Alignment.Center).size(72.dp)) {
                val (icon, text) = when {
                    progress.isPlayRequested -> ImageVector.vectorResource(R.drawable.ic_pause) to R.string.pause
                    progress.isEnded -> Icons.Default.Refresh to R.string.play
                    else -> Icons.Default.PlayArrow to R.string.play
                }
                Icon(icon, stringResource(text), Modifier.size(56.dp), tint = Color.White)
            }
        }

        Row(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            /** Where the finger is, until the player gets there. */
            var seekPosition by remember { mutableStateOf<Long?>(null) }
            val position = seekPosition ?: progress.positionMs

            TimeText(formatTime(position))
            SeekBar(
                positionMs = position,
                progress = progress,
                segments = segments,
                onSeeking = { onSeeking(true); seekPosition = it },
                onSeek = { seekPosition?.let(onSeek); seekPosition = null; onSeeking(false) },
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            TimeText(if (isLive) stringResource(R.string.live) else formatTime(progress.durationMs))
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

@Composable
fun PlayerSpinner(modifier: Modifier = Modifier) = CircularProgressIndicator(modifier, color = Color.White)

@Composable
private fun TimeText(text: String) =
    Text(text, color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeekBar(
    positionMs: Long,
    progress: PlaybackProgress,
    segments: List<SkipSegment>,
    onSeeking: (Long) -> Unit,
    onSeek: () -> Unit,
    modifier: Modifier,
) {
    val duration = progress.durationMs
    val description = stringResource(R.string.playback_position)
    if (duration <= 0) {
        Spacer(modifier.height(48.dp))
        return
    }
    val state = remember(duration) { SliderState(0f, 0, 0f..duration.toFloat()) }
    // The player has the position, the slider only shows it.
    SideEffect { state.value = positionMs.toFloat().coerceIn(0f, duration.toFloat()) }
    Slider(
        state = state,
        onValueChange = { onSeeking(it.toLong()) },
        onValueChangeFinished = onSeek,
        modifier = modifier.semantics { contentDescription = description },
        thumb = { Box(Modifier.size(16.dp).background(Color.Red, CircleShape)) },
        track = {
            Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                fun bar(fromMs: Long, toMs: Long, color: Color) {
                    val from = size.width * (fromMs.toFloat() / duration).coerceIn(0f, 1f)
                    val to = size.width * (toMs.toFloat() / duration).coerceIn(0f, 1f)
                    drawRoundRect(color, Offset(from, 0f), Size(to - from, size.height), CornerRadius(size.height / 2))
                }
                bar(0, duration, Color.White.copy(alpha = 0.3f))
                bar(0, progress.bufferedMs, Color.White.copy(alpha = 0.4f))
                bar(0, positionMs, Color.Red)
                segments.forEach { bar(it.startMs, it.endMs, SEGMENT_COLOR) }
            }
        },
    )
}

/** SponsorBlock's own. */
private val SEGMENT_COLOR = Color(0xFF00D400)
