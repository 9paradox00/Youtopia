package io.github.youtopia.ui.video

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.unit.toSize
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Precision
import io.github.youtopia.R
import io.github.youtopia.data.AppError
import io.github.youtopia.data.Channel
import io.github.youtopia.data.Mark
import io.github.youtopia.data.SkipSegment
import io.github.youtopia.data.Video
import io.github.youtopia.data.YouTubeLink
import io.github.youtopia.playback.closestTo
import io.github.youtopia.playback.isScreenOffOrLocked
import io.github.youtopia.playback.setVideoHidden
import io.github.youtopia.appContainer
import io.github.youtopia.tv.KnownTv
import io.github.youtopia.ui.common.LeftToRight
import io.github.youtopia.ui.common.MarkMessages
import io.github.youtopia.ui.common.RetryButton
import io.github.youtopia.ui.common.UnsubscribeQuestion
import io.github.youtopia.ui.common.message
import io.github.youtopia.ui.common.rememberIsTouchExplored
import io.github.youtopia.ui.common.windowRoom
import io.github.youtopia.ui.downloads.DownloadSheets
import io.github.youtopia.ui.glass.GlassCover
import io.github.youtopia.ui.glass.GlassScreen
import io.github.youtopia.ui.glass.GlassSnackbar
import io.github.youtopia.ui.glass.TakenBottom
import io.github.youtopia.ui.glass.backdropColor
import io.github.youtopia.ui.glass.drawnOnce
import io.github.youtopia.ui.glass.isDark
import io.github.youtopia.ui.glass.sideInsets
import io.github.youtopia.ui.glass.panelShape
import io.github.youtopia.ui.navigation.close
import io.github.youtopia.ui.navigation.open
import io.github.youtopia.ui.playlists.VideoMenuState
import io.github.youtopia.ui.playlists.VideoMenus
import io.github.youtopia.ui.touch.felt
import io.github.youtopia.ui.tv.TvSheet
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.Flow

/**
 * The open video: on a screen of its own over the others, or minimized to a small window that floats over them. The
 * same picture goes from one to the other.
 *
 * @param takenBottom what the small window makes way for
 * @param onCovering whether nothing can be seen of the screens under it
 */
