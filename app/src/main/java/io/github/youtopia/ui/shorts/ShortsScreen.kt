package io.github.youtopia.ui.shorts

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutBack
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.toRect
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.modifiers.resizeWithContentScale
import androidx.media3.ui.compose.state.rememberPresentationState
import androidx.media3.ui.compose.state.rememberProgressStateWithTickInterval
import coil3.compose.AsyncImage
import io.github.youtopia.R
import io.github.youtopia.data.AppError
import io.github.youtopia.data.Channel
import io.github.youtopia.data.Mark
import io.github.youtopia.data.SkipSegment
import io.github.youtopia.data.Video
import io.github.youtopia.data.VideoDetails
import io.github.youtopia.data.YouTubeLink
import io.github.youtopia.data.countWithMark
import io.github.youtopia.downloads.DownloadState
import io.github.youtopia.downloads.VideoDownload
import io.github.youtopia.ui.common.MarkMessages
import io.github.youtopia.ui.common.MaxTextWidth
import io.github.youtopia.ui.glass.GlassCover
import io.github.youtopia.ui.glass.GlassScreen
import io.github.youtopia.ui.glass.GlassSnackbar
import io.github.youtopia.ui.glass.glassContent
import io.github.youtopia.ui.glass.sideInsets
import io.github.youtopia.ui.theme.DarkTheme
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.touch.felt
import io.github.youtopia.ui.touch.play
import io.github.youtopia.ui.video.AskForNotifications
import io.github.youtopia.ui.video.AutoPictureInPicture
import io.github.youtopia.ui.video.ChannelRow
import io.github.youtopia.ui.video.ChannelRowHeight
import io.github.youtopia.ui.video.CommentsPanel
import io.github.youtopia.ui.video.DownloadIcon
import io.github.youtopia.ui.video.DownloadSheets
import io.github.youtopia.ui.video.HideVideoWhenUnseen
import io.github.youtopia.ui.video.LikeIcon
import io.github.youtopia.ui.video.LocalTextLinks
import io.github.youtopia.ui.video.OverPicture
import io.github.youtopia.ui.video.PictureSurface
import io.github.youtopia.ui.video.PlayerError
import io.github.youtopia.ui.video.PlayerSpinner
import io.github.youtopia.ui.video.PlayerUiState
import io.github.youtopia.ui.video.SeekBar
import io.github.youtopia.ui.video.Seeking
import io.github.youtopia.ui.video.SkipMessages
import io.github.youtopia.ui.video.SleepMessages
import io.github.youtopia.ui.video.VideoViewModel
import io.github.youtopia.ui.video.downloadText
import io.github.youtopia.ui.video.rememberIsInPictureInPicture
import io.github.youtopia.ui.video.rememberPlayerUiState
import io.github.youtopia.ui.video.rememberTextLinks
import io.github.youtopia.ui.video.share
import io.github.youtopia.ui.video.tellTouches
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop

/**
 * A video as tall as the screen, with the next and the previous one a swipe away. It goes round until left. There's no
 * small window for it: going back stops it.
 */
