package io.github.youtopia.ui.playlists

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.youtopia.R
import io.github.youtopia.data.DismissedVideos
import io.github.youtopia.data.Playlist
import io.github.youtopia.data.Video
import io.github.youtopia.downloads.DownloadState
import io.github.youtopia.downloads.KeptCopies
import io.github.youtopia.ui.common.MarkMessages
import io.github.youtopia.ui.common.RetryButton
import io.github.youtopia.ui.common.appViewModel
import io.github.youtopia.ui.common.message
import io.github.youtopia.ui.downloads.DownloadSheets
import io.github.youtopia.ui.downloads.statusText
import io.github.youtopia.ui.feed.Thumbnail
import io.github.youtopia.ui.glass.GlassGroup
import io.github.youtopia.ui.glass.GlassSheet
import io.github.youtopia.ui.glass.GlassSnackbar
import io.github.youtopia.ui.glass.smoothShape
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.touch.felt
import io.github.youtopia.ui.touch.feltAsSwitch
import io.github.youtopia.ui.video.SheetHeading
import io.github.youtopia.ui.video.share
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withTimeoutOrNull


/** What's open of a video's menu. */
@Stable
class VideoMenuState {
    enum class Sheet { Actions, Playlists, Download }

    /** Stays after the sheet is closed, for the sheet to show while it slides away. */
    var video by mutableStateOf<Video?>(null)
        private set
    var sheet by mutableStateOf<Sheet?>(null)
        private set
    val isOpen: Boolean get() = sheet != null

    fun open(video: Video, sheet: Sheet = Sheet.Actions) {
        this.video = video
        this.sheet = sheet
    }

    fun close() {
        sheet = null
    }
}

/** Puts a video after the open one, see [io.github.youtopia.ui.video.VideoViewModel.enqueue]. */
val LocalEnqueue = staticCompositionLocalOf<(video: Video, isFirst: Boolean) -> Boolean> { { _, _ -> false } }

/** The menu that a long press on a video opens, null where there's none. */
val LocalVideoMenu = staticCompositionLocalOf<VideoMenuState?> { null }

@Composable
fun rememberVideoMenu(video: Video): (() -> Unit)? {
    val menu = LocalVideoMenu.current ?: return null
    return remember(menu, video) { { menu.open(video) } }
}

/**
 * The content of a [io.github.youtopia.ui.glass.GlassScreen] whose videos have a menu, and the menu over it.
 *
 * @param playlist the one whose videos these are
 * @param onDismissed told when a video isn't interesting
 * @param extras what else the menu has, at the top
 * @param snackbar the screen's own if it has one: then it also tells of the problems, see [MarkMessages]
 */
@Composable
fun BoxScope.VideoMenus(
    onSignIn: (hasAccounts: Boolean) -> Unit,
    state: VideoMenuState = remember { VideoMenuState() },
    playlist: Playlist? = null,
    snackbar: SnackbarHostState? = null,
    onDismissed: (Video) -> Unit = {},
    extras: (@Composable ColumnScope.() -> Unit)? = null,
    viewModel: VideoMenuViewModel = appViewModel { app, _ ->
        VideoMenuViewModel(app.youTube, app.marks, app.downloads, app.dismissed, app.settings)
    },
    content: @Composable BoxScope.() -> Unit,
) {
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val copies by viewModel.copies.collectAsStateWithLifecycle()
    val options by viewModel.downloadOptions.collectAsStateWithLifecycle()
    val video = state.video
    val focus = LocalFocusManager.current
    LaunchedEffect(state.isOpen, video) {
        if (video == null) return@LaunchedEffect
        // The title of a new playlist may still have the keyboard open.
        if (state.isOpen) viewModel.load(video) else focus.clearFocus()
    }

    CompositionLocalProvider(LocalVideoMenu provides state) { content() }

    val messages = snackbar ?: remember { SnackbarHostState() }
    ChangeMessages(messages, viewModel.messages, viewModel::undoDismissal)
    if (snackbar == null) {
        MarkMessages(messages, viewModel.problems, isEnabled = LocalIsInFront.current, onSignIn)
        SnackbarHost(
            messages,
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 88.dp),
        ) { GlassSnackbar(it) }
    }

    GlassSheet(visible = state.sheet == VideoMenuState.Sheet.Actions, onDismiss = state::close) {
        if (video != null) Actions(video, playlist, playlists, copies, viewModel, state, onDismissed, extras)
    }
    GlassSheet(visible = state.sheet == VideoMenuState.Sheet.Playlists, onDismiss = state::close, Modifier.imePadding()) {
        if (video != null) key(video.id) { PlaylistChoice(video, playlists, viewModel, state::close) }
    }
    DownloadSheets(
        isOpen = state.sheet == VideoMenuState.Sheet.Download,
        copies = copies,
        options = options,
        onSelect = { if (video != null) viewModel.startDownload(video, it) },
        onReload = { if (video != null) viewModel.loadDownloadOptions(video) },
        onRetry = viewModel::retryDownload,
        onRemove = viewModel::removeDownload,
        onDismiss = state::close,
    )
}