@Composable
fun VideoScreen(
    video: Video,
    viewModel: VideoViewModel,
    takenBottom: TakenBottom,
    onVideoClick: (Video) -> Unit,
    onChannelClick: (channel: Channel, videoId: String) -> Unit,
    onLink: (YouTubeLink) -> Unit,
    onSignIn: (hasAccounts: Boolean) -> Unit,
    onSendToTv: (KnownTv, Video, positionMs: Long) -> Unit,
    onCovering: (Boolean) -> Unit,
) {
    val player by viewModel.player.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val signInOffer by viewModel.signInOffer.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val details by viewModel.details.collectAsStateWithLifecycle()
    val related by viewModel.related.collectAsStateWithLifecycle()
    val isHeardAlong by viewModel.isHeardAlong.collectAsStateWithLifecycle()
    val storyboard by viewModel.storyboard.collectAsStateWithLifecycle()
    val isMinimized by viewModel.isMinimized.collectAsStateWithLifecycle()
    val playerState = player?.let { rememberPlayerUiState(it) }
    val fullscreen = rememberFullscreen(isPortraitVideo = playerState?.isPortrait == true, isMinimized)
    val isInPictureInPicture = rememberIsInPictureInPicture()
    val fillsWindow = fullscreen.isFullscreen || isInPictureInPicture
    val place = rememberVideoPlace(isMinimized)
    val zoom = remember { PictureZoom() }
    val still = remember { StillPicture() }
    var areSettingsOpen by rememberSaveable { mutableStateOf(false) }
    var areVoicesOpen by rememberSaveable { mutableStateOf(false) }
    var isSleepOpen by rememberSaveable { mutableStateOf(false) }
    var isSkipOpen by rememberSaveable { mutableStateOf(false) }
    var isTvOpen by rememberSaveable { mutableStateOf(false) }
    var areSubtitlesOpen by rememberSaveable { mutableStateOf(false) }
    val isSoundOnly = settings.soundOnly || video.isSoundOnly
    var isDownloadOpen by remember(video.id) { mutableStateOf(false) }
    var areCodesOpen by remember(video.id) { mutableStateOf(false) }
    var isUnsubscribing by rememberSaveable(video.id) { mutableStateOf(false) }
    val copies by viewModel.copies.collectAsStateWithLifecycle()
    var areRelatedOpen by rememberSaveable { mutableStateOf(false) }
    // Of this video only.
    var areCommentsOpen by rememberSaveable(video.id) { mutableStateOf(false) }
    var isWriting by rememberSaveable(video.id) { mutableStateOf(false) }
    val commentSheets = remember(video.id) { CommentSheetsState() }
    var isDescriptionOpen by rememberSaveable(video.id) { mutableStateOf(false) }
    val isDescriptionShown = isDescriptionOpen && details != null
    val comments by viewModel.comments.collectAsStateWithLifecycle()
    val areCommentsShown = areCommentsOpen && comments != null
    var isChatOpen by rememberSaveable(video.id) { mutableStateOf(false) }
    val chat by viewModel.chat.collectAsStateWithLifecycle()
    val isChatShown = isChatOpen && chat != null
    // Held upright, a window has no room beside the picture.
    val canChatBeside = fullscreen.isFullscreen && !isInPictureInPicture && windowRoom().run { width > height * 1.2f }
    val playlist by viewModel.playlist.collectAsStateWithLifecycle()
    var isPlaylistOpen by rememberSaveable(playlist?.playlist?.id) { mutableStateOf(false) }
    val isPlaylistShown = isPlaylistOpen && playlist != null
    var isQueueOpen by rememberSaveable { mutableStateOf(false) }
    val isQueueShown = isQueueOpen && status.queued.isNotEmpty()
    // Not to come up by itself with the next one queued.
    LaunchedEffect(status.queued.isEmpty()) { if (status.queued.isEmpty()) isQueueOpen = false }
    val homeNetwork by LocalContext.current.appContainer.homeNetwork.network.collectAsStateWithLifecycle()
    val canSendToTv = homeNetwork != null && !video.isSoundOnly
    val menus = remember { VideoMenuState() }
    val marks by viewModel.marks.collectAsStateWithLifecycle()
    val account by viewModel.account.collectAsStateWithLifecycle()
    val thread by viewModel.thread.collectAsStateWithLifecycle()
    val infoState = key(video.id) { rememberLazyGridState() }
    val commentsState = key(video.id) { rememberLazyListState() }
    var areControlsVisible by remember { mutableStateOf(true) }
    // They'd go from under the finger, with nothing left to tell how to have them back.
    val areControlsKept = rememberIsTouchExplored()
    val snackbar = remember { SnackbarHostState() }

    SideEffect { place.fillsWindow = fillsWindow }
    FitMiniWindow(place.mini, takenBottom)
    LaunchedEffect(isMinimized) {
        place.settle(isMinimized)
        if (!isMinimized) areControlsVisible = true
    }
    LaunchedEffect(video.id, fullscreen.isFullscreen) {
        zoom.reset()
        if (!fullscreen.isFullscreen) areRelatedOpen = false
    }
    val isCovering by remember(isMinimized, isInPictureInPicture) {
        derivedStateOf { isInPictureInPicture || !isMinimized && place.minimized == 0f }
    }
    LaunchedEffect(isCovering) { onCovering(isCovering) }
    DisposableEffect(Unit) { onDispose { onCovering(false) } }

    HideVideoWhenUnseen(player, settings.soundOnly)
    player?.let {
        if (playerState == null) return@let
        AutoPictureInPicture(
            player = it,
            isEnabled = settings.pictureInPicture && !isSoundOnly && playerState.isPlaying && status.error == null,
            isPlaying = playerState.isPlaying,
            videoWidth = playerState.videoWidth,
            videoHeight = playerState.videoHeight,
            bounds = {
                val isAtRest = !place.mini.isMoving && place.pull == 0f && (place.minimized == 0f || place.minimized == 1f)
                place.rect.takeIf { isAtRest && !it.isEmpty }
            },
        )
    }
    // The small window only has room for the picture.
    LaunchedEffect(isInPictureInPicture) {
        if (isInPictureInPicture) {
            areControlsVisible = false
            areSettingsOpen = false
            areVoicesOpen = false
            isSleepOpen = false
            isSkipOpen = false
            areSubtitlesOpen = false
            isTvOpen = false
            areRelatedOpen = false
            isDownloadOpen = false
            isWriting = false
            commentSheets.close()
            isUnsubscribing = false
            areCodesOpen = false
            menus.close()
        }
    }
    // Each sheet over the video belongs here: Back closes it first, and the controls and the next video wait for it.
    val isSheetOpen = areSettingsOpen || areVoicesOpen || isSleepOpen || isSkipOpen || areSubtitlesOpen || areRelatedOpen || isTvOpen ||
        isDownloadOpen || isUnsubscribing || areCodesOpen || isWriting || commentSheets.isOpen || menus.isOpen
    // What's being read or chosen would close along with this video.
    val isBusy = !isMinimized && !isInPictureInPicture &&
        (isSheetOpen || !fullscreen.isFullscreen && (areCommentsShown || isDescriptionShown || isPlaylistShown || isQueueShown))
    LaunchedEffect(isBusy, status.nextAtMs) { if (isBusy && status.nextAtMs != null) viewModel.stay() }
    AskForNotifications(viewModel::shouldAskForNotifications)
    // The small window has no room for it.
    val justSkipped = rememberJustSkipped(viewModel.skipped) { viewModel.video.value?.id }
    SubtitleMessages(snackbar, viewModel.subtitlesRefused)
    SleepMessages(snackbar, viewModel.slept, viewModel::sleepLater)
    MarkMessages(snackbar, viewModel.markProblems, isEnabled = !isMinimized, onSignIn)
    // Comes anew each time, or else a screen opened since would be asked first.
    if (!isMinimized) {
        BackHandler(enabled = !isSheetOpen && (!areCommentsShown && !isDescriptionShown && !isPlaylistShown && !isQueueShown && !isChatShown || fillsWindow)) {
            if (fullscreen.isFullscreen) fullscreen.set(false) else viewModel.setMinimized(true)
        }
    }

    val isActive = playerState != null && (playerState.isPlaying || playerState.isBuffering) && status.error == null
    val isOnlyWindow by remember(isMinimized) { derivedStateOf { isMinimized && place.minimized == 1f } }
    val cover = remember { GlassCover() }
    val codes = rememberQrCodes(player, playerState, still, isEnabled = !isMinimized && !isInPictureInPicture && !isSoundOnly)
    val links = rememberTextLinks(playerState?.durationMs, viewModel::reopen, onLink)
    GlassScreen(
        modifier = if (isActive && !isSoundOnly) Modifier.keepScreenOn() else Modifier,
        cover = cover,
        background = {
            when {
                fillsWindow -> Box(Modifier.fillMaxSize().background(Color.Black).blockTouches())
                !isOnlyWindow -> Box(
                    Modifier.fillMaxSize()
                        .drawnOnce(alpha = { (1 - place.minimized * 1.4f).coerceIn(0f, 1f) })
                        .then(if (isMinimized) Modifier else Modifier.blockTouches()),
                ) { VideoGlow(video) }
            }
        },
    ) {
        VideoMenus(onSignIn, menus, snackbar = snackbar) {
            VideoLayout(
                place = place,
                fillsWindow = fillsWindow,
                picture = {
                    val ratio = playerState?.takeIf { it.videoHeight > 0 }?.let { it.videoWidth.toFloat() / it.videoHeight } ?: (16f / 9)
                    val isMoving by remember { derivedStateOf { place.isBetween || place.mini.isMoving } }
                    PlayerPicture(player, ratio, zoom, isMoving, still, instead = video.thumbnailUrl.takeIf { isSoundOnly })
                },
                heading = {
                    if (!isOnlyWindow) VideoHeading(
                        video = video,
                        details = details,
                        marks = marks,
                        onDescription = { isDescriptionOpen = true },
                        onChannelClick = { onChannelClick(it, video.id) },
                        onSubscribe = { if (it) viewModel.setSubscribed(true) else isUnsubscribing = true },
                        onLike = viewModel::setLiked,
                        download = copies.shown,
                        onDownload = {
                            if (!copies.areAll) viewModel.loadDownloadOptions()
                            isDownloadOpen = true
                        },
                        onSave = { if (viewModel.checkAccount()) menus.open(video, VideoMenuState.Sheet.Playlists) },
                    )
                },
                info = { heading ->
                    if (!isOnlyWindow) CompositionLocalProvider(LocalTextLinks provides links) {
                        key(video.id) {
                            VideoInfo(
                                details, related, comments, { areCommentsOpen = true }, onVideoClick, infoState,
                                heading = heading,
                                playlist = playlist?.let { list -> { modifier -> PlaylistCard(list, video, isNext = status.queued.isEmpty(), { isPlaylistOpen = true }, modifier) } },
                                queue = status.queued.takeIf { it.isNotEmpty() }?.let { queued ->
                                    { modifier -> QueueCard(queued, { isQueueOpen = true }, modifier) }
                                },
                                chat = chat?.let { chat -> { modifier -> LiveChatCard(chat, { isChatOpen = true }, modifier) } },
                            )
                        }
                        PlaylistPanel(
                            visible = isPlaylistShown,
                            list = playlist,
                            video = video,
                            handlesBack = !isMinimized && !fillsWindow,
                            onVideoClick = viewModel::showInPlaylist,
                            onDismiss = { isPlaylistOpen = false },
                        )
                        QueuePanel(
                            visible = isQueueShown,
                            queued = status.queued,
                            handlesBack = !isMinimized && !fillsWindow,
                            onVideoClick = viewModel::playQueued,
                            onRemove = viewModel::removeQueued,
                            onClear = viewModel::clearQueued,
                            onDismiss = { isQueueOpen = false },
                        )
                        LiveChatPanel(
                            visible = isChatShown && !isMinimized,
                            chat = chat,
                            handlesBack = !fillsWindow,
                            onDismiss = { isChatOpen = false },
                        )
                        CommentsPanel(
                            visible = areCommentsShown,
                            comments = comments,
                            count = details?.comments,
                            thread = thread,
                            marks = marks,
                            listState = commentsState,
                            handlesBack = !isMinimized,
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
                        // Over the others: beside the player the title stays in reach while they're open.
                        DescriptionPanel(
                            visible = isDescriptionShown,
                            video = video,
                            details = details,
                            handlesBack = !isMinimized && !fillsWindow,
                            onDismiss = { isDescriptionOpen = false },
                        )
                    }
                },
                beside = chat?.takeIf { isChatOpen && canChatBeside }?.let { chat -> { LiveChatBeside(chat, onDismiss = { isChatOpen = false }) } },
                overlay = {
                    if (isInPictureInPicture) player?.let { playing -> playerState?.let { UnderPictureInPictureButtons(playing, it) } }
                    if (!isInPictureInPicture && !isMinimized) key(video.id) { LeftToRight { PlayerOverlay(
                        player = player,
                        state = playerState,
                        error = status.error,
                        report = status.report,
                        segments = status.segments,
                        chapters = details?.chapters.orEmpty(),
                        storyboard = storyboard,
                        place = place,
                        zoom = zoom,
                        isFullscreen = fullscreen.isFullscreen,
                        areControlsVisible = areControlsVisible || areControlsKept,
                        canHideControls = !isSheetOpen,
                        // Otherwise it's below the picture.
                        heading = video.copy(author = details?.channel?.name ?: video.author).takeIf { fullscreen.isFullscreen },
                        isLiked = marks[Mark.VideoLike(video.id)] ?: (details?.isLiked == true),
                        next = status.next,
                        nextAtMs = status.nextAtMs,
                        onStay = viewModel::stay,
                        onControlsVisible = { areControlsVisible = it },
                        // So is this.
                        onLike = { liked: Boolean -> viewModel.setLiked(liked) }.takeIf { fullscreen.isFullscreen && details != null },
                        onSubtitles = viewModel::setShowSubtitles,
                        onChat = { isChatOpen = !isChatOpen }.takeIf { chat != null && canChatBeside },
                        onTv = { isTvOpen = true }.takeIf { canSendToTv },
                        isHeardAlong = isHeardAlong,
                        onHearAlong = viewModel::hearAlong,
                        onSettings = { areSettingsOpen = true },
                        onFullscreen = fullscreen.set,
                        onMinimize = { viewModel.setMinimized(true) },
                        onRelated = {
                            if (related.isNotEmpty()) {
                                areControlsVisible = false
                                areRelatedOpen = true
                            }
                        },
                        onRetry = viewModel::retry,
                        onSignIn = signInOffer?.let { hasAccounts -> { onSignIn(hasAccounts) } },
                        onPicture = {
                            viewModel.setSoundOnly(false)
                            if (video.isSoundOnly) viewModel.open(video.copy(isSoundOnly = false))
                        }.takeIf { isSoundOnly },
                        codes = codes,
                        onCodes = { areCodesOpen = true },
                        skipped = justSkipped.of(video.id),
                        onUndoSkip = {
                            justSkipped.clear()
                            player?.seekTo(it.startMs)
                        },
                    ) } }
                },
                mini = {
                    if (isMinimized && !isInPictureInPicture) LeftToRight {
                        MiniPlayer(
                            player = player,
                            state = playerState,
                            window = place.mini,
                            onExpand = { viewModel.setMinimized(false) },
                            onClose = viewModel::close,
                        )
                    }
                },
            )
            if (!isInPictureInPicture) SnackbarHost(
                snackbar,
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                    .padding(bottom = if (fullscreen.isFullscreen || isMinimized) 88.dp else 8.dp),
            ) { GlassSnackbar(it) }

            if (playerState != null) PlaybackSettingsSheet(
                visible = areSettingsOpen && !isInPictureInPicture,
                qualities = playerState.qualities,
                selectedQuality = settings.quality?.let(playerState.qualities::closestTo),
                playingQuality = playerState.playingQuality,
                soundOnly = settings.soundOnly,
                speed = playerState.speed,
                voices = playerState.voices,
                voice = playerState.voice,
                subtitles = playerState.subtitles,
                shownSubtitles = playerState.shownSubtitles,
                sleep = status.sleep,
                autoplay = settings.autoplay,
                skipped = settings.skipCategories,
                pictureInPicture = settings.pictureInPicture,
                pauseOnLeave = settings.pauseOnLeave,
                pauseOnScreenOff = settings.pauseOnScreenOff,
                onQuality = { viewModel.setQuality(it?.lines) },
                onSoundOnly = { viewModel.setSoundOnly(true) },
                onSpeed = { player?.setPlaybackSpeed(it) },
                onVoice = {
                    areSettingsOpen = false
                    areVoicesOpen = true
                },
                onSubtitles = {
                    areSettingsOpen = false
                    areSubtitlesOpen = true
                },
                onSleep = {
                    areSettingsOpen = false
                    isSleepOpen = true
                },
                onAutoplay = viewModel::setAutoplay,
                onSkip = {
                    areSettingsOpen = false
                    isSkipOpen = true
                },
                onPictureInPicture = viewModel::setPictureInPicture,
                onPauseOnLeave = viewModel::setPauseOnLeave,
                onPauseOnScreenOff = viewModel::setPauseOnScreenOff,
                onDismiss = { areSettingsOpen = false },
            )
            if (playerState != null) SkipSheet(
                visible = isSkipOpen && !isInPictureInPicture,
                skipped = settings.skipCategories,
                onChange = viewModel::setSkip,
                onDismiss = { isSkipOpen = false },
            )
            if (playerState != null) VoicesSheet(
                visible = areVoicesOpen && !isInPictureInPicture,
                voices = playerState.voices,
                playing = playerState.voice,
                onSelect = {
                    areVoicesOpen = false
                    viewModel.setVoice(it)
                },
                onDismiss = { areVoicesOpen = false },
            )
            if (playerState != null) SubtitlesSheet(
                visible = areSubtitlesOpen && !isInPictureInPicture,
                subtitles = playerState.subtitles,
                shown = playerState.shownSubtitles,
                onSelect = {
                    areSubtitlesOpen = false
                    if (it != null) viewModel.setSubtitles(it) else viewModel.setShowSubtitles(false)
                },
                onDismiss = { areSubtitlesOpen = false },
            )
            TvSheet(
                visible = isTvOpen && !isInPictureInPicture,
                onSelect = {
                    isTvOpen = false
                    onSendToTv(it, video.copy(author = details?.channel?.name ?: video.author), player?.currentPosition ?: 0)
                },
                onDismiss = { isTvOpen = false },
            )
            if (playerState != null) SleepSheet(
                visible = isSleepOpen && !isInPictureInPicture,
                sleep = status.sleep,
                isLive = playerState.isLive,
                onSelect = {
                    isSleepOpen = false
                    viewModel.setSleep(it)
                },
                onDismiss = { isSleepOpen = false },
            )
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
            UnsubscribeQuestion(
                isUnsubscribing, details?.channel?.name.orEmpty(),
                onConfirm = { viewModel.setSubscribed(false) },
                onDismiss = { isUnsubscribing = false },
            )
            RelatedVideosSheet(
                visible = areRelatedOpen && !isInPictureInPicture,
                videos = related,
                onVideoClick = {
                    areRelatedOpen = false
                    onVideoClick(it)
                },
                onDismiss = { areRelatedOpen = false },
            )
        }
    }
}

/** What the open video can be downloaded in, or what to do with it if it is already. */
@Composable
fun BoxScope.DownloadSheets(viewModel: VideoViewModel, isOpen: Boolean, onDismiss: () -> Unit) {
    val copies by viewModel.copies.collectAsStateWithLifecycle()
    val options by viewModel.downloadOptions.collectAsStateWithLifecycle()
    DownloadSheets(
        isOpen, copies, options,
        onSelect = viewModel::startDownload,
        onReload = viewModel::loadDownloadOptions,
        onRetry = viewModel::retryDownload,
        onRemove = viewModel::removeDownload,
        onDismiss = onDismiss,
    )
}

private val PlayerCorner = 24.dp

/** Keeps the touches from the screens under this one. */
fun Modifier.blockTouches() = pointerInput(Unit) {
    awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
}

/** Tells the small window where it may rest: beside the system bars and the floating bars of any screen. */
@Composable
private fun FitMiniWindow(window: MiniWindow, takenBottom: TakenBottom) {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val size = LocalWindowInfo.current.containerSize.toSize()
    val room = windowRoom()
    val sides = sideInsets.asPaddingValues()
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + if (room.isLow) 8.dp else 72.dp
    val bars = if (room.isWide) 16.dp else 92.dp
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + bars
    // The keyboard as well: one may search with a video in the corner.
    val bottomNow = WindowInsets.navigationBars.union(WindowInsets.ime).asPaddingValues().calculateBottomPadding() + bars
    val taken by animateIntAsState(takenBottom.height, MaterialTheme.motionScheme.defaultSpatialSpec())
    val left = sides.calculateLeftPadding(direction) + if (room.isWide) 104.dp else 12.dp
    val right = sides.calculateRightPadding(direction) + 12.dp
    with(density) {
        val small = (minOf(size.width, size.height) * 0.52f).coerceIn(180.dp.toPx(), 300.dp.toPx())
        // Over a tall sheet there may be no room for it: it stays at the top then.
        val highest = top.toPx() + small * 9 / 16
        val free = Rect(left.toPx(), top.toPx(), size.width - right.toPx(), maxOf(size.height - bottom.toPx(), highest))
        val lowestNow = maxOf(size.height - maxOf(bottomNow.toPx(), taken + 8.dp.toPx()), highest)
        val large = minOf(free.width, (lowestNow - free.top) * 16 / 9, 480.dp.toPx())
        SideEffect { window.fit(size, free, lowestNow, small, large, MiniEdge.toPx()) }
    }
}

/** The video's own colours glow behind the screen, blurred beyond recognition and dimmed for the text over them. */
@Composable
private fun VideoGlow(video: Video) {
    val surface = backdropColor
    // A light screen it would make a dirty grey.
    if (!isDark) {
        Box(Modifier.fillMaxSize().background(surface))
        return
    }
    val context = LocalContext.current
    // Android 11 and older can't blur: there it's made so small that nothing but the colours is left, with no soft lower edge.
    val canBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val picture: Any? = if (canBlur) video.thumbnailUrl else remember(context, video.thumbnailUrl) {
        ImageRequest.Builder(context).data(video.thumbnailUrl).size(8, 5).precision(Precision.EXACT).build()
    }
    Box(Modifier.fillMaxSize().background(surface)) {
        AsyncImage(
            model = picture,
            contentDescription = null,
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.6f).blur(72.dp, BlurredEdgeTreatment.Unbounded)
                .graphicsLayer { alpha = 0.75f },
            contentScale = ContentScale.Crop,
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0f to surface.copy(alpha = 0.25f), (if (canBlur) 0.65f to surface.copy(alpha = 0.85f) else 0.6f to surface)),
            ),
        )
    }
}