@Composable
fun ShortsScreen(
    video: Video,
    shorts: List<Video>,
    viewModel: VideoViewModel,
    onChannelClick: (channel: Channel, videoId: String) -> Unit,
    onLink: (YouTubeLink) -> Unit,
    onSignIn: (hasAccounts: Boolean) -> Unit,
    onCovering: (Boolean) -> Unit,
) = DarkTheme {
    val player by viewModel.player.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val loadedId by viewModel.loaded.collectAsStateWithLifecycle()
    val details by viewModel.details.collectAsStateWithLifecycle()
    val comments by viewModel.comments.collectAsStateWithLifecycle()
    val marks by viewModel.marks.collectAsStateWithLifecycle()
    val thread by viewModel.thread.collectAsStateWithLifecycle()
    val download by viewModel.download.collectAsStateWithLifecycle()
    val playerState = player?.let { rememberPlayerUiState(it) }
    val isInPictureInPicture = rememberIsInPictureInPicture()
    var areCommentsOpen by rememberSaveable(video.id) { mutableStateOf(false) }
    var isDownloadOpen by remember(video.id) { mutableStateOf(false) }
    val commentsState = key(video.id) { rememberLazyListState() }
    val snackbar = remember { SnackbarHostState() }
    var pictureBounds by remember { mutableStateOf(Rect.Zero) }

    val pager = rememberPagerState(shorts.indexOfFirst { it.id == video.id }.coerceAtLeast(0)) { shorts.size }
    val currentShorts by rememberUpdatedState(shorts)
    LaunchedEffect(pager) {
        // The first one is open already.
        snapshotFlow { pager.settledPage }.drop(1).collect { page -> currentShorts.getOrNull(page)?.let(viewModel::showShort) }
    }
    // The next one may be asked for with headphones as well.
    LaunchedEffect(video.id) {
        val page = shorts.indexOfFirst { it.id == video.id }
        if (page >= 0 && page != pager.currentPage && !pager.isScrollInProgress) pager.scrollToPage(page)
    }

    val currentOnCovering by rememberUpdatedState(onCovering)
    DisposableEffect(Unit) {
        currentOnCovering(true)
        onDispose { currentOnCovering(false) }
    }
    LightBarIcons()
    HideVideoWhenUnseen(player)
    AskForNotifications(viewModel::shouldAskForNotifications)
    SkipMessages(snackbar, viewModel.skipped) { player?.seekTo(it) }
    SleepMessages(snackbar, viewModel.slept, viewModel::sleepLater)
    MarkMessages(snackbar, viewModel.markProblems, isEnabled = true, onSignIn)
    player?.let {
        if (playerState != null) AutoPictureInPicture(
            player = it,
            isEnabled = settings.pictureInPicture && playerState.isPlaying && status.error == null,
            isPlaying = playerState.isPlaying,
            videoWidth = playerState.videoWidth,
            videoHeight = playerState.videoHeight,
            bounds = { pictureBounds.takeIf { bounds -> !pager.isScrollInProgress && !bounds.isEmpty } },
        )
    }
    LaunchedEffect(isInPictureInPicture) { if (isInPictureInPicture) isDownloadOpen = false }
    val isLiked = marks[Mark.VideoLike(video.id)] ?: (details?.isLiked == true)
    val links = rememberTextLinks(playerState?.durationMs, viewModel::reopen, onLink)
    BackHandler(enabled = !isDownloadOpen && !areCommentsOpen, onBack = viewModel::close)

    val isActive = playerState != null && (playerState.isPlaying || playerState.isBuffering) && status.error == null
    val cover = remember { GlassCover() }
    GlassScreen(
        modifier = Modifier.tellTouches(cover).then(if (isActive) Modifier.keepScreenOn() else Modifier),
        cover = cover,
        background = { Box(Modifier.fillMaxSize().background(Color.Black)) },
    ) {
        VerticalPager(
            state = pager,
            modifier = Modifier.fillMaxSize().onLayoutRectChanged(0, 0) { cover.placePicture(it.boundsInWindow.toRect()) },
            beyondViewportPageCount = 1,
            key = { shorts[it].id },
            userScrollEnabled = !isInPictureInPicture,
        ) { page ->
            val short = shorts[page]
            val isOpen = short.id == video.id
            ShortPicture(
                short = short,
                player = player.takeIf { isOpen },
                state = playerState.takeIf { isOpen },
                isLoaded = isOpen && loadedId == short.id,
                error = status.error.takeIf { isOpen },
                isLiked = isOpen && isLiked,
                // Until it's known whether it's liked there's nothing to change. A second time it stays liked.
                onLike = { if (isOpen && details != null && !isLiked) viewModel.setLiked(true) },
                fillsWindow = isInPictureInPicture,
                // The glass sees the picture only if it's drawn, and a surface of its own may lag behind a swipe.
                isDrawn = cover.isCovered || cover.isTouched || pager.isScrollInProgress,
                onRetry = viewModel::retry,
                onBounds = { if (isOpen) pictureBounds = it },
            )
        }

        if (!isInPictureInPicture) {
            BackButton(
                viewModel::close,
                Modifier.statusBarsPadding().windowInsetsPadding(sideInsets).padding(horizontal = 12.dp, vertical = 8.dp),
            )
            val side = roomBesidePicture()
            // It belongs to the screen rather than to the page, which is what the glass shows, and goes while another one comes.
            val shown = shorts.getOrNull(pager.currentPage) ?: video
            val isShownOpen = shown.id == video.id
            val moving = Modifier
                .graphicsLayer { alpha = (1 - abs(pager.currentPageOffsetFraction) * 3).coerceIn(0f, 1f) }
                // A swipe that begins on a button goes on to the next one as well.
                .scrollable(pager, Orientation.Vertical, reverseDirection = true, flingBehavior = PagerDefaults.flingBehavior(pager))
            val buttons = @Composable { modifier: Modifier ->
                ShortButtons(
                    video = shown,
                    details = details.takeIf { isShownOpen },
                    marks = marks,
                    download = download.takeIf { isShownOpen },
                    hasComments = isShownOpen && comments != null,
                    onLike = viewModel::setLiked,
                    onComments = { areCommentsOpen = true },
                    onDownload = {
                        if (isShownOpen) {
                            if (download == null) viewModel.loadDownloadOptions()
                            isDownloadOpen = true
                        }
                    },
                    modifier = modifier.then(moving),
                )
            }
            val info = @Composable { modifier: Modifier ->
                ShortInfo(
                    video = shown,
                    player = player.takeIf { isShownOpen },
                    segments = status.segments,
                    details = details.takeIf { isShownOpen },
                    marks = marks,
                    onChannelClick = { onChannelClick(it, shown.id) },
                    onSubscribe = viewModel::setSubscribed,
                    modifier = modifier.then(moving),
                )
            }
            if (side == null) {
                // Beside the buttons a tap goes through to the picture.
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                    buttons(Modifier.align(Alignment.End).windowInsetsPadding(sideInsets).padding(end = 4.dp, bottom = 8.dp))
                    info(Modifier.background(Shade))
                }
            } else {
                // On the picture's right edge.
                buttons(Modifier.align(Alignment.BottomEnd).padding(end = side + 4.dp, bottom = 12.dp).navigationBarsPadding())
                info(Modifier.align(Alignment.BottomEnd).width(side))
            }
            Box(
                Modifier.align(if (side != null) Alignment.BottomEnd else Alignment.BottomCenter)
                    .statusBarsPadding().windowInsetsPadding(sideInsets)
                    .widthIn(max = side ?: MaxTextWidth).fillMaxWidth().fillMaxHeight(if (side != null) 1f else 0.7f),
            ) {
                CompositionLocalProvider(LocalTextLinks provides links) {
                    CommentsPanel(
                        visible = areCommentsOpen,
                        comments = comments,
                        thread = thread,
                        marks = marks,
                        listState = commentsState,
                        handlesBack = true,
                        onReplies = viewModel::openReplies,
                        onLike = viewModel::setLiked,
                        onDismiss = {
                            areCommentsOpen = false
                            viewModel.openReplies(null)
                        },
                    )
                }
            }
            SnackbarHost(
                snackbar,
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 8.dp),
            ) { GlassSnackbar(it) }
        }
        DownloadSheets(viewModel, isDownloadOpen, onDismiss = { isDownloadOpen = false })
    }
}

