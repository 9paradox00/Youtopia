package io.github.smarttubemobile.ui.video

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.AppError
import io.github.smarttubemobile.data.SkipCategory
import io.github.smarttubemobile.data.SkipSegment
import io.github.smarttubemobile.data.Video
import io.github.smarttubemobile.playback.closestTo
import io.github.smarttubemobile.ui.common.BackButton
import io.github.smarttubemobile.ui.common.RetryButton
import io.github.smarttubemobile.ui.common.appViewModel
import io.github.smarttubemobile.ui.common.message
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow

@Composable
fun VideoScreen(
    video: Video,
    onBack: () -> Unit,
    viewModel: VideoViewModel = appViewModel { app, _ -> VideoViewModel(app.context, video, app.youTube, app.settings) },
) {
    val player by viewModel.player.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val description by viewModel.description.collectAsStateWithLifecycle()
    val playerState = player?.let { rememberPlayerUiState(it) }
    val fullscreen = rememberFullscreen(isPortraitVideo = playerState?.isPortrait == true)
    val isInPictureInPicture = rememberIsInPictureInPicture()
    val fillsWindow = fullscreen.isFullscreen || isInPictureInPicture
    var playerBounds by remember { mutableStateOf<Rect?>(null) }
    var areSettingsOpen by rememberSaveable { mutableStateOf(false) }
    var areControlsVisible by remember { mutableStateOf(true) }
    val snackbar = remember { SnackbarHostState() }

    HideVideoWhenUnseen(player)
    player?.let {
        if (playerState == null) return@let
        AutoPictureInPicture(
            player = it,
            isEnabled = settings.pictureInPicture && playerState.isPlaying && status.error == null,
            isPlaying = playerState.isPlaying,
            videoWidth = playerState.videoWidth,
            videoHeight = playerState.videoHeight,
            bounds = playerBounds,
        )
    }
    // The small window only has room for the picture.
    LaunchedEffect(isInPictureInPicture) {
        if (isInPictureInPicture) {
            areControlsVisible = false
            areSettingsOpen = false
        }
    }
    AskForNotifications(viewModel::shouldAskForNotifications)
    SkipMessages(snackbar, viewModel.skipped) { player?.seekTo(it) }
    BackHandler(enabled = fullscreen.isFullscreen) { fullscreen.set(false) }

    val isActive = playerState != null && (playerState.isPlaying || playerState.isBuffering) && status.error == null
    Surface(
        modifier = Modifier.fillMaxSize().then(if (isActive) Modifier.keepScreenOn() else Modifier),
        color = if (fillsWindow) Color.Black else MaterialTheme.colorScheme.surface,
    ) {
        Box {
            // The player stays at the same place in the tree, or else its surface would be made anew.
            Column(if (fillsWindow) Modifier else Modifier.statusBarsPadding()) {
                Box(
                    modifier = Modifier
                        .then(if (fillsWindow) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(16f / 9))
                        .background(Color.Black)
                        .onGloballyPositioned { playerBounds = it.boundsInWindow() },
                    contentAlignment = Alignment.Center,
                ) {
                    val current = player
                    if (current == null || playerState == null) {
                        if (status.error == null) PlayerSpinner()
                    } else {
                        Player(
                            player = current,
                            state = playerState,
                            segments = status.segments,
                            isFullscreen = fullscreen.isFullscreen,
                            areSettingsOpen = areSettingsOpen,
                            areControlsVisible = areControlsVisible,
                            onControlsVisible = { areControlsVisible = it },
                            onSettings = { areSettingsOpen = true },
                            onFullscreen = { fullscreen.set(!fullscreen.isFullscreen) },
                        )
                    }
                    status.error?.let { PlayerError(it, viewModel::retry) }
                    if (!isInPictureInPicture && (areControlsVisible || current == null || status.error != null)) {
                        BackButton(
                            onClick = { if (fullscreen.isFullscreen) fullscreen.set(false) else onBack() },
                            modifier = Modifier.align(Alignment.TopStart).cutoutPadding(fullscreen.isFullscreen),
                            tint = Color.White,
                        )
                    }
                }
                if (!fillsWindow) Details(video, description)
            }
            if (!isInPictureInPicture) SnackbarHost(
                snackbar,
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                    .padding(bottom = if (fullscreen.isFullscreen) 56.dp else 0.dp),
            )
        }
    }

    if (areSettingsOpen && player != null && playerState != null) {
        PlaybackSettingsSheet(
            qualities = playerState.qualities,
            selectedQuality = settings.quality?.let(playerState.qualities::closestTo),
            speed = playerState.speed,
            skipSponsors = settings.skipSponsors,
            pictureInPicture = settings.pictureInPicture,
            onQuality = { viewModel.setQuality(it?.lines) },
            onSpeed = { player?.setPlaybackSpeed(it) },
            onSkipSponsors = viewModel::setSkipSponsors,
            onPictureInPicture = viewModel::setPictureInPicture,
            onDismiss = { areSettingsOpen = false },
        )
    }
}