@Composable
fun PlayerError(error: AppError, report: String?, onRetry: () -> Unit, onSignIn: (() -> Unit)?) {
    Column(
        modifier = Modifier.fillMaxSize().background(Color.Black).padding(horizontal = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Text(
            text = if (error == AppError.Unknown) stringResource(R.string.playback_error) else error.message(),
            color = Color.White,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 5,
        )
        if (onSignIn == null) RetryButton(onRetry)
        // One below the other with large letters.
        else FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
            OutlinedButton(onRetry.felt(), colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) {
                Text(stringResource(R.string.retry))
            }
            Button(onSignIn.felt()) { Text(stringResource(R.string.sign_in_action)) }
        }
        if (report != null) Text(
            text = report,
            color = Color.White.copy(alpha = 0.6f),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 4,
        )
    }
}

/**
 * The player over what's told about the video, or beside it if there's room for two panes. The picture stays at the same
 * place in the tree whatever the layout, or else its surface would be made anew. On the way to the small window it's
 * only drawn smaller, since measuring it anew in every frame would be slow.
 *
 * @param beside what takes a part of the window when the player fills it
 */
@Composable
private fun VideoLayout(
    place: VideoPlace,
    fillsWindow: Boolean,
    picture: @Composable () -> Unit,
    heading: @Composable () -> Unit,
    info: @Composable (heading: (@Composable () -> Unit)?) -> Unit,
    beside: (@Composable () -> Unit)?,
    overlay: @Composable () -> Unit,
    mini: @Composable () -> Unit,
) {
    val hasTwoPanes = windowRoom().hasTwoPanes
    val insets = sideInsets.union(WindowInsets.statusBars)
    Layout(
        contents = listOf(
            {
                if (!fillsWindow) Box {
                    if (hasTwoPanes) Box(Modifier.verticalScroll(rememberScrollState())) { heading() } else info(heading)
                }
            },
            { if (!fillsWindow && hasTwoPanes) Box { info(null) } },
            { Box { picture() } },
            { Box { overlay() } },
            { Box { mini() } },
            { if (fillsWindow && beside != null) Box { beside() } },
        ),
        modifier = Modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val (panes, sidePanes, pictures, overlays, minis) = measurables
        val window = IntSize(constraints.maxWidth, constraints.maxHeight)
        val left = if (fillsWindow) 0 else insets.getLeft(this, layoutDirection)
        val top = if (fillsWindow) 0 else insets.getTop(this)
        val besideWidth = if (fillsWindow && beside != null) minOf(window.width * 0.36f, MaxBesideWidth.toPx()).roundToInt() else 0
        val width = window.width - left - if (fillsWindow) besideWidth else insets.getRight(this, layoutDirection)
        val height = window.height - top
        val gap = 8.dp.roundToPx()

        // The text under the player always gets some room as well.
        val playerWidth = when {
            fillsWindow -> width.toFloat()
            hasTwoPanes -> minOf(width * 0.62f, (height - 120.dp.toPx()) * 16 / 9)
            else -> minOf(width.toFloat(), height * 0.55f * 16 / 9)
        }.roundToInt().coerceAtLeast(0)
        val playerSize = IntSize(playerWidth, if (fillsWindow) height else playerWidth * 9 / 16)
        val playerPlace = when {
            fillsWindow -> IntOffset.Zero
            hasTwoPanes -> IntOffset(left + gap, top + gap / 2)
            else -> IntOffset(left + (width - playerWidth) / 2, top)
        }
        // From edge to edge it has no corners.
        val corner = if (playerWidth == width) 0.dp else PlayerCorner
        val playerShape = if (corner == 0.dp) RectangleShape else panelShape(corner)
        place.full = Rect(playerPlace.toOffset(), playerSize.toSize())

        val under = playerPlace.y + playerSize.height + gap
        val paneWidth = if (hasTwoPanes) playerWidth + gap * 2 else minOf(width, MaxPaneWidth.roundToPx())
        val pane = panes.singleOrNull()?.measure(Constraints.fixed(paneWidth, (window.height - under).coerceAtLeast(0)))
        val sideX = playerWidth + gap
        val sidePane = sidePanes.singleOrNull()?.measure(Constraints.fixed((width - sideX).coerceAtLeast(0), height))
        val besidePane = measurables[5].singleOrNull()?.measure(Constraints.fixed(besideWidth, window.height))
        val pictureOnly = pictures.single().measure(Constraints.fixed(playerSize.width, playerSize.height))
        val over = overlays.single().measure(Constraints.fixed(playerSize.width, playerSize.height))
        val miniRect = place.mini.rect
        val small = minis.single().measure(Constraints.fixed(miniRect.width.roundToInt().coerceAtLeast(0), miniRect.height.roundToInt().coerceAtLeast(0)))

        layout(window.width, window.height) {
            val leaving: GraphicsLayerScope.() -> Unit = { alpha = (1 - place.minimized * 2f).coerceIn(0f, 1f) }
            // Not the layer's translation: once that's back to zero, Compose (1.13.1) goes on telling its old value to
            // those who ask where they are inside (GraphicsLayerOwnerLayer.getInverseMatrix), and the glass shows a
            // wrong part of the background.
            val below = (place.minimized * window.height / 2).roundToInt()
            pane?.placeWithLayer(if (hasTwoPanes) left else left + (width - paneWidth) / 2, under + below, layerBlock = leaving)
            sidePane?.placeWithLayer(left + sideX, top + below, layerBlock = leaving)
            besidePane?.place(width, 0)
            pictureOnly.placeWithLayer(0, 0) {
                val rect = place.rect
                val scale = if (playerSize.width > 0) rect.width / playerSize.width else 1f
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = scale
                scaleY = scale
                translationX = rect.left
                translationY = rect.top
                clip = !fillsWindow || place.pull != 0f
                // Its corners are drawn smaller along with it.
                shape = if (place.minimized == 0f) playerShape else RoundedCornerShape(lerp(corner, 16.dp, place.minimized) / scale)
                shadowElevation = if (place.minimized > 0f) 8.dp.toPx() / scale else 0f
            }
            over.placeWithLayer(playerPlace) {
                alpha = (1 - place.minimized * 5f - abs(place.pull) / 200.dp.toPx()).coerceIn(0f, 1f)
                clip = !fillsWindow
                shape = playerShape
            }
            small.placeWithLayer(miniRect.left.roundToInt(), miniRect.top.roundToInt()) {
                alpha = ((place.minimized - 0.8f) * 5).coerceIn(0f, 1f)
            }
        }
    }
}

