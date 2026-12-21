package io.github.smarttubemobile.ui.shorts

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import androidx.media3.ui.compose.state.rememberProgressStateWithTickInterval
import coil3.compose.AsyncImage
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.AppError
import io.github.smarttubemobile.data.Channel
import io.github.smarttubemobile.data.Mark
import io.github.smarttubemobile.data.SkipSegment
import io.github.smarttubemobile.data.Video
import io.github.smarttubemobile.data.VideoDetails
import io.github.smarttubemobile.downloads.VideoDownload
import io.github.smarttubemobile.ui.common.FilledRows
import io.github.smarttubemobile.ui.common.MarkMessages
import io.github.smarttubemobile.ui.common.MaxTextWidth
import io.github.smarttubemobile.ui.glass.GlassIconButton
import io.github.smarttubemobile.ui.glass.GlassPill
import io.github.smarttubemobile.ui.glass.GlassScreen
import io.github.smarttubemobile.ui.glass.GlassSnackbar
import io.github.smarttubemobile.ui.glass.GlassStyles
import io.github.smarttubemobile.ui.glass.glassContent
import io.github.smarttubemobile.ui.glass.sideInsets
import io.github.smarttubemobile.ui.theme.DarkTheme
import io.github.smarttubemobile.ui.touch.Touch
import io.github.smarttubemobile.ui.touch.play
import io.github.smarttubemobile.ui.video.ActionPadding
import io.github.smarttubemobile.ui.video.AskForNotifications
import io.github.smarttubemobile.ui.video.AutoPictureInPicture
import io.github.smarttubemobile.ui.video.ChannelRow
import io.github.smarttubemobile.ui.video.ChannelRowHeight
import io.github.smarttubemobile.ui.video.CommentsPanel
import io.github.smarttubemobile.ui.video.DownloadButton
import io.github.smarttubemobile.ui.video.DownloadSheets
import io.github.smarttubemobile.ui.video.HideVideoWhenUnseen
import io.github.smarttubemobile.ui.video.LikeButton
import io.github.smarttubemobile.ui.video.PlayerError
import io.github.smarttubemobile.ui.video.PlayerSpinner
import io.github.smarttubemobile.ui.video.PlayerUiState
import io.github.smarttubemobile.ui.video.SeekBar
import io.github.smarttubemobile.ui.video.Seeking
import io.github.smarttubemobile.ui.video.SkipMessages
import io.github.smarttubemobile.ui.video.SleepMessages
import io.github.smarttubemobile.ui.video.VideoViewModel
import io.github.smarttubemobile.ui.video.rememberIsInPictureInPicture
import io.github.smarttubemobile.ui.video.rememberPlayerUiState
import io.github.smarttubemobile.ui.video.share
import kotlin.math.abs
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
    BackHandler(enabled = !isDownloadOpen && !areCommentsOpen, onBack = viewModel::close)

    val isActive = playerState != null && (playerState.isPlaying || playerState.isBuffering) && status.error == null
    GlassScreen(
        modifier = if (isActive) Modifier.keepScreenOn() else Modifier,
        background = { Box(Modifier.fillMaxSize().background(Color.Black)) },
    ) {
        VerticalPager(
            state = pager,
            modifier = Modifier.fillMaxSize().glassContent(),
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
                fillsWindow = isInPictureInPicture,
                onRetry = viewModel::retry,
                onBounds = { if (isOpen) pictureBounds = it },
            )
        }

        if (!isInPictureInPicture) {
            GlassIconButton(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.back),
                onClick = viewModel::close,
                modifier = Modifier.statusBarsPadding().windowInsetsPadding(sideInsets).padding(horizontal = 12.dp, vertical = 8.dp),
                style = GlassStyles.Clear,
                tint = Color.White,
            )
            val side = roomBesidePicture()
            // It belongs to the screen rather than to the page, which is what the glass shows, and goes while another one comes.
            val shown = shorts.getOrNull(pager.currentPage) ?: video
            val isShownOpen = shown.id == video.id
            ShortInfo(
                video = shown,
                player = player.takeIf { isShownOpen },
                segments = status.segments,
                details = details.takeIf { isShownOpen },
                marks = marks,
                download = download.takeIf { isShownOpen },
                hasComments = isShownOpen && comments != null,
                onChannelClick = { onChannelClick(it, shown.id) },
                onSubscribe = viewModel::setSubscribed,
                onLike = viewModel::setLiked,
                onComments = { areCommentsOpen = true },
                onDownload = {
                    if (isShownOpen) {
                        if (download == null) viewModel.loadDownloadOptions()
                        isDownloadOpen = true
                    }
                },
                modifier = Modifier
                    .then(if (side != null) Modifier.align(Alignment.BottomEnd).width(side) else Modifier.align(Alignment.BottomCenter).background(Shade))
                    .graphicsLayer { alpha = (1 - abs(pager.currentPageOffsetFraction) * 3).coerceIn(0f, 1f) }
                    // A swipe that begins on a button goes on to the next one as well.
                    .scrollable(pager, Orientation.Vertical, reverseDirection = true, flingBehavior = PagerDefaults.flingBehavior(pager)),
            )
            Box(
                Modifier.align(if (side != null) Alignment.BottomEnd else Alignment.BottomCenter)
                    .statusBarsPadding().windowInsetsPadding(sideInsets)
                    .widthIn(max = side ?: MaxTextWidth).fillMaxWidth().fillMaxHeight(if (side != null) 1f else 0.7f),
            ) {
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
 */
@OptIn(UnstableApi::class)
@Composable
private fun ShortPicture(
    short: Video,
    player: Player?,
    state: PlayerUiState?,
    isLoaded: Boolean,
    error: AppError?,
    fillsWindow: Boolean,
    onRetry: () -> Unit,
    onBounds: (Rect) -> Unit,
) {
    BoxWithConstraints(
        Modifier.fillMaxSize().then(if (fillsWindow) Modifier else Modifier.statusBarsPadding()).playByTouch(player),
        contentAlignment = Alignment.TopCenter,
    ) {
        val height = if (fillsWindow) maxHeight else minOf(maxHeight, maxWidth * 16 / 9)
        Box(
            Modifier.fillMaxWidth().height(height).onGloballyPositioned { onBounds(it.boundsInWindow()) },
            contentAlignment = Alignment.Center,
        ) {
            if (player != null) ContentFrame(player, surfaceType = SURFACE_TYPE_TEXTURE_VIEW, shutter = { Cover(short) })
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
    }
}

@Composable
private fun Cover(short: Video) = AsyncImage(
    model = short.thumbnailUrl,
    contentDescription = null,
    modifier = Modifier.fillMaxSize().background(Color.Black),
    contentScale = ContentScale.Fit,
)

/** How wide it is if the texts fit there, as on a tablet or a phone held sideways. */
@Composable
private fun roomBesidePicture(): Dp? {
    val window = LocalWindowInfo.current.containerSize
    val beside = with(LocalDensity.current) { ((window.width - window.height * 9f / 16) / 2).toDp() }
    return beside.takeIf { it >= 260.dp }
}

/** A tap pauses and plays, a long press makes it twice as fast until the finger is lifted. */
@Composable
private fun Modifier.playByTouch(player: Player?): Modifier {
    if (player == null) return this
    val label = stringResource(R.string.play_or_pause)
    val haptic = LocalHapticFeedback.current
    fun toggle() = if (player.playWhenReady) player.pause() else player.play()
    return semantics {
        onClick(label) {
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
            onTap = {
                haptic.play(Touch.Key)
                toggle()
            },
        )
    }
}

/** Keeps the texts readable where they are over the picture. */
private val Shade = Brush.verticalGradient(0f to Color.Transparent, 0.3f to Color.Black.copy(alpha = 0.55f), 1f to Color.Black.copy(alpha = 0.8f))

/** What it's called, whose it is, and what can be done about it. */
@Composable
private fun ShortInfo(
    video: Video,
    player: Player?,
    segments: List<SkipSegment>,
    details: VideoDetails?,
    marks: Map<Mark, Boolean>,
    download: VideoDownload?,
    hasComments: Boolean,
    onChannelClick: (Channel) -> Unit,
    onSubscribe: (Boolean) -> Unit,
    onLike: (Boolean) -> Unit,
    onComments: () -> Unit,
    onDownload: () -> Unit,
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
            val context = LocalContext.current
            FilledRows(
                gap = 8.dp,
                Modifier.padding(top = 4.dp),
                short = {
                    GlassPill({ context.share(video) }, sidePadding = ActionPadding) {
                        Icon(Icons.Default.Share, stringResource(R.string.share), Modifier.size(18.dp))
                    }
                },
            ) {
                LikeButton(details, marks[Mark.VideoLike(video.id)] ?: (details?.isLiked == true), onLike)
                if (details == null || hasComments) GlassPill({ if (hasComments) onComments() }, sidePadding = ActionPadding) {
                    Icon(ImageVector.vectorResource(R.drawable.ic_comment), stringResource(R.string.comments), Modifier.size(18.dp))
                }
                DownloadButton(download, onDownload)
                GlassPill({ context.share(video) }, sidePadding = ActionPadding) {
                    Icon(Icons.Default.Share, contentDescription = null, Modifier.size(18.dp))
                    Text(stringResource(R.string.share), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun Progress(player: Player, segments: List<SkipSegment>) {
    val progress = rememberProgressStateWithTickInterval(player, tickIntervalMs = 100)
    val duration = progress.durationMs.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
    val seeking = remember(player) { Seeking(player) }
    SeekBar(
        positionMs = if (seeking.isActive) seeking.positionMs else progress.currentPositionMs,
        bufferedMs = progress.bufferedPositionMs,
        durationMs = duration,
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