/** Whether the screens aren't covered by a video. */
val LocalIsInFront = compositionLocalOf { true }

@Composable
private fun Actions(
    video: Video,
    playlist: Playlist?,
    playlists: PlaylistsForVideo,
    copies: KeptCopies,
    viewModel: VideoMenuViewModel,
    state: VideoMenuState,
    onDismissed: (Video) -> Unit,
    extras: (@Composable ColumnScope.() -> Unit)?,
) {
    val context = LocalContext.current
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The duration would cover half of so small a picture.
            Thumbnail(video.copy(badge = null, isLive = false), Modifier.width(96.dp).aspectRatio(16f / 9), smoothShape(12.dp))
            Text(video.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
        }
        extras?.invoke(this)
        // Shorts have a way through them of their own.
        if (!video.isShorts) GlassGroup {
            val enqueue = LocalEnqueue.current
            ActionRow(ImageVector.vectorResource(R.drawable.ic_queue_play_next), stringResource(R.string.play_next)) {
                if (enqueue(video, true)) viewModel.tellQueued(isFirst = true)
                state.close()
            }
            ActionRow(ImageVector.vectorResource(R.drawable.ic_add_to_queue), stringResource(R.string.add_to_queue)) {
                if (enqueue(video, false)) viewModel.tellQueued(isFirst = false)
                state.close()
            }
        }
        GlassGroup {
            ActionRow(
                ImageVector.vectorResource(R.drawable.ic_watch_later),
                stringResource(if (playlists.hasIn(Playlist.WATCH_LATER)) R.string.remove_from_watch_later else R.string.watch_later),
            ) {
                viewModel.watchLater(video)
                state.close()
            }
            ActionRow(ImageVector.vectorResource(R.drawable.ic_playlist_add), stringResource(R.string.save_to_playlist)) {
                if (viewModel.checkAccount()) state.open(video, VideoMenuState.Sheet.Playlists) else state.close()
            }
            if (!video.isLive) {
                val download = copies.shown
                val text = when (download?.state) {
                    null -> stringResource(R.string.download)
                    DownloadState.Done -> stringResource(R.string.downloaded)
                    else -> stringResource(R.string.download_with_status, download.statusText())
                }
                ActionRow(ImageVector.vectorResource(R.drawable.ic_download), text) {
                    if (!copies.areAll) viewModel.loadDownloadOptions(video)
                    state.open(video, VideoMenuState.Sheet.Download)
                }
            }
            ActionRow(Icons.Default.Share, stringResource(R.string.share)) {
                context.share(video)
                state.close()
            }
            if (video.dismissal != null) {
                ActionRow(ImageVector.vectorResource(R.drawable.ic_not_interested), stringResource(R.string.not_interested)) {
                    viewModel.dismiss(video)
                    onDismissed(video)
                    state.close()
                }
            }
            // Only if it's the user's own: others can't be changed.
            if (playlist != null && playlist.id != Playlist.WATCH_LATER && playlists.hasIn(playlist.id)) {
                ActionRow(ImageVector.vectorResource(R.drawable.ic_remove), stringResource(R.string.remove_from_playlist)) {
                    viewModel.set(playlist.id, playlist.title, video, isIn = false)
                    state.close()
                }
            }
        }
    }
}

@Composable
fun ActionRow(icon: ImageVector, text: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(smoothShape(24.dp))
            .clickable(role = Role.Button, onClick = onClick.felt())
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null)
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