private val MaxPaneWidth = 1050.dp
private val MaxBesideWidth = 420.dp

/** Shows what has been skipped, with a way back to it. */
@Composable
fun SkipMessages(snackbar: SnackbarHostState, skipped: Flow<SkipSegment>, onUndo: (Long) -> Unit) {
    val resources = LocalResources.current
    // The player comes later than the first composition.
    val undo by rememberUpdatedState(onUndo)
    LaunchedEffect(skipped) {
        skipped.collect {
            val result = snackbar.showSnackbar(
                message = resources.getString(R.string.skipped, resources.getString(it.category.title)),
                actionLabel = resources.getString(R.string.undo),
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) undo(it.startMs)
        }
    }
}

/**
 * Out of sight only the sound goes on: the picture would only waste traffic. Closing the small window stops the video,
 * since there's a setting for the sound alone; the screen going off doesn't close it. Follows the lifecycle directly,
 * since nothing is recomposed while the app is out of sight.
 *
 * @param isUnwanted whether it's hidden anyway
 */
@Composable
fun HideVideoWhenUnseen(player: Player?, isUnwanted: Boolean = false) {
    val owner = LocalLifecycleOwner.current
    val activity = LocalActivity.current
    DisposableEffect(player, owner, activity, isUnwanted) {
        val observer = LifecycleEventObserver { source, event ->
            val isLeft = event == Lifecycle.Event.ON_STOP && activity?.isInPictureInPictureMode == true
            // With the screen off the small window goes out of sight by itself and comes back later. Nobody can close it meanwhile.
            if (isLeft && !activity.isScreenOffOrLocked()) player?.pause()
            player?.setVideoHidden(isUnwanted || !source.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        }
        // Also tells the current state right away.
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}

/** Without the permission the sound still goes on out of the app, but there's nothing to stop it with. */
@Composable
fun AskForNotifications(shouldAsk: suspend () -> Boolean) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        val permission = Manifest.permission.POST_NOTIFICATIONS
        val granted = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        if (!granted && shouldAsk()) launcher.launch(permission)
    }
}
