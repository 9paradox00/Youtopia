package io.github.smarttubemobile.ui.video

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.modifiers.resizeWithContentScale
import androidx.media3.ui.compose.state.rememberPresentationState
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.SkipCategory
import io.github.smarttubemobile.data.SkipSegment
import io.github.smarttubemobile.player.VideoError
import io.github.smarttubemobile.player.VideoInfo
import io.github.smarttubemobile.ui.feed.RetryButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow

@OptIn(UnstableApi::class)
@Composable
fun VideoScreen(
    video: VideoInfo,
    subtitle: String,
    onBack: () -> Unit,
    viewModel: VideoViewModel = viewModel(factory = VideoViewModel.Factory),
) {
    LaunchedEffect(video.id) { viewModel.open(video) }
    val title = video.title

    val videoPlayer = viewModel.player
    val player = videoPlayer.player
    val state by videoPlayer.state.collectAsStateWithLifecycle()
    val progress by rememberPlaybackProgress(player)
    val presentation = rememberPresentationState(player)
    val videoSize = presentation.videoSizeDp
    val fullscreen = rememberFullscreen(isPortraitVideo = videoSize != null && videoSize.height > videoSize.width)

    var areControlsVisible by remember { mutableStateOf(true) }
    var isSeeking by remember { mutableStateOf(false) }
    var areSettingsOpen by rememberSaveable { mutableStateOf(false) }

    // Out of sight only the sound goes on, the picture would waste the traffic.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { videoPlayer.setVideoHidden(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { videoPlayer.setVideoHidden(false) }
    KeepScreenOn(progress.isPlayRequested && state.error == null)
    AskForNotifications(viewModel::shouldAskForNotifications)
    BackHandler(enabled = fullscreen.isFullscreen) { fullscreen.set(false) }

    LaunchedEffect(areControlsVisible, progress.isPlaying, isSeeking, areSettingsOpen) {
        if (areControlsVisible && progress.isPlaying && !isSeeking && !areSettingsOpen) {
            delay(CONTROLS_TIMEOUT_MS)
            areControlsVisible = false
        }
    }

    val snackbar = remember { SnackbarHostState() }
    SkipMessages(snackbar, videoPlayer.skipped) { player.seekTo(it) }

    Surface(Modifier.fillMaxSize(), color = if (fullscreen.isFullscreen) Color.Black else MaterialTheme.colorScheme.surface) {
        Box {
            // The player stays at the same place in the tree, or else its surface would be created anew.
            Column(if (fullscreen.isFullscreen) Modifier else Modifier.statusBarsPadding()) {
                Box(
                    modifier = (if (fullscreen.isFullscreen) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(16f / 9))
                        .background(Color.Black),
                    contentAlignment = Alignment.Center,
                ) {
                    PlayerSurface(player, Modifier.resizeWithContentScale(ContentScale.Fit, videoSize))
                    if (presentation.coverSurface) Box(Modifier.matchParentSize().background(Color.Black))

                    val error = state.error
                    if (error != null) {
                        PlayerError(error, videoPlayer::retry)
                    } else {
                        Box(
                            Modifier.matchParentSize().playerGestures(
                                player = player,
                                onTap = { areControlsVisible = !areControlsVisible },
                            )
                        )
                        // Qualified, or else it'd be the one for the column outside.
                        androidx.compose.animation.AnimatedVisibility(areControlsVisible, Modifier.matchParentSize(), fadeIn(), fadeOut()) {
                            PlayerControls(
                                progress = progress,
                                segments = state.segments,
                                isLive = state.isLive,
                                isLoading = state.isLoading,
                                isFullscreen = fullscreen.isFullscreen,
                                onPlayPause = {
                                    when {
                                        progress.isPlayRequested -> player.pause()
                                        progress.isEnded -> { player.seekToDefaultPosition(); player.play() }
                                        else -> player.play()
                                    }
                                },
                                onSeek = player::seekTo,
                                onSeeking = { isSeeking = it },
                                onSettings = { areSettingsOpen = true },
                                onFullscreen = { fullscreen.set(!fullscreen.isFullscreen) },
                                modifier = Modifier
                                    .playerGestures(player, onTap = { areControlsVisible = !areControlsVisible })
                                    .then(if (fullscreen.isFullscreen) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier),
                            )
                        }
                        if (state.isLoading || progress.isBuffering) PlayerSpinner()
                    }
                    if (areControlsVisible || error != null) {
                        IconButton(
                            onClick = { if (fullscreen.isFullscreen) fullscreen.set(false) else onBack() },
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .then(if (fullscreen.isFullscreen) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), tint = Color.White)
                        }
                    }
                }
                if (!fullscreen.isFullscreen) Details(title, subtitle, state.description)
            }
            SnackbarHost(
                snackbar,
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                    .padding(bottom = if (fullscreen.isFullscreen) 56.dp else 0.dp),
            )
        }
    }

    if (areSettingsOpen) {
        PlaybackSettingsSheet(
            state = state,
            speed = progress.speed,
            onQuality = videoPlayer::selectQuality,
            onSpeed = player::setPlaybackSpeed,
            onSkipSponsors = videoPlayer::setSkipSponsors,
            onDismiss = { areSettingsOpen = false },
        )
    }
}

@Composable
private fun Details(title: String, subtitle: String, description: String?) {
    SelectionContainer {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (description != null) {
                Text(description, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun PlayerError(error: VideoError, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.padding(horizontal = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = when (error) {
                VideoError.Network -> stringResource(R.string.feed_network_error)
                VideoError.Playback -> stringResource(R.string.playback_error)
                is VideoError.Unavailable -> error.reason ?: stringResource(R.string.video_unavailable)
            },
            color = Color.White,
            textAlign = TextAlign.Center,
            maxLines = 5,
        )
        RetryButton(onRetry)
    }
}

@Composable
private fun SkipMessages(
    snackbar: SnackbarHostState,
    skipped: Flow<SkipSegment>,
    onUndo: (Long) -> Unit,
) {
    val resources = LocalResources.current
    LaunchedEffect(skipped) {
        skipped.collect {
            val result = snackbar.showSnackbar(
                message = resources.getString(R.string.skipped, resources.getString(it.category.title)),
                actionLabel = resources.getString(R.string.undo),
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) onUndo(it.startMs)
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

@Composable
private fun KeepScreenOn(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, enabled) {
        view.keepScreenOn = enabled
        onDispose { view.keepScreenOn = false }
    }
}

private const val CONTROLS_TIMEOUT_MS = 3_000L

/** Without the permission the sound still goes on out of the app, but there's nothing to stop it with. */
@Composable
private fun AskForNotifications(shouldAsk: () -> Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted && shouldAsk()) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