/**
 * The picture itself. On a phone taller than the video it's at the top, which leaves the room under it to the texts.
 *
 * @param player null unless it's the open one
 * @param isDrawn see [PictureSurface]
 */
@OptIn(UnstableApi::class)
@Composable
private fun ShortPicture(
    short: Video,
    player: Player?,
    state: PlayerUiState?,
    isLoaded: Boolean,
    error: AppError?,
    isLiked: Boolean,
    onLike: () -> Unit,
    fillsWindow: Boolean,
    isDrawn: Boolean,
    onRetry: () -> Unit,
    onBounds: (Rect) -> Unit,
) {
    var likedAt by remember { mutableStateOf<LikeTap?>(null) }
    BoxWithConstraints(
        Modifier.fillMaxSize().then(if (fillsWindow) Modifier else Modifier.statusBarsPadding())
            .playByTouch(player, isPlaying = state?.isPlaying == true) {
                onLike()
                likedAt = LikeTap(it)
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        val height = if (fillsWindow) maxHeight else minOf(maxHeight, maxWidth * 16 / 9)
        Box(
            Modifier.fillMaxWidth().height(height).onGloballyPositioned { onBounds(it.boundsInWindow()) },
            contentAlignment = Alignment.Center,
        ) {
            if (player != null) {
                val presentation = rememberPresentationState(player)
                PictureSurface(player, isDrawn, Modifier.resizeWithContentScale(ContentScale.Fit, presentation.videoSizeDp))
                if (presentation.coverSurface) Cover(short)
            }
            // Until then the player may still have the picture of the one before.
            if (!isLoaded) Cover(short)
            when {
                player == null || state == null -> {}
                error != null -> PlayerError(error, onRetry)
                state.isBuffering || !isLoaded -> PlayerSpinner()
                !state.isPlaying -> Icon(
                    Icons.Default.PlayArrow,
                    contentDescription = null, // the whole picture is the button
                    Modifier.size(72.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape).padding(14.dp),
                    tint = Color.White,
                )
            }
        }
        likedAt?.let { tap ->
            // It isn't liked without an account.
            if (isLiked) key(tap) { LikeBurst(tap.at, Modifier.align(Alignment.TopStart)) }
            LaunchedEffect(tap) {
                delay(LIKE_BURST_MS + 200L)
                likedAt = null
            }
        }
    }
}

/** Not a value: each tap is another one, even at the same place. */
private class LikeTap(val at: Offset)

/** A thumb that pops up under the finger and goes. */
@Composable
private fun LikeBurst(at: Offset, modifier: Modifier) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(LIKE_BURST_MS, easing = LinearEasing)) }
    Box(
        modifier
            .offset { (at - Offset(LikeBurstSize.toPx() / 2, LikeBurstSize.toPx())).round() }
            .size(LikeBurstSize)
            .graphicsLayer {
                val pop = (progress.value / 0.3f).coerceAtMost(1f)
                val size = 0.4f + 0.6f * EaseOutBack.transform(pop)
                scaleX = size
                scaleY = size
                rotationZ = -12f
                alpha = ((1 - progress.value) / 0.35f).coerceAtMost(1f)
            },
        Alignment.Center,
    ) {
        // A dark edge, for bright pictures. The button tells what has happened.
        Icon(Icons.Filled.ThumbUp, contentDescription = null, Modifier.fillMaxSize(), tint = Color.Black.copy(alpha = 0.4f))
        Icon(Icons.Filled.ThumbUp, contentDescription = null, Modifier.fillMaxSize(0.92f), tint = Color.White)
    }
}

