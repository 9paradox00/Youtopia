package io.github.smarttubemobile.ui.video

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.R as Media3R
import androidx.media3.ui.compose.state.rememberPlayPauseButtonState
import androidx.media3.ui.compose.state.rememberProgressStateWithTickInterval
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.Chapter
import io.github.smarttubemobile.data.SkipSegment
import io.github.smarttubemobile.ui.glass.GlassIconButton
import io.github.smarttubemobile.ui.glass.GlassStyles
import io.github.smarttubemobile.ui.glass.GlassSurface
import java.util.Locale

/**
 * Laid over the picture: clear glass that lets the video show, over a dimming layer that keeps it readable on any
 * picture.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerControls(
    player: Player,
    state: PlayerUiState,
    segments: List<SkipSegment>,
    chapters: List<Chapter>,
    isFullscreen: Boolean,
    onSeeking: (Boolean) -> Unit,
    onSettings: () -> Unit,
    onFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    /** Where the finger is on the seek bar, until the player gets there. */
    var seekPosition by remember { mutableStateOf<Long?>(null) }
    var isPrecise by remember { mutableStateOf(false) }

    Box(modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.3f))) {
        val seekingTo = seekPosition
        if (seekingTo != null) {
            SeekingTo(seekingTo, isPrecise, chapters, Modifier.align(Alignment.Center))
        } else {
            GlassIconButton(
                icon = Icons.Default.Settings,
                contentDescription = stringResource(R.string.playback_settings),
                onClick = onSettings,
                modifier = Modifier.align(Alignment.TopEnd).padding(ControlsPadding),
                size = 44.dp,
                style = GlassStyles.Clear,
                tint = Color.White,
            )
            Row(
                modifier = Modifier.align(Alignment.Center),
                horizontalArrangement = Arrangement.spacedBy(28.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnotherVideoButton(Media3R.drawable.media3_icon_previous, R.string.previous_video, state.hasPrevious, player::seekToPrevious)
                if (state.isBuffering) {
                    Box(Modifier.size(PlayButtonSize), Alignment.Center) { PlayerSpinner() }
                } else {
                    PlayPauseButton(player, state.isEnded)
                }
                AnotherVideoButton(Media3R.drawable.media3_icon_next, R.string.next_video, state.hasNext, player::seekToNext)
            }
        }

        GlassSurface(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(ControlsPadding),
            shape = CircleShape,
            style = GlassStyles.Clear,
        ) {
            Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                val progress = rememberProgressStateWithTickInterval(player, tickIntervalMs = PROGRESS_TICK_MS)
                val duration = progress.durationMs.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
                val position = seekPosition ?: progress.currentPositionMs

                TimeText(formatTime(position))
                SeekBar(
                    positionMs = position,
                    bufferedMs = progress.bufferedPositionMs,
                    durationMs = duration,
                    segments = segments,
                    chapters = chapters,
                    onSeeking = { position, precise ->
                        onSeeking(true)
                        seekPosition = position
                        isPrecise = precise
                    },
                    onSeek = {
                        seekPosition?.let(player::seekTo)
                        seekPosition = null
                        onSeeking(false)
                    },
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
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
}

@Composable
private fun AnotherVideoButton(icon: Int, text: Int, isEnabled: Boolean, onClick: () -> Unit) = GlassIconButton(
    icon = ImageVector.vectorResource(icon),
    contentDescription = stringResource(text),
    onClick = onClick,
    size = 52.dp,
    iconSize = 28.dp,
    style = GlassStyles.Clear,
    tint = Color.White,
    enabled = isEnabled,
)

/** Large, since the finger covers the seek bar. */
@Composable
private fun SeekingTo(positionMs: Long, isPrecise: Boolean, chapters: List<Chapter>, modifier: Modifier) {
    val style = TextStyle(color = Color.White, textAlign = TextAlign.Center, shadow = Shadow(Color.Black, blurRadius = 12f))
    Column(modifier.padding(bottom = 36.dp, start = 24.dp, end = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(formatTime(positionMs), style = MaterialTheme.typography.displaySmall.merge(style))
        chapters.lastOrNull { it.startMs <= positionMs }?.title?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium.merge(style), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            stringResource(if (isPrecise) R.string.precise_seeking else R.string.precise_seeking_hint),
            style = MaterialTheme.typography.labelLarge.merge(style),
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun PlayPauseButton(player: Player, isEnded: Boolean) {
    // Also starts over once the video has ended.
    val button = rememberPlayPauseButtonState(player)
    val (icon, text) = when {
        !button.showPlay -> ImageVector.vectorResource(R.drawable.ic_pause) to R.string.pause
        isEnded -> Icons.Default.Refresh to R.string.play
        else -> Icons.Default.PlayArrow to R.string.play
    }
    GlassIconButton(
        icon = icon,
        contentDescription = stringResource(text),
        onClick = button::onClick,
        size = PlayButtonSize,
        iconSize = 44.dp,
        style = GlassStyles.Clear,
        tint = Color.White,
    )
}

/** Room around the controls, so that the glass doesn't touch the edges of the picture. */
val ControlsPadding = 8.dp
private val PlayButtonSize = 76.dp

@Composable
fun PlayerSpinner(modifier: Modifier = Modifier) =
    CircularWavyProgressIndicator(modifier, color = Color.White, trackColor = Color.White.copy(alpha = 0.25f))

@Composable
private fun TimeText(text: String) =
    Text(text, color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1)

/** Like 3:07 or 1:02:45. */
fun formatTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return if (seconds >= 3600) {
        String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    } else {
        String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
    }
}

private const val PROGRESS_TICK_MS = 250L
