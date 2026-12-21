package io.github.smarttubemobile.ui.playlists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.Playlist
import io.github.smarttubemobile.data.Video
import io.github.smarttubemobile.ui.common.BackButton
import io.github.smarttubemobile.ui.common.CenteredMessage
import io.github.smarttubemobile.ui.common.appViewModel
import io.github.smarttubemobile.ui.feed.Feed
import io.github.smarttubemobile.ui.feed.FeedPager
import io.github.smarttubemobile.ui.feed.FeedStatus
import io.github.smarttubemobile.ui.feed.RefreshStringBox
import io.github.smarttubemobile.ui.feed.videos
import io.github.smarttubemobile.ui.glass.GlassPill
import io.github.smarttubemobile.ui.glass.GlassScreen
import io.github.smarttubemobile.ui.glass.GlassTopBar
import io.github.smarttubemobile.ui.glass.StatusBarBlur
import io.github.smarttubemobile.ui.glass.glassBarsPadding
import io.github.smarttubemobile.ui.glass.glassContent
import io.github.smarttubemobile.ui.glass.rememberHidingBarState
import io.github.smarttubemobile.ui.playlists.VideoMenus

/**
 * The videos of a playlist, played in a row from any of them on.
 *
 * @param onVideoClick also gets what the rest of the playlist comes from
 */
@Composable
fun PlaylistScreen(
    playlist: Playlist,
    onBack: () -> Unit,
    onVideoClick: (Video, FeedPager) -> Unit,
    onSignIn: (hasAccounts: Boolean) -> Unit,
    viewModel: PlaylistViewModel = appViewModel { app, _ -> PlaylistViewModel(playlist, app.youTube, app.marks) },
) {
    val feed by viewModel.feed.collectAsStateWithLifecycle()
    val first = feed.videos().firstOrNull()
    val grid = rememberLazyGridState()
    val bar = rememberHidingBarState()
    val padding = glassBarsPadding()

    GlassScreen {
        VideoMenus(onSignIn, playlist = playlist) {
            Box(Modifier.nestedScroll(bar.nestedScrollConnection)) {
                RefreshStringBox(
                    isRefreshing = feed.status == FeedStatus.Loading && feed.sections.isNotEmpty(),
                    onRefresh = viewModel.pager::refresh,
                    gridState = grid,
                    contentPadding = padding,
                ) {
                    Feed(
                        state = feed,
                        onVideoClick = { onVideoClick(it, viewModel.pager) },
                        onLoadMore = viewModel.pager::loadMore,
                        onRetry = viewModel.pager::retry,
                        modifier = Modifier.glassContent(),
                        gridState = grid,
                        contentPadding = padding,
                        hasRows = true,
                        header = if (first == null) null else {
                            { Header(playlist, onPlay = { onVideoClick(first, viewModel.pager) }) }
                        },
                    ) {
                        CenteredMessage(stringResource(R.string.playlist_empty))
                    }
                }
            }
            StatusBarBlur(Modifier.align(Alignment.TopCenter))
            GlassTopBar(
                title = playlist.title,
                modifier = Modifier.align(Alignment.TopCenter),
                state = bar,
                navigation = { BackButton(onBack) },
            )
        }
    }
}

@Composable
private fun Header(playlist: Playlist, onPlay: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            playlist.note.orEmpty(),
            Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        GlassPill(onPlay, color = MaterialTheme.colorScheme.primary) {
            val color = MaterialTheme.colorScheme.onPrimary
            Icon(Icons.Default.PlayArrow, contentDescription = null, Modifier.size(20.dp), color)
            Text(stringResource(R.string.play_all), color = color, style = MaterialTheme.typography.labelLarge)
        }
    }
}
