package io.github.youtopia.ui.shorts

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.C
import androidx.media3.common.Player
import io.github.youtopia.R
import io.github.youtopia.data.Channel
import io.github.youtopia.data.Video
import io.github.youtopia.data.YouTubeLink
import io.github.youtopia.ui.common.MarkMessages
import io.github.youtopia.ui.common.MaxTextWidth
import io.github.youtopia.ui.common.SwitchRow
import io.github.youtopia.ui.glass.GlassCover
import io.github.youtopia.ui.glass.GlassGroup
import io.github.youtopia.ui.glass.GlassScreen
import io.github.youtopia.ui.glass.GlassSnackbar
import io.github.youtopia.ui.glass.sideInsets
import io.github.youtopia.ui.playlists.ActionRow
import io.github.youtopia.ui.playlists.VideoMenuState
import io.github.youtopia.ui.playlists.VideoMenus
import io.github.youtopia.ui.theme.DarkTheme
import io.github.youtopia.ui.touch.felt
import io.github.youtopia.ui.touch.play
import io.github.youtopia.ui.video.AskForNotifications
import io.github.youtopia.ui.video.AutoPictureInPicture
import io.github.youtopia.ui.video.Choice
import io.github.youtopia.ui.video.CommentSheets
import io.github.youtopia.ui.video.CommentSheetsState
import io.github.youtopia.ui.video.CommentsPanel
import io.github.youtopia.ui.video.DownloadSheets
import io.github.youtopia.ui.video.HideVideoWhenUnseen
import io.github.youtopia.ui.video.KeepUpright
import io.github.youtopia.ui.video.LocalTextLinks
import io.github.youtopia.ui.video.QrSheet
import io.github.youtopia.ui.video.SkipMessages
import io.github.youtopia.ui.video.SleepMessages
import io.github.youtopia.ui.video.StillPicture
import io.github.youtopia.ui.video.VideoViewModel
import io.github.youtopia.ui.video.WriteCommentSheet
import io.github.youtopia.ui.video.Writing
import io.github.youtopia.ui.video.rememberIsInPictureInPicture
import io.github.youtopia.ui.video.rememberPlayerUiState
import io.github.youtopia.ui.video.rememberQrCodes
import io.github.youtopia.ui.video.rememberTextLinks
import io.github.youtopia.ui.video.share
import io.github.youtopia.ui.video.speedText
import io.github.youtopia.ui.video.tellTouches
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Videos as tall as the screen, with the next and the previous one a swipe away. Each goes round until it's left, or gives
 * way to the next one if the user likes it so. There's no small window for them: going back stops them.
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
    val signInOffer by viewModel.signInOffer.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val loadedId by viewModel.loaded.collectAsStateWithLifecycle()
    val openDetails by viewModel.details.collectAsStateWithLifecycle()
    val knownDetails by viewModel.shortDetails.collectAsStateWithLifecycle()
    val comments by viewModel.comments.collectAsStateWithLifecycle()
    val marks by viewModel.marks.collectAsStateWithLifecycle()
    val account by viewModel.account.collectAsStateWithLifecycle()
    val thread by viewModel.thread.collectAsStateWithLifecycle()
    val copies by viewModel.copies.collectAsStateWithLifecycle()
    val playerState = player?.let { rememberPlayerUiState(it) }
    val isInPictureInPicture = rememberIsInPictureInPicture()
    val menu = remember { VideoMenuState() }
    var areCommentsOpen by rememberSaveable(video.id) { mutableStateOf(false) }
    var isWriting by rememberSaveable(video.id) { mutableStateOf(false) }
    val commentSheets = remember(video.id) { CommentSheetsState() }
    var isDownloadOpen by remember(video.id) { mutableStateOf(false) }
    var areCodesOpen by remember(video.id) { mutableStateOf(false) }
    val still = remember { StillPicture() }
    val codes = rememberQrCodes(player, playerState, still, isEnabled = !isInPictureInPicture && loadedId == video.id)
    var isClear by rememberSaveable { mutableStateOf(false) }
    var isSeeking by remember { mutableStateOf(false) }
    val commentsState = key(video.id) { rememberLazyListState() }
    val snackbar = remember { SnackbarHostState() }
    var pictureBounds by remember { mutableStateOf(Rect.Zero) }

    val pager = rememberPagerState(shorts.indexOfFirst { it.id == video.id }.coerceAtLeast(0)) { shorts.size }
    val openId = openByPager(pager, video, shorts, viewModel::showShort)

    val currentOnCovering by rememberUpdatedState(onCovering)
    DisposableEffect(Unit) {
        currentOnCovering(true)
        onDispose { currentOnCovering(false) }
    }
    LightBarIcons()
    KeepUpright()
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
    LaunchedEffect(isInPictureInPicture) {
        if (isInPictureInPicture) {
            isDownloadOpen = false
            isWriting = false
            commentSheets.close()
            areCodesOpen = false
            menu.close()
        }
    }
    val links = rememberTextLinks(playerState?.durationMs, viewModel::reopen, onLink)
    BackHandler(enabled = !isDownloadOpen && !areCodesOpen && !areCommentsOpen && !menu.isOpen, onBack = viewModel::close)

    // What's being looked at isn't taken away.
    val isBusy = areCommentsOpen || menu.isOpen || isDownloadOpen || areCodesOpen || isWriting || commentSheets.isOpen || isSeeking
    LaunchedEffect(isBusy) { viewModel.setShortHeld(isBusy) }
    if (settings.shortsGoOn && !isBusy && playerState?.isPlaying == true) player?.let { GoOn(it, pager, video.id) }

    val side = roomBesidePicture()
    val commentsShare by animateFloatAsState(if (areCommentsOpen && side == null && !isInPictureInPicture) 1f else 0f)
    val isActive = playerState != null && (playerState.isPlaying || playerState.isBuffering) && status.error == null
    val cover = remember { GlassCover() }
    GlassScreen(
        modifier = Modifier.tellTouches(cover).then(if (isActive) Modifier.keepScreenOn() else Modifier),
        cover = cover,
        background = { Box(Modifier.fillMaxSize().background(Color.Black)) },
    ) {
        VideoMenus(
            onSignIn,
            menu,
            snackbar = snackbar,
            onDismissed = { viewModel.showNextAfter(it) },
            extras = {
                GlassGroup {
                    Choice(
                        stringResource(R.string.speed),
                        ShortSpeeds,
                        playerState?.speed ?: 1f,
                        label = { speedText(it) },
                        onSelect = {
                            player?.setPlaybackSpeed(it)
                            menu.close()
                        },
                    )
                }
                GlassGroup {
                    SwitchRow(
                        stringResource(R.string.shorts_go_on), stringResource(R.string.shorts_go_on_hint),
                        settings.shortsGoOn, viewModel::setShortsGoOn,
                    )
                    ActionRow(ImageVector.vectorResource(R.drawable.ic_visibility), stringResource(R.string.clear_picture)) {
                        isClear = true
                        menu.close()
                    }
                }
            },
        ) {
            VerticalPager(
                state = pager,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = 1,
                // A short flick is enough.
                flingBehavior = PagerDefaults.flingBehavior(pager, snapPositionalThreshold = 0.2f),
                key = { shorts[it].id },
                userScrollEnabled = !isInPictureInPicture && !areCommentsOpen,
            ) { page ->
                val short = shorts[page]
                val isOpen = short.id == openId.value
                val details = knownDetails[short.id] ?: openDetails.takeIf { short.id == video.id }
                val context = LocalContext.current
                ShortPage(
                    short = short,
                    isOpen = isOpen,
                    isLoaded = isOpen && loadedId == short.id,
                    player = player,
                    state = playerState,
                    error = status.error.takeIf { short.id == video.id },
                    report = status.report,
                    segments = status.segments,
                    details = details,
                    marks = marks,
                    download = copies.shown,
                    look = ShortLook(
                        isAlone = isInPictureInPicture,
                        isClear = isClear,
                        // The glass sees the picture only if it's drawn, and a surface of its own may lag behind a move.
                        isDrawn = cover.isCovered || cover.isTouched || pager.isScrollInProgress || commentsShare > 0f && commentsShare < 1f,
                        commentsShare = commentsShare,
                    ),
                    actions = ShortActions(
                        like = { if (isOpen) viewModel.setLiked(it) },
                        subscribe = { if (isOpen) viewModel.setSubscribed(it) },
                        openChannel = { details?.channel?.let { onChannelClick(it, short.id) } },
                        openComments = { if (isOpen && comments != null) areCommentsOpen = true },
                        save = { if (isOpen && viewModel.checkAccount()) menu.open(short, VideoMenuState.Sheet.Playlists) },
                        download = {
                            if (isOpen) {
                                if (!copies.areAll) viewModel.loadDownloadOptions()
                                isDownloadOpen = true
                            }
                        },
                        share = { context.share(short) },
                        openMenu = { menu.open(short) },
                    ),
                    links = links,
                    still = still,
                    codes = codes,
                    onCodes = { areCodesOpen = true },
                    onShowAll = { isClear = false },
                    onSeeking = { isSeeking = it },
                    onRetry = viewModel::retry,
                    onSignIn = signInOffer?.let { hasAccounts -> { onSignIn(hasAccounts) } },
                    onAttached = { openId.attached(short.id) },
                    onBounds = {
                        pictureBounds = it
                        cover.placePicture(it)
                    },
                )
            }

            if (!isInPictureInPicture) {
                if (!isClear) RoundButton(
                    stringResource(R.string.back),
                    viewModel::close,
                    Modifier.statusBarsPadding().windowInsetsPadding(sideInsets).padding(horizontal = 4.dp),
                ) { ShadedIcon(Icons.AutoMirrored.Filled.ArrowBack, size = 26.dp) }
                Box(
                    Modifier.align(if (side != null) Alignment.BottomEnd else Alignment.BottomCenter)
                        .statusBarsPadding().windowInsetsPadding(sideInsets)
                        .widthIn(max = side ?: MaxTextWidth).fillMaxWidth().fillMaxHeight(if (side != null) 1f else 0.7f),
                ) {
                    CompositionLocalProvider(LocalTextLinks provides links) {
                        CommentsPanel(
                            visible = areCommentsOpen,
                            comments = comments,
                            count = openDetails?.comments,
                            thread = thread,
                            marks = marks,
                            listState = commentsState,
                            handlesBack = true,
                            account = account,
                            onWrite = { if (viewModel.checkAccount()) isWriting = true },
                            onReply = { if (viewModel.checkAccount()) commentSheets.open(it) },
                            onOwn = { commentSheets.open(it) },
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
                    Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 32.dp),
                ) { GlassSnackbar(it) }
            }
        }
        WriteCommentSheet(
            visible = isWriting && !isInPictureInPicture,
            videoId = video.id,
            viewModel = viewModel,
            writing = Writing.New,
            onOpen = { isWriting = true },
            onSent = { commentsState.requestScrollToItem(0) },
            onDismiss = { isWriting = false },
        )
        CommentSheets(commentSheets, video.id, viewModel)
        DownloadSheets(viewModel, isDownloadOpen, onDismiss = { isDownloadOpen = false })
        QrSheet(areCodesOpen, codes, links.open, onDismiss = { areCodesOpen = false })
    }
}

