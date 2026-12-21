package io.github.smarttubemobile.ui.feed

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.smarttubemobile.data.Video
import io.github.smarttubemobile.ui.common.CenteredMessage
import io.github.smarttubemobile.ui.common.RetryButton
import io.github.smarttubemobile.ui.common.message
import io.github.smarttubemobile.ui.common.rememberDeviceFling
import io.github.smarttubemobile.ui.common.windowRoom
import io.github.smarttubemobile.ui.glass.GlassSurface
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter

/**
 * Videos one under another, or in several columns where there's room, with Shorts in rows of their own. Asks for more
 * as the end comes near.
 *
 * @param hasShortsInGrid whether Shorts are the feed itself rather than a row in it
 * @param header scrolls along, on top of the videos or of what's there instead of them
 * @param empty shown if there turn out to be no videos at all
 */
@Composable
fun Feed(
    state: FeedState,
    onVideoClick: (Video) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    gridState: LazyGridState = rememberLazyGridState(),
    contentPadding: PaddingValues = PaddingValues(),
    hasShortsInGrid: Boolean = false,
    header: (@Composable () -> Unit)? = null,
    empty: @Composable () -> Unit,
) {
    // Otherwise the grid would stay at the index it's at, whatever video is there now.
    var shownGeneration by rememberSaveable { mutableIntStateOf(state.generation) }
    LaunchedEffect(state.generation) {
        if (shownGeneration != state.generation) {
            shownGeneration = state.generation
            gridState.scrollToItem(0)
        }
    }

    val status = state.status
    if (state.sections.isEmpty()) {
        Column(modifier.fillMaxSize().padding(contentPadding)) {
            header?.invoke()
            Box(Modifier.fillMaxWidth().weight(1f), Alignment.Center) {
                when (status) {
                    FeedStatus.Idle -> {}
                    FeedStatus.Loading, FeedStatus.LoadingMore -> CircularWavyProgressIndicator()
                    is FeedStatus.Failed -> CenteredMessage(status.error.message()) { RetryButton(onRetry) }
                    FeedStatus.HasMore, FeedStatus.End -> empty()
                }
            }
        }
        return
    }

    // The status changes with every page, so a page too short to scroll is followed by the next one.
    LaunchedEffect(gridState, status) {
        if (status != FeedStatus.HasMore) return@LaunchedEffect
        snapshotFlow {
            val layout = gridState.layoutInfo
            val last = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            layout.totalItemsCount > 0 && last >= layout.totalItemsCount - LOAD_MORE_AHEAD
        }.distinctUntilChanged().filter { it }.collect { onLoadMore() }
    }

    val room = windowRoom()
    // Cards beside each other are as far apart as those one under another.
    val inset = if (room.isWide) 6.dp else 12.dp
    val direction = LocalLayoutDirection.current
    val padding = if (!room.isWide) contentPadding else PaddingValues(
        start = contentPadding.calculateStartPadding(direction) + 6.dp,
        top = contentPadding.calculateTopPadding(),
        end = contentPadding.calculateEndPadding(direction) + 6.dp,
        bottom = contentPadding.calculateBottomPadding(),
    )
    val fling = rememberDeviceFling()
    val isShortsGrid = hasShortsInGrid && state.sections.all { it.isShorts }
    LazyVerticalGrid(
        // In a low window a wide card wouldn't fit into the height.
        columns = GridCells.Adaptive(
            minSize = when {
                isShortsGrid -> 160.dp
                room.isLow && room.isWide -> 240.dp
                else -> 320.dp
            },
        ),
        modifier = modifier.fillMaxSize(),
        state = gridState,
        contentPadding = padding,
        flingBehavior = fling,
    ) {
        if (header != null) fullWidthItem("header") { Column { header() } }
        if (status is FeedStatus.Failed && !status.isMore) fullWidthItem("error") { ErrorRow(status, onRetry) }

        state.sections.forEachIndexed { index, section ->
            if (section.title != null) {
                fullWidthItem("title $index") {
                    Text(
                        text = section.title,
                        modifier = Modifier.padding(start = inset + 12.dp, end = inset + 12.dp, top = 16.dp, bottom = 6.dp),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                }
            }
            if (isShortsGrid) {
                items(section.videos, key = { "video ${it.id}" }, contentType = { "shorts" }) {
                    ShortsCard(it, onClick = { onVideoClick(it) }, Modifier.fillMaxWidth().padding(6.dp))
                }
            } else if (section.isShorts) {
                fullWidthItem("shorts $index") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = inset, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        flingBehavior = fling,
                    ) {
                        items(section.videos, key = { it.id }) { ShortsCard(it, onClick = { onVideoClick(it) }) }
                    }
                }
            } else {
                items(section.videos, key = { "video ${it.id}" }, contentType = { "video" }) {
                    VideoCard(it, onClick = { onVideoClick(it) }, isInRow = room.isWide)
                }
            }
        }

        if (status is FeedStatus.Failed && status.isMore) fullWidthItem("more error") { ErrorRow(status, onRetry) }
        if (status == FeedStatus.LoadingMore) {
            fullWidthItem("loading more") {
                Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularWavyProgressIndicator() }
            }
        }
    }
}

@Composable
private fun ErrorRow(failure: FeedStatus.Failed, onRetry: () -> Unit) {
    GlassSurface(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(failure.error.message(), textAlign = TextAlign.Center)
            RetryButton(onRetry)
        }
    }
}

private fun LazyGridScope.fullWidthItem(key: String, content: @Composable () -> Unit) =
    item(key = key, span = { GridItemSpan(maxLineSpan) }, contentType = key.substringBefore(' ')) { content() }

private const val LOAD_MORE_AHEAD = 6
