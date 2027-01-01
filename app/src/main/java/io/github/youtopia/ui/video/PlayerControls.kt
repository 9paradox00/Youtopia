package io.github.youtopia.ui.video

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.R as Media3R
import androidx.media3.ui.compose.state.rememberPlayPauseButtonState
import androidx.media3.ui.compose.state.rememberProgressStateWithTickInterval
import io.github.youtopia.R
import io.github.youtopia.data.Chapter
import io.github.youtopia.data.SkipSegment
import io.github.youtopia.data.Storyboard
import io.github.youtopia.data.Video
import io.github.youtopia.playback.UpNext
import io.github.youtopia.ui.common.Cassette
import io.github.youtopia.ui.feed.Thumbnail
import io.github.youtopia.ui.glass.GlassButtonSurface
import io.github.youtopia.ui.glass.GlassIconButton
import io.github.youtopia.ui.glass.GlassStyles
import io.github.youtopia.ui.glass.GlassSurface
import io.github.youtopia.ui.glass.panelShape
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.touch.felt
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt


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
    storyboard: Storyboard?,
    sizes: ControlSizes,
    isFullscreen: Boolean,
    heading: Video?,
    isLiked: Boolean,
    next: Video?,
    nextAtMs: Long?,
    onStay: () -> Unit,
    onSeeking: (Boolean) -> Unit,
    onLike: ((Boolean) -> Unit)?,
    onSubtitles: () -> Unit,
    onChat: (() -> Unit)?,
    onTv: (() -> Unit)?,
    isHeardAlong: Boolean?,
    onHearAlong: (Boolean) -> Unit,
    onSettings: () -> Unit,
    onFullscreen: () -> Unit,
    insets: WindowInsets,
) {
    val seeking = remember(player) { Seeking(player) }
    seeking.ShowPicture()
    val currentOnSeeking by rememberUpdatedState(onSeeking)
    LaunchedEffect(seeking.isActive) { currentOnSeeking(seeking.isActive) }
    DisposableEffect(Unit) { onDispose { currentOnSeeking(false) } }
    BackHandler(enabled = seeking.isRowOpen, onBack = seeking::cancel)

    val progress = rememberProgressStateWithTickInterval(player, tickIntervalMs = PROGRESS_TICK_MS)
    val duration = progress.durationMs.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
    val position = if (seeking.isActive) seeking.positionMs else progress.currentPositionMs
    // The core has something for a stream that is on now as well, but there are no pictures behind it.
    val frames = remember(storyboard, duration, state.isLive) {
        storyboard?.takeIf { duration > 0 && !state.isLive }?.let { Frames(it, duration) }
    }
    seeking.Felt(chapters, duration, frames?.storyboard?.frameMs)
    if (frames != null && seeking.isActive) {
        val context = LocalContext.current
        LaunchedEffect(frames) { frames.load(context) }
        SideEffect { frames.lookAt(position) }
    }

    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (seeking.isActive) 0.5f else 0.3f))) {
        val rowMsPerPx = frames?.let { it.storyboard.frameMs / with(LocalDensity.current) { (sizes.frameRow * it.ratio).toPx() } }
        /** From the left of the controls to that of the seek bar, and its width. */
        var bar by remember { mutableStateOf(0f to 0f) }
        var left by remember { mutableFloatStateOf(0f) }

        Column(Modifier.fillMaxSize().windowInsetsPadding(insets).onGloballyPositioned { left = it.positionInRoot().x }) {
            Box(Modifier.fillMaxWidth().weight(1f)) {
                when {
                    seeking.isRowOpen -> RowControls(seeking, chapters, sizes, insets)
                    !seeking.isActive -> UsualControls(
                        player, state, sizes, insets, heading, isLiked, next, nextAtMs, onStay, onLike, onSubtitles, onChat, onTv,
                        isHeardAlong, onHearAlong, onSettings,
                    )
                    frames == null -> SeekingTo(position, seeking.isPrecise, chapters, Modifier.align(Alignment.Center).inMiddleOfPicture(insets))
                    else -> SeekingTo(position, frames, chapters, finger = bar.first + bar.second * position / duration)
                }
            }
            GlassSurface(
                modifier = Modifier.fillMaxWidth().padding(ControlsPadding),
                shape = CircleShape,
                style = GlassStyles.Clear,
            ) {
                Row(Modifier.height(sizes.bar).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    // The bar says it.
                    TimeText(formatTime(position), Modifier.clearAndSetSemantics {})
                    SeekBar(
                        positionMs = position,
                        bufferedMs = progress.bufferedPositionMs,
                        durationMs = duration,
                        isPlaying = state.isPlaying,
                        segments = segments,
                        chapters = chapters,
                        frameRowMsPerPx = rowMsPerPx,
                        onSeeking = { to, isPrecise -> seeking.onBar(to, isPrecise, hasFrames = frames != null) },
                        onSeek = seeking::onBarEnd,
                        modifier = Modifier.weight(1f).fillMaxHeight().padding(horizontal = 10.dp)
                            .onGloballyPositioned { bar = it.positionInRoot().x - left to it.size.width.toFloat() },
                    )
                    TimeText(if (state.isLive) stringResource(R.string.live) else formatTime(duration))
                    Box(Modifier.fillMaxHeight().width(44.dp).clickable(role = Role.Button, onClick = onFullscreen.felt()), Alignment.Center) {
                        Icon(
                            ImageVector.vectorResource(if (isFullscreen) R.drawable.ic_fullscreen_exit else R.drawable.ic_fullscreen),
                            stringResource(if (isFullscreen) R.string.exit_fullscreen else R.string.fullscreen),
                            Modifier.size(sizes.bar * 0.56f),
                            tint = Color.White,
                        )
                    }
                }
            }
            AnimatedVisibility(
                visible = seeking.isRowOpen,
                enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
            ) {
                if (frames != null && rowMsPerPx != null) FrameRow(
                    frames = frames,
                    positionMs = position,
                    msPerPx = rowMsPerPx,
                    onScroll = seeking::scrollBy,
                    modifier = Modifier.fillMaxWidth()
                        .padding(start = ControlsPadding, end = ControlsPadding, bottom = ControlsPadding).height(sizes.frameRow),
                )
            }
        }
    }
}