/** The picture, and the controls over it that come and go with a tap. */
@OptIn(UnstableApi::class)
@Composable
private fun BoxScope.Player(
    player: Player,
    state: PlayerUiState,
    segments: List<SkipSegment>,
    isFullscreen: Boolean,
    areSettingsOpen: Boolean,
    areControlsVisible: Boolean,
    onControlsVisible: (Boolean) -> Unit,
    onSettings: () -> Unit,
    onFullscreen: () -> Unit,
) {
    var isSeeking by remember { mutableStateOf(false) }
    val toggleControls = { onControlsVisible(!areControlsVisible) }

    LaunchedEffect(areControlsVisible, state.isPlaying, isSeeking, areSettingsOpen) {
        if (areControlsVisible && state.isPlaying && !isSeeking && !areSettingsOpen) {
            delay(CONTROLS_TIMEOUT_MS)
            onControlsVisible(false)
        }
    }

    ContentFrame(player, Modifier.hazeSource(SpikeHaze), surfaceType = SURFACE_TYPE_TEXTURE_VIEW)
    Box(Modifier.matchParentSize().playerGestures(player, toggleControls))
    AnimatedVisibility(areControlsVisible, Modifier.matchParentSize(), enter = fadeIn(), exit = fadeOut()) {
        PlayerControls(
            player = player,
            state = state,
            segments = segments,
            isFullscreen = isFullscreen,
            onSeeking = { isSeeking = it },
            onSettings = onSettings,
            onFullscreen = onFullscreen,
            modifier = Modifier.playerGestures(player, toggleControls).cutoutPadding(isFullscreen),
        )
    }
    if (state.isBuffering) PlayerSpinner()
}

@Composable
private fun PlayerError(error: AppError, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().background(Color.Black).padding(horizontal = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Text(
            text = if (error == AppError.Unknown) stringResource(R.string.playback_error) else error.message(),
            color = Color.White,
            textAlign = TextAlign.Center,
            maxLines = 5,
        )
        RetryButton(onRetry)
    }
}

@Composable
private fun Details(video: Video, description: String?) {
    SelectionContainer {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(video.title, style = MaterialTheme.typography.titleLarge)
            video.subtitle?.let {
                Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            description?.let { Text(it, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

/** Shows what has been skipped, with a way back to it. */
@Composable
private fun SkipMessages(snackbar: SnackbarHostState, skipped: Flow<SkipSegment>, onUndo: (Long) -> Unit) {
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

private val SkipCategory.title: Int
    get() = when (this) {
        SkipCategory.Sponsor -> R.string.skip_sponsor
        SkipCategory.SelfPromotion -> R.string.skip_selfpromo
        SkipCategory.Interaction -> R.string.skip_interaction
        SkipCategory.Intro -> R.string.skip_intro
        SkipCategory.Outro -> R.string.skip_outro
        SkipCategory.Preview -> R.string.skip_preview
        SkipCategory.NonMusic -> R.string.skip_nonmusic
    }

/**
 * Out of sight only the sound goes on: the picture would only waste traffic. Closing the small window stops the video,
 * since there's a setting for the sound alone. Follows the lifecycle directly, since nothing is recomposed while the
 * app is out of sight.
 */
@Composable
private fun HideVideoWhenUnseen(player: Player?) {
    val owner = LocalLifecycleOwner.current
    val activity = LocalActivity.current
    DisposableEffect(player, owner, activity) {
        val observer = LifecycleEventObserver { source, event ->
            if (event == Lifecycle.Event.ON_STOP && activity?.isInPictureInPictureMode == true) player?.pause()
            player?.setVideoHidden(!source.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        }
        // Also tells the current state right away.
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}

private fun Player.setVideoHidden(hidden: Boolean) {
    val parameters = trackSelectionParameters
    if (C.TRACK_TYPE_VIDEO in parameters.disabledTrackTypes == hidden) return
    trackSelectionParameters = parameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, hidden).build()
}

/** Without the permission the sound still goes on out of the app, but there's nothing to stop it with. */
@Composable
private fun AskForNotifications(shouldAsk: suspend () -> Boolean) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        val permission = Manifest.permission.POST_NOTIFICATIONS
        val granted = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        if (!granted && shouldAsk()) launcher.launch(permission)
    }
}

/** A tap shows or hides the controls, a double tap on a side seeks by 10 seconds. */
private fun Modifier.playerGestures(player: Player, onTap: () -> Unit) = pointerInput(player) {
    detectTapGestures(
        onTap = { onTap() },
        onDoubleTap = {
            when {
                it.x < size.width / 3 -> player.seekBack()
                it.x > size.width * 2 / 3 -> player.seekForward()
            }
        },
    )
}

/** In full screen the picture goes under the camera cutout, the buttons don't. */
private fun Modifier.cutoutPadding(isFullscreen: Boolean) =
    if (isFullscreen) displayCutoutPadding() else this

private const val CONTROLS_TIMEOUT_MS = 3_000L

val SpikeHaze = HazeState()
