package io.github.smarttubemobile.ui.playlists

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.Playlist
import io.github.smarttubemobile.ui.common.BackButton
import io.github.smarttubemobile.ui.common.CenteredMessage
import io.github.smarttubemobile.ui.common.RetryButton
import io.github.smarttubemobile.ui.common.appViewModel
import io.github.smarttubemobile.ui.common.message
import io.github.smarttubemobile.ui.common.rememberDeviceFling
import io.github.smarttubemobile.ui.feed.RefreshStringBox
import io.github.smarttubemobile.ui.glass.GlassCardSurface
import io.github.smarttubemobile.ui.glass.GlassScreen
import io.github.smarttubemobile.ui.glass.GlassTopBar
import io.github.smarttubemobile.ui.glass.StatusBarBlur
import io.github.smarttubemobile.ui.glass.glassBarsPadding
import io.github.smarttubemobile.ui.glass.glassContent
import io.github.smarttubemobile.ui.glass.rememberHidingBarState
import io.github.smarttubemobile.ui.glass.smoothShape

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
                            error != null -> CenteredMessage(error.message()) { RetryButton(viewModel::refresh) }
                            else -> CenteredMessage(stringResource(R.string.no_playlists))
                        }
                    }
                } else LazyVerticalGrid(
                    columns = GridCells.Adaptive(340.dp),
                    modifier = Modifier.fillMaxSize().glassContent(),
                    state = grid,
                    contentPadding = padding,
                    flingBehavior = rememberDeviceFling(),
                ) {
                    items(playlists, key = { it.id }) { PlaylistRow(it, { onPlaylistClick(it) }, Modifier.animateItem()) }
                }
            }
        }
        StatusBarBlur(Modifier.align(Alignment.TopCenter))
        GlassTopBar(
            title = stringResource(R.string.playlists),
            modifier = Modifier.align(Alignment.TopCenter),
            state = bar,
            navigation = { BackButton(onBack) },
        )
    }
}

@Composable
private fun PlaylistRow(playlist: Playlist, onClick: () -> Unit, modifier: Modifier) {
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
                playlist.note?.let {
                    Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