@Composable
private fun BoxScope.UsualControls(
    player: Player,
    state: PlayerUiState,
    sizes: ControlSizes,
    insets: WindowInsets,
    heading: Video?,
    isLiked: Boolean,
    next: Video?,
    nextAtMs: Long?,
    onStay: () -> Unit,
    onLike: ((Boolean) -> Unit)?,
    onSubtitles: () -> Unit,
    onChat: (() -> Unit)?,
    onTv: (() -> Unit)?,
    isHeardAlong: Boolean?,
    onHearAlong: (Boolean) -> Unit,
    onSettings: () -> Unit,
) {
    Row(
        // The button in the left corner stays there without the player as well, so it isn't here.
        Modifier.fillMaxWidth().padding(ControlsPadding).padding(start = sizes.corner + 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Large text makes it higher than the buttons, which stay where they are.
        Box(Modifier.weight(1f).heightIn(min = sizes.corner), Alignment.CenterStart) { if (heading != null) Heading(heading) }
        if (isHeardAlong != null) CornerButton(
            ImageVector.vectorResource(if (isHeardAlong) Media3R.drawable.media3_icon_volume_up else Media3R.drawable.media3_icon_volume_off),
            if (isHeardAlong) R.string.tv_mute else R.string.tv_unmute, sizes, { onHearAlong(!isHeardAlong) },
        )
        if (onTv != null) CornerButton(ImageVector.vectorResource(R.drawable.ic_tv_send), R.string.send_to_tv, sizes, onTv)
        if (state.subtitles.isNotEmpty()) {
            val areShown = state.shownSubtitles != null
            CornerButton(
                ImageVector.vectorResource(if (areShown) R.drawable.ic_subtitles_on else R.drawable.ic_subtitles),
                if (areShown) R.string.turn_off_subtitles else R.string.turn_on_subtitles,
                sizes,
                onSubtitles,
            )
        }
        if (onChat != null) CornerButton(ImageVector.vectorResource(R.drawable.ic_comment), R.string.live_chat, sizes, onChat)
        CornerButton(Icons.Default.Settings, R.string.playback_settings, sizes, onSettings)
    }
    // The bar below has as much room around it.
    if (onLike != null) LikeOverPicture(isLiked, sizes.like, onLike, Modifier.align(Alignment.BottomStart).padding(start = ControlsPadding))
    // Of one opened by its address there may be nothing to show.
    val offered = next?.takeIf { state.isEnded && state.hasNext && it.title.isNotBlank() }
    Row(
        modifier = Modifier.align(Alignment.Center).inMiddleOfPicture(insets).offset(y = sizes.bar / 2 + ControlsPadding)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(if (offered == null) sizes.between else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Beside the offer there's only room for what can be used.
        if (offered == null || state.hasPrevious && nextAtMs == null) {
            AnotherVideoButton(Media3R.drawable.media3_icon_previous, R.string.previous_video, state.hasPrevious, sizes.anotherVideo, player::seekToPrevious)
        }
        if (state.isBuffering) {
            Box(Modifier.size(sizes.play), Alignment.Center) { PlayerSpinner(width = sizes.play) }
        } else {
            PlayPauseButton(player, state.isEnded, sizes.play)
        }
        if (offered != null) {
            NextVideo(offered, nextAtMs, sizes, player::seekToNext, Modifier.weight(1f, fill = false))
            if (nextAtMs != null) CornerButton(Icons.Default.Close, R.string.cancel, sizes, onStay)
        } else {
            AnotherVideoButton(Media3R.drawable.media3_icon_next, R.string.next_video, state.hasNext, sizes.anotherVideo, player::seekToNext)
        }
    }
}

/** What's on, for when that isn't written below the picture. */
@Composable
private fun Heading(video: Video) = Column(Modifier.padding(start = 8.dp)) {
    val style = TextStyle(color = Color.White, shadow = OverPicture.shadow)
    Text(video.title, style = MaterialTheme.typography.titleMedium.merge(style), maxLines = 1, overflow = TextOverflow.Ellipsis)
    video.channelName?.let {
        Text(
            it,
            style = MaterialTheme.typography.bodyMedium.merge(style),
            color = Color.White.copy(alpha = 0.85f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val Video.channelName: String? get() = author ?: subtitle?.substringBefore(" • ")

@Composable
private fun LikeOverPicture(isLiked: Boolean, size: Dp, onLike: (Boolean) -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val description = stringResource(R.string.like)
    GlassButtonSurface(
        onClick = { onLike(!isLiked) },
        modifier = modifier.size(size).semantics {
            contentDescription = description
            toggleableState = ToggleableState(isLiked)
        },
        style = GlassStyles.Clear,
        touch = if (isLiked) Touch.Off else Touch.Done,
    ) {
        if (isLiked) Box(Modifier.matchParentSize().background(colors.primaryContainer))
        LikeIcon(isLiked, size * 0.54f, tint = if (isLiked) colors.onPrimaryContainer else Color.White)
    }
}

@Composable
private fun CornerButton(
    icon: ImageVector,
    text: Int,
    sizes: ControlSizes,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    touch: Touch = Touch.Press,
) = GlassIconButton(
    icon = icon,
    contentDescription = stringResource(text),
    onClick = onClick,
    modifier = modifier,
    touch = touch,
    size = sizes.corner,
    iconSize = sizes.corner * 0.54f,
    style = GlassStyles.Clear,
    tint = Color.White,
)

/** What to go on with, offered once the video is over. @param startsAtMs when it begins by itself, null if it doesn't */
@Composable
private fun NextVideo(video: Video, startsAtMs: Long?, sizes: ControlSizes, onClick: () -> Unit, modifier: Modifier) = GlassButtonSurface(
    onClick = onClick,
    modifier = modifier.widthIn(max = 420.dp),
    shape = panelShape(24.dp),
    style = GlassStyles.Clear,
    touch = Touch.Key,
) {
    Row(
        // Clear glass alone wouldn't keep the text readable over a bright picture.
        Modifier.background(Color.Black.copy(alpha = 0.35f)).padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.height(sizes.nextPicture).aspectRatio(16f / 9)) {
            // Its length would only get in the way of the seconds.
            Thumbnail(if (startsAtMs == null) video else video.copy(badge = null), Modifier.matchParentSize(), panelShape(16.dp))
            if (startsAtMs != null) Countdown(startsAtMs, Modifier.matchParentSize().clip(panelShape(16.dp)))
        }
        Column(Modifier.weight(1f, fill = false).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val style = TextStyle(color = Color.White, shadow = OverPicture.shadow)
            Text(
                stringResource(if (startsAtMs == null) R.string.next_video else R.string.next_starts),
                style = MaterialTheme.typography.labelMedium.merge(style),
                maxLines = 1,
            )
            Text(video.title, style = MaterialTheme.typography.titleSmall.merge(style), maxLines = 2, overflow = TextOverflow.Ellipsis)
            video.channelName?.let {
                Text(it, style = MaterialTheme.typography.bodySmall.merge(style), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The seconds left, and a ring that closes as they go. */
@Composable
private fun Countdown(toMs: Long, modifier: Modifier) {
    val left = remember(toMs) { mutableLongStateOf(toMs - SystemClock.elapsedRealtime()) }
    LaunchedEffect(toMs) { while (true) withFrameMillis { left.longValue = toMs - SystemClock.elapsedRealtime() } }
    val seconds by remember(toMs) { derivedStateOf { ceil(left.longValue / 1000f).toInt().coerceAtLeast(0) } }
    Box(modifier.background(Color.Black.copy(alpha = 0.5f)).clearAndSetSemantics {}, Alignment.Center) {
        CircularProgressIndicator(
            progress = { 1 - left.longValue / UpNext.COUNTDOWN_MS.toFloat() },
            modifier = Modifier.fillMaxHeight(0.72f).aspectRatio(1f),
            color = Color.White,
            strokeWidth = 3.dp,
            trackColor = Color.White.copy(alpha = 0.3f),
            gapSize = 0.dp,
        )
        Text(seconds.toString(), color = Color.White, style = MaterialTheme.typography.titleMedium)
    }
}

/** From the middle of what the [insets] leave to that of the whole picture: the camera is only on one side of it. */
private fun Modifier.inMiddleOfPicture(insets: WindowInsets, isVertically: Boolean = true) = absoluteOffset {
    val x = insets.getRight(this, LayoutDirection.Ltr) - insets.getLeft(this, LayoutDirection.Ltr)
    val y = if (isVertically) insets.getBottom(this) - insets.getTop(this) else 0
    IntOffset(x / 2, y / 2)
}

/** Over the open row of frames. As in YouTube, a tap anywhere above it plays from the chosen place. */
@Composable
private fun BoxScope.RowControls(seeking: Seeking, chapters: List<Chapter>, sizes: ControlSizes, insets: WindowInsets) {
    Box(Modifier.matchParentSize().clickable(interactionSource = null, indication = null, onClick = seeking::play.felt(Touch.Key)))
    Column(
        Modifier.matchParentSize().inMiddleOfPicture(insets, isVertically = false).padding(top = 8.dp, start = 60.dp, end = 60.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ChapterAt(seeking.positionMs, chapters)
        // Whatever is left of a small player.
        BoxWithConstraints(Modifier.weight(1f), Alignment.Center) {
            val size = minOf(maxHeight, sizes.play)
            GlassIconButton(
                icon = Icons.Default.PlayArrow,
                contentDescription = stringResource(R.string.play),
                onClick = seeking::play,
                touch = Touch.Key,
                size = size,
                iconSize = size * 0.6f,
                style = GlassStyles.Clear,
                tint = Color.White,
            )
        }
    }
    GlassIconButton(
        icon = Icons.Default.Close,
        contentDescription = stringResource(R.string.cancel),
        onClick = seeking::cancel,
        modifier = Modifier.align(Alignment.TopStart).padding(ControlsPadding),
        size = sizes.corner,
        iconSize = sizes.corner * 0.54f,
        style = GlassStyles.Clear,
        tint = Color.White,
    )
}

@Composable
private fun AnotherVideoButton(icon: Int, text: Int, isEnabled: Boolean, size: Dp, onClick: () -> Unit) = GlassIconButton(
    icon = ImageVector.vectorResource(icon),
    contentDescription = stringResource(text),
    onClick = onClick,
    size = size,
    iconSize = size * 0.54f,
    style = GlassStyles.Clear,
    tint = Color.White,
    enabled = isEnabled,
    touch = Touch.Key,
)

/** The frame the [finger] is at goes along over it. */
@Composable
private fun BoxScope.SeekingTo(positionMs: Long, frames: Frames, chapters: List<Chapter>, finger: Float) {
    Text(
        stringResource(R.string.precise_seeking_hint),
        Modifier.align(Alignment.TopCenter).padding(12.dp),
        style = MaterialTheme.typography.labelLarge.merge(OverPicture),
    )
    Column(Modifier.align(Alignment.BottomStart).padding(top = 36.dp)) {
        FramePreview(frames, positionMs, Modifier.weight(1f, fill = false).centeredAt(finger).heightIn(max = 140.dp))
        Text(formatTime(positionMs), Modifier.centeredAt(finger), style = MaterialTheme.typography.labelLarge.merge(OverPicture))
        ChapterAt(positionMs, chapters, Modifier.centeredAt(finger))
    }
}

/** Takes the whole width, with the content as close to [x] as it fits. */
private fun Modifier.centeredAt(x: Float) = layout { measurable, constraints ->
    val space = ControlsPadding.roundToPx()
    val width = constraints.maxWidth
    val content = measurable.measure(constraints.copy(minWidth = 0, maxWidth = (width - 2 * space).coerceAtLeast(0)))
    layout(width, content.height) {
        content.place((x - content.width / 2f).roundToInt().coerceIn(space, maxOf(space, width - content.width - space)), 0)
    }
}

/** For a video without frames. Large, since the finger covers the seek bar. */
@Composable
private fun SeekingTo(positionMs: Long, isPrecise: Boolean, chapters: List<Chapter>, modifier: Modifier) {
    Column(modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        TimeAndChapter(positionMs, chapters, MaterialTheme.typography.displaySmall)
        Text(
            stringResource(if (isPrecise) R.string.precise_seeking else R.string.precise_seeking_hint),
            style = MaterialTheme.typography.labelLarge.merge(OverPicture),
        )
    }
}

@Composable
private fun TimeAndChapter(positionMs: Long, chapters: List<Chapter>, timeStyle: TextStyle, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(formatTime(positionMs), style = timeStyle.merge(OverPicture))
        ChapterAt(positionMs, chapters)
    }
}

@Composable
private fun ChapterAt(positionMs: Long, chapters: List<Chapter>, modifier: Modifier = Modifier) {
    val title = chapters.lastOrNull { it.startMs <= positionMs }?.title ?: return
    Text(title, modifier, style = MaterialTheme.typography.bodyMedium.merge(OverPicture), maxLines = 1, overflow = TextOverflow.Ellipsis)
}

val OverPicture = TextStyle(color = Color.White, textAlign = TextAlign.Center, shadow = Shadow(Color.Black, blurRadius = 12f))

@OptIn(UnstableApi::class)
@Composable
private fun PlayPauseButton(player: Player, isEnded: Boolean, size: Dp) {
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
        touch = Touch.Key,
        size = size,
        iconSize = size * 0.58f,
        style = GlassStyles.Clear,
        tint = Color.White,
    )
}

/** Room around the controls, so that the glass doesn't touch the edges of the picture. */
val ControlsPadding = 8.dp

@Composable
fun PlayerSpinner(modifier: Modifier = Modifier, width: Dp) = Cassette(modifier, width, isOverPicture = true)

@Composable
private fun TimeText(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1)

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
