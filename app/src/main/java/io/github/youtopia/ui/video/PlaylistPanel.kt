package io.github.youtopia.ui.video

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.youtopia.R
import io.github.youtopia.data.Video
import io.github.youtopia.ui.common.RetryButton
import io.github.youtopia.ui.common.message
import io.github.youtopia.ui.common.rememberDeviceFling
import io.github.youtopia.ui.feed.FeedStatus
import io.github.youtopia.ui.feed.VideoRow
import io.github.youtopia.ui.feed.videos
import io.github.youtopia.ui.glass.GlassSurface
import io.github.youtopia.ui.touch.felt
import kotlinx.coroutines.flow.first

/** What playlist is being gone through, what comes next, and the way to the others. @param isNext whether it goes on right after the video */
@Composable
fun PlaylistCard(list: PlayingList, video: Video, isNext: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val state by list.pager.state.collectAsStateWithLifecycle()
    val videos = state.videos()
    val index = videos.indexOfFirst { it.id == video.id }
    GlassSurface(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = stringResource(R.string.open_playlist), role = Role.Button, onClick = onClick.felt())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(ImageVector.vectorResource(R.drawable.ic_playlist), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(list.playlist.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                val place = when {
                    index < 0 -> null
                    state.status == FeedStatus.End -> stringResource(R.string.video_of, index + 1, videos.size)
                    // How many there are isn't known until all are loaded.
                    else -> stringResource(R.string.video_number, index + 1)
                }
                val next = videos.getOrNull(index + 1)?.takeIf { index >= 0 && isNext }?.let { stringResource(R.string.up_next, it.title) }
                // Neither while a queued video is being played.
                val about = listOfNotNull(place, next)
                if (about.isNotEmpty()) Text(
                    about.joinToString(" • "),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

/** The videos of the playlist being played, over what's under the player. */
@Composable
fun PlaylistPanel(
    visible: Boolean,
    list: PlayingList?,
    video: Video,
    handlesBack: Boolean,
    onVideoClick: (Video) -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(enabled = visible && list != null && handlesBack, onBack = onDismiss)
    InfoPanel(visible && list != null, title = list?.playlist?.title.orEmpty(), onBack = null, onDismiss) {
        if (list == null) return@InfoPanel
        val state by list.pager.state.collectAsStateWithLifecycle()
        val videos = state.videos()
        val listState = rememberLazyListState(videos.indexOfFirst { it.id == video.id }.coerceAtLeast(0))
        LaunchedEffect(list, listState, state.status) {
            if (state.status != FeedStatus.HasMore) return@LaunchedEffect
            snapshotFlow {
                val layout = listState.layoutInfo
                layout.totalItemsCount > 0 && (layout.visibleItemsInfo.lastOrNull()?.index ?: 0) >= layout.totalItemsCount - LOAD_MORE_AHEAD
            }.first { it }
            list.pager.loadMore()
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            listState,
            contentPadding = PaddingValues(bottom = 12.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
            flingBehavior = rememberDeviceFling(),
        ) {
            items(videos, key = { it.id }) { VideoRow(it, onClick = { onVideoClick(it) }, isOpen = it.id == video.id) }
            when (val status = state.status) {
                FeedStatus.LoadingMore -> item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularWavyProgressIndicator() }
                }
                is FeedStatus.Failed -> item {
                    Column(
                        Modifier.fillMaxWidth().padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(status.error.message(), textAlign = TextAlign.Center)
                        RetryButton(status.error, list.pager::retry)
                    }
                }
                else -> {}
            }
        }
    }
}

private const val LOAD_MORE_AHEAD = 6