private const val LIKE_BURST_MS = 800
private val LikeBurstSize = 96.dp

@Composable
private fun BackButton(onClick: () -> Unit, modifier: Modifier) = RoundButton(stringResource(R.string.back), onClick, modifier) {
    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
}

/** Only looks like glass: real glass, always over the picture, would have the app draw every frame of it. */
@Composable
private fun RoundButton(
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Color.Black.copy(alpha = 0.4f),
    touch: Touch = Touch.Press,
    icon: @Composable () -> Unit,
) = Box(
    modifier.size(48.dp).background(color, CircleShape).border(1.dp, ButtonRim, CircleShape).clip(CircleShape)
        .clickable(role = Role.Button, onClick = onClick.felt(touch))
        .semantics { contentDescription = description },
    Alignment.Center,
) {
    CompositionLocalProvider(LocalContentColor provides Color.White, content = icon)
}

/** What can be done about it, one under another at the right, where the thumb is. */
@Composable
private fun ShortButtons(
    video: Video,
    details: VideoDetails?,
    marks: Map<Mark, Boolean>,
    download: VideoDownload?,
    hasComments: Boolean,
    onLike: (Boolean) -> Unit,
    onComments: () -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier,
) = Column(
    modifier.widthIn(min = 64.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    val context = LocalContext.current
    val isLiked = marks[Mark.VideoLike(video.id)] ?: (details?.isLiked == true)
    Labelled(countWithMark(details?.likes, wasMarked = details?.isLiked == true, isMarked = isLiked)) {
        val colors = MaterialTheme.colorScheme
        RoundButton(
            stringResource(R.string.like),
            // Until it's known whether it's liked there's nothing to change.
            onClick = { if (details != null) onLike(!isLiked) },
            Modifier.semantics { toggleableState = ToggleableState(isLiked) },
            color = if (isLiked) colors.primaryContainer else Color.Black.copy(alpha = 0.4f),
            touch = if (isLiked) Touch.Off else Touch.Done,
        ) { LikeIcon(isLiked, 24.dp, if (isLiked) colors.onPrimaryContainer else Color.White) }
    }
    if (details == null || hasComments) RoundButton(stringResource(R.string.comments), { if (hasComments) onComments() }) {
        Icon(ImageVector.vectorResource(R.drawable.ic_comment), contentDescription = null, Modifier.size(22.dp))
    }
    val state = download?.state
    Labelled(downloadText(state).takeIf { state is DownloadState.Running }) {
        RoundButton(downloadText(state), onDownload) { DownloadIcon(state, 22.dp) }
    }
    RoundButton(stringResource(R.string.share), { context.share(video) }) {
        Icon(Icons.Default.Share, contentDescription = null, Modifier.size(22.dp))
    }
}

@Composable
private fun Labelled(label: String?, button: @Composable () -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        button()
        if (label != null) Text(label, style = MaterialTheme.typography.labelMedium.merge(OverPicture), maxLines = 1, softWrap = false)
    }

private val ButtonRim = Brush.verticalGradient(listOf(Color(0x59FFFFFF), Color(0x1FFFFFFF), Color(0x40FFFFFF)))

@Composable
private fun Cover(short: Video) = AsyncImage(
    model = short.thumbnailUrl,
    contentDescription = null,
    modifier = Modifier.fillMaxSize().glassContent().background(Color.Black),
    contentScale = ContentScale.Fit,
)

/** How wide it is if the texts fit there, as on a tablet or a phone held sideways. */
@Composable
private fun roomBesidePicture(): Dp? {
    val window = LocalWindowInfo.current.containerSize
    val beside = with(LocalDensity.current) { ((window.width - window.height * 9f / 16) / 2).toDp() }
    return beside.takeIf { it >= 260.dp }
}

/** A tap pauses and plays, two like it, a long press makes it twice as fast until the finger is lifted. */
@Composable
private fun Modifier.playByTouch(player: Player?, isPlaying: Boolean, onDoubleTap: (Offset) -> Unit): Modifier {
    if (player == null) return this
    val description = stringResource(if (isPlaying) R.string.pause else R.string.play)
    val haptic = LocalHapticFeedback.current
    val currentOnDoubleTap by rememberUpdatedState(onDoubleTap)
    fun toggle() = if (player.playWhenReady) player.pause() else player.play()
    return semantics {
        // Without a name a screen reader passes it by.
        contentDescription = description
        role = Role.Button
        onClick {
            toggle()
            true
        }
    }.pointerInput(player) {
        var speed: Float? = null
        detectTapGestures(
            onPress = {
                tryAwaitRelease()
                speed?.let(player::setPlaybackSpeed)
                speed = null
            },
            onLongPress = {
                if (player.isPlaying) {
                    speed = player.playbackParameters.speed
                    player.setPlaybackSpeed(2f)
                    haptic.play(Touch.Hold)
                }
            },
            onDoubleTap = {
                haptic.play(Touch.Done)
                currentOnDoubleTap(it)
            },
            onTap = {
                haptic.play(Touch.Key)
                toggle()
            },
        )
    }
}

/** Keeps the texts readable where they are over the picture. */
private val Shade = Brush.verticalGradient(0f to Color.Transparent, 0.3f to Color.Black.copy(alpha = 0.55f), 1f to Color.Black.copy(alpha = 0.8f))

/** What it's called and whose it is. */
@Composable
private fun ShortInfo(
    video: Video,
    player: Player?,
    segments: List<SkipSegment>,
    details: VideoDetails?,
    marks: Map<Mark, Boolean>,
    onChannelClick: (Channel) -> Unit,
    onSubscribe: (Boolean) -> Unit,
    modifier: Modifier,
) {
    Box(
        modifier.fillMaxWidth(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier.navigationBarsPadding().windowInsetsPadding(sideInsets).widthIn(max = MaxTextWidth).fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 16.dp, bottom = 8.dp),
        ) {
            Box(Modifier.fillMaxWidth().height(28.dp)) { if (player != null) Progress(player, segments) }
            Text(
                video.title,
                Modifier.padding(vertical = 4.dp),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val channel = details?.channel
            if (channel != null) {
                ChannelRow(channel, marks[Mark.Subscription(channel.id)] ?: channel.isSubscribed, { onChannelClick(channel) }, onSubscribe)
            } else {
                // Its place is kept until it's loaded.
                Spacer(Modifier.height(ChannelRowHeight))
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun Progress(player: Player, segments: List<SkipSegment>) {
    val progress = rememberProgressStateWithTickInterval(player, tickIntervalMs = 200)
    val duration = progress.durationMs.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
    val seeking = remember(player) { Seeking(player) }
    SeekBar(
        positionMs = if (seeking.isActive) seeking.positionMs else progress.currentPositionMs,
        bufferedMs = progress.bufferedPositionMs,
        durationMs = duration,
        isPlaying = player.isPlaying,
        segments = segments,
        chapters = emptyList(),
        frameRowMsPerPx = null,
        onSeeking = { to, isPrecise -> seeking.onBar(to, isPrecise, hasFrames = false) },
        onSeek = seeking::onBarEnd,
        modifier = Modifier.fillMaxSize(),
    )
}

/** The clock and the rest stay readable over black, whatever the system's theme is. */
@Composable
private fun LightBarIcons() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        val status = bars.isAppearanceLightStatusBars
        val navigation = bars.isAppearanceLightNavigationBars
        bars.isAppearanceLightStatusBars = false
        bars.isAppearanceLightNavigationBars = false
        onDispose {
            bars.isAppearanceLightStatusBars = status
            bars.isAppearanceLightNavigationBars = navigation
        }
    }
}