/** The Short that's the player's, or is about to be. */
@Stable
private class OpenShort(videoId: String) {
    var value by mutableStateOf(videoId)
    private val attached = MutableStateFlow<String?>(null)

    fun attached(videoId: String) {
        attached.value = videoId
    }

    suspend fun awaitAttached(videoId: String) {
        attached.first { it == videoId }
    }
}

/**
 * Opens the page that's being swiped to as soon as the finger is lifted, for it to play by the time it has come. The
 * picture moves there first, or else the next video would begin in place of the one that's leaving.
 */
@Composable
private fun openByPager(pager: PagerState, video: Video, shorts: List<Video>, onOpen: (Video) -> Unit): OpenShort {
    val open = remember { OpenShort(video.id) }
    val isDragged by pager.interactionSource.collectIsDraggedAsState()
    val currentShorts by rememberUpdatedState(shorts)
    val currentOnOpen by rememberUpdatedState(onOpen)
    LaunchedEffect(pager) {
        snapshotFlow { if (isDragged) null else pager.targetPage }.filterNotNull().distinctUntilChanged().collectLatest { page ->
            val short = currentShorts.getOrNull(page) ?: return@collectLatest
            if (short.id != open.value) {
                open.value = short.id
                withTimeoutOrNull(ATTACH_MS) { open.awaitAttached(short.id) }
            }
            currentOnOpen(short)
        }
    }
    // The next one may be asked for with headphones as well.
    LaunchedEffect(video.id) {
        if (pager.isScrollInProgress) return@LaunchedEffect
        val page = shorts.indexOfFirst { it.id == video.id }
        open.value = video.id
        if (page >= 0 && page != pager.currentPage) pager.scrollToPage(page)
    }
    return open
}