/** The account's playlists, those with the video ticked, and a way to make a new one. */
@Composable
private fun PlaylistChoice(video: Video, playlists: PlaylistsForVideo, viewModel: VideoMenuViewModel, onDone: () -> Unit) {
    var isNaming by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SheetHeading(stringResource(if (isNaming) R.string.new_playlist else R.string.save_to_playlist))
        if (isNaming) {
            NewPlaylist(
                onCreate = {
                    viewModel.create(it, video)
                    onDone()
                },
                onCancel = { isNaming = false },
            )
            return@Column
        }
        when (playlists) {
            PlaylistsForVideo.Loading -> Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularWavyProgressIndicator() }
            is PlaylistsForVideo.Failed -> Column(
                Modifier.fillMaxWidth().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(playlists.error.message(), textAlign = TextAlign.Center)
                RetryButton { viewModel.load(video) }
            }
            is PlaylistsForVideo.Ready -> GlassGroup {
                playlists.playlists.forEach { playlist ->
                    val isWatchLater = playlist.id == Playlist.WATCH_LATER
                    PlaylistRow(
                        title = if (isWatchLater) stringResource(R.string.watch_later) else playlist.title,
                        hasVideo = playlist.hasVideo,
                        onChange = { viewModel.set(playlist.id, playlist.title.takeUnless { isWatchLater }, video, it) },
                    )
                }
            }
        }
        if (playlists is PlaylistsForVideo.Ready) GlassGroup {
            ActionRow(Icons.Default.Add, stringResource(R.string.new_playlist)) { isNaming = true }
        }
    }
}

@Composable
private fun PlaylistRow(title: String, hasVideo: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(smoothShape(24.dp))
            .toggleable(hasVideo, role = Role.Checkbox, onValueChange = onChange.feltAsSwitch())
            .heightIn(min = 52.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
        Checkbox(hasVideo, onCheckedChange = null)
    }
}

@Composable
private fun ColumnScope.NewPlaylist(onCreate: (String) -> Unit, onCancel: () -> Unit) {
    val text = rememberTextFieldState()
    val focus = remember { FocusRequester() }
    val create = { if (text.text.isNotBlank()) onCreate(text.text.toString().trim()) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    OutlinedTextField(
        state = text,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).focusRequester(focus),
        label = { Text(stringResource(R.string.playlist_title)) },
        inputTransformation = InputTransformation.maxLength(MAX_TITLE),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        onKeyboardAction = { create() },
        lineLimits = TextFieldLineLimits.SingleLine,
        shape = smoothShape(20.dp),
    )
    Row(Modifier.align(Alignment.End).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onCancel.felt()) { Text(stringResource(R.string.cancel)) }
        Button(onClick = create.felt(Touch.Done), enabled = text.text.isNotBlank()) { Text(stringResource(R.string.create)) }
    }
}

@Composable
private fun ChangeMessages(
    snackbar: SnackbarHostState,
    messages: Flow<VideoMenuViewModel.Message>,
    onUndoDismissal: (videoId: String) -> Unit,
) {
    val resources = LocalResources.current
    LaunchedEffect(messages) {
        messages.collectLatest {
            when (it) {
                is VideoMenuViewModel.Message.InPlaylist -> {
                    val text = when (it.change) {
                        VideoMenuViewModel.Change.Added -> R.string.saved_to
                        VideoMenuViewModel.Change.Removed -> R.string.removed_from
                        VideoMenuViewModel.Change.AlreadyThere -> R.string.already_in
                    }
                    snackbar.showSnackbar(resources.getString(text, it.playlist ?: resources.getString(R.string.watch_later)))
                }
                is VideoMenuViewModel.Message.Queued ->
                    snackbar.showSnackbar(resources.getString(if (it.isFirst) R.string.plays_next else R.string.added_to_queue))
                VideoMenuViewModel.Message.DownloadStarted -> snackbar.showSnackbar(resources.getString(R.string.download_started))
                is VideoMenuViewModel.Message.Dismissed -> {
                    // Gone as soon as it's too late.
                    val result = withTimeoutOrNull(DismissedVideos.UNDO_MS) {
                        snackbar.showSnackbar(
                            message = resources.getString(R.string.dismissed),
                            actionLabel = resources.getString(R.string.undo),
                            duration = SnackbarDuration.Indefinite,
                        )
                    }
                    if (result == SnackbarResult.ActionPerformed) onUndoDismissal(it.videoId)
                }
            }
        }
    }
}

private const val MAX_TITLE = 100
