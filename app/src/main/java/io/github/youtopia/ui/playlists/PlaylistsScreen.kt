package io.github.youtopia.ui.playlists

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.github.youtopia.R
import io.github.youtopia.data.Playlist
import io.github.youtopia.ui.common.BackButton
import io.github.youtopia.ui.common.CenteredMessage
import io.github.youtopia.ui.common.RetryButton
import io.github.youtopia.ui.common.appViewModel
import io.github.youtopia.ui.common.message
import io.github.youtopia.ui.common.rememberDeviceFling
import io.github.youtopia.ui.feed.RefreshStringBox
import io.github.youtopia.ui.glass.GlassCardSurface
import io.github.youtopia.ui.glass.GlassIconButton
import io.github.youtopia.ui.glass.GlassScreen
import io.github.youtopia.ui.glass.GlassSheet
import io.github.youtopia.ui.glass.GlassSnackbar
import io.github.youtopia.ui.glass.GlassTopBar
import io.github.youtopia.ui.glass.QuestionSheet
import io.github.youtopia.ui.glass.StatusBarBlur
import io.github.youtopia.ui.glass.glassBarsPadding
import io.github.youtopia.ui.glass.glassContent
import io.github.youtopia.ui.glass.rememberHidingBarState
import io.github.youtopia.ui.glass.smoothShape
import io.github.youtopia.ui.touch.felt
import io.github.youtopia.ui.video.SheetHeading
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest

/** The account's own playlists and those it has saved. */
@Composable
fun PlaylistsScreen(
    onBack: () -> Unit,
    onPlaylistClick: (Playlist) -> Unit,
    viewModel: PlaylistsViewModel = appViewModel { app, _ -> PlaylistsViewModel(app.accounts, app.youTube) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val grid = rememberLazyGridState()
    val bar = rememberHidingBarState()
    val padding = glassBarsPadding()
    val watchLater = stringResource(R.string.watch_later)
    var isNaming by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    LaunchedEffect(isNaming) { if (!isNaming) focus.clearFocus() }
    val snackbar = remember { SnackbarHostState() }
    Messages(snackbar, viewModel.messages)
    // Its name is still to be seen while the sheet goes away.
    var toRemove by remember { mutableStateOf<Playlist?>(null) }
    var isRemoving by remember { mutableStateOf(false) }
    // YouTube names it in the account's language rather than in the phone's.
    val playlists = remember(state.playlists, watchLater) {
        state.playlists.orEmpty().map { if (it.id == Playlist.WATCH_LATER) it.copy(title = watchLater) else it }
    }

    GlassScreen {
        Box(Modifier.nestedScroll(bar.nestedScrollConnection)) {
            RefreshStringBox(
                isRefreshing = state.isLoading && playlists.isNotEmpty(),
                onRefresh = viewModel::refresh,
                gridState = grid,
                contentPadding = padding,
            ) {
                if (playlists.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
                        val error = state.error
                        when {
                            state.isLoading -> CircularWavyProgressIndicator()
                            error != null -> CenteredMessage(error.message()) { RetryButton(error, viewModel::refresh) }
                            else -> CenteredMessage(stringResource(R.string.no_playlists)) {
                                Button({ isNaming = true }.felt()) { Text(stringResource(R.string.create)) }
                            }
                        }
                    }
                } else LazyVerticalGrid(
                    columns = GridCells.Adaptive(340.dp),
                    modifier = Modifier.fillMaxSize().glassContent(),
                    state = grid,
                    contentPadding = padding,
                    flingBehavior = rememberDeviceFling(),
                ) {
                    items(playlists, key = { it.id }) {
                        PlaylistRow(
                            playlist = it,
                            isMoving = it.id in state.moving,
                            onClick = { onPlaylistClick(it) },
                            onMove = { viewModel.move(it) },
                            onRemove = {
                                toRemove = it
                                isRemoving = true
                            },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        }
        StatusBarBlur(Modifier.align(Alignment.TopCenter))
        GlassTopBar(
            title = stringResource(R.string.playlists),
            modifier = Modifier.align(Alignment.TopCenter),
            state = bar,
            navigation = { BackButton(onBack) },
        ) {
            GlassIconButton(Icons.Default.Add, stringResource(R.string.new_playlist), { isNaming = true })
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 88.dp)) { GlassSnackbar(it) }
        QuestionSheet(
            visible = isRemoving,
            question = stringResource(R.string.remove_playlist_title, toRemove?.title.orEmpty()),
            confirm = stringResource(R.string.remove),
            onConfirm = { toRemove?.let(viewModel::remove) },
            onDismiss = { isRemoving = false },
            text = stringResource(if (toRemove?.isLocal == true) R.string.remove_local_playlist_text else R.string.remove_playlist_text),
        )
        GlassSheet(isNaming, onDismiss = { isNaming = false }, Modifier.imePadding()) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SheetHeading(stringResource(R.string.new_playlist))
                NewPlaylist(
                    onCreate = {
                        viewModel.create(it)
                        isNaming = false
                    },
                    onCancel = { isNaming = false },
                )
            }
        }
    }
}

@Composable
private fun Messages(snackbar: SnackbarHostState, messages: Flow<PlaylistsViewModel.Message>) {
    val resources = LocalResources.current
    LaunchedEffect(messages) {
        messages.collectLatest {
            when (it) {
                is PlaylistsViewModel.Message.Created -> snackbar.showSnackbar(resources.getString(R.string.playlist_created, it.title))
                is PlaylistsViewModel.Message.Removed -> snackbar.showSnackbar(resources.getString(R.string.playlist_removed, it.title))
                is PlaylistsViewModel.Message.NotCreated ->
                    snackbar.showSnackbar(it.problem.creationProblem(resources), duration = SnackbarDuration.Long)
                is PlaylistsViewModel.Message.NotRemoved ->
                    snackbar.showSnackbar(it.problem.removalProblem(resources), duration = SnackbarDuration.Long)
            }
        }
    }
}

@Composable
private fun PlaylistRow(
    playlist: Playlist,
    isMoving: Boolean,
    onClick: () -> Unit,
    onMove: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier,
) {
    GlassCardSurface(onClick, smoothShape(24.dp), modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp)) {
        Row(
            Modifier.padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.width(136.dp).aspectRatio(16f / 9).clip(smoothShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            ) {
                AsyncImage(playlist.thumbnailUrl, contentDescription = null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                Icon(
                    ImageVector.vectorResource(R.drawable.ic_playlist),
                    contentDescription = null,
                    Modifier.align(Alignment.BottomEnd).padding(8.dp).background(Color.Black.copy(alpha = 0.6f), CircleShape)
                        .padding(horizontal = 8.dp, vertical = 3.dp).size(16.dp),
                    tint = Color.White,
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(playlist.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                val note = if (playlist.isLocal) stringResource(R.string.playlist_local) else playlist.note
                note?.let {
                    Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, style = MaterialTheme.typography.bodySmall)
                }
                if (playlist.isLocal) FilledTonalButton(onMove.felt(), enabled = !isMoving) { Text(stringResource(R.string.move_to_youtube)) }
            }
            if (playlist.isRemovable) IconButton(onRemove.felt(), enabled = !isMoving) {
                Icon(Icons.Default.Delete, stringResource(R.string.remove_playlist), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