/** Goes on to the next one just before the end, or this one would begin again. */
@Composable
private fun GoOn(player: Player, pager: PagerState, videoId: String) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(player, pager, videoId) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val leftMs = player.duration.takeIf { it != C.TIME_UNSET && player.currentMediaItem?.mediaId == videoId }?.minus(player.currentPosition)
                if (leftMs != null && leftMs < BEFORE_END_MS) {
                    if (!pager.isScrollInProgress && pager.currentPage + 1 < pager.pageCount) pager.animateScrollToPage(pager.currentPage + 1)
                    delay(1_000)
                } else delay(((leftMs ?: 1_000) - BEFORE_END_MS / 2).coerceIn(50, 1_000))
            }
        }
    }
}

/** As light as can be: it's always over the picture, and real glass there would have the app draw every frame of it. */
@Composable
internal fun RoundButton(description: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: @Composable () -> Unit) = Box(
    modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick.felt()).semantics { contentDescription = description },
    Alignment.Center,
) { icon() }

private val ShortSpeeds = listOf(0.5f, 1f, 1.5f, 2f)
private const val ATTACH_MS = 150L
private const val BEFORE_END_MS = 250L

/** How wide it is if the texts fit there, as on a tablet or a phone held sideways. */
@Composable
private fun roomBesidePicture(): Dp? {
    val window = LocalWindowInfo.current.containerSize
    val beside = with(LocalDensity.current) { ((window.width - window.height * 9f / 16) / 2).toDp() }
    return beside.takeIf { it >= 260.dp }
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
