package io.github.smarttubemobile.ui.feed

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.Video

/**
 * Videos one under another, or in several columns where there's room, with Shorts in a row of their own.
 *
 * @param empty shown if there turn out to be no videos
 */
@Composable
fun Feed(
    state: FeedState,
    onVideoClick: (Video) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    gridState: LazyGridState = rememberLazyGridState(),
    empty: @Composable () -> Unit,
) {
    // Otherwise the grid would stay at the video it's at, wherever that one is now.
    var shownGeneration by rememberSaveable { mutableIntStateOf(state.generation) }
    SideEffect {
        if (shownGeneration != state.generation) {
            shownGeneration = state.generation
            gridState.requestScrollToItem(0)
        }
    }

    val status = state.status
    if (state.sections.isEmpty()) {
        when (status) {
            FeedStatus.Initial -> {}
            FeedStatus.Loading, FeedStatus.LoadingMore ->
                Box(modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            is FeedStatus.Error ->
                FeedMessage(errorText(status), modifier = modifier) { RetryButton(onRetry) }
            FeedStatus.HasMore, FeedStatus.End -> Box(modifier.fillMaxSize()) { empty() }
        }
        return
    }

    val isNearEnd by remember(gridState) {
        derivedStateOf {
            val layout = gridState.layoutInfo
            val last = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            layout.totalItemsCount > 0 && last >= layout.totalItemsCount - LOAD_MORE_AHEAD
        }
    }
    // Status changes on every page, so a page too short to scroll is followed by the next one.
    LaunchedEffect(isNearEnd, status) {
        if (isNearEnd && status == FeedStatus.HasMore) onLoadMore()
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 320.dp),
        modifier = modifier.fillMaxSize(),
        state = gridState,
        contentPadding = PaddingValues(bottom = 16.dp),
    ) {
        if (status is FeedStatus.Error && !status.isMore) fullWidthItem("error") { ErrorRow(status, onRetry) }

        state.sections.forEachIndexed { index, section ->
            if (section.title != null) {
                fullWidthItem("title $index") {
                    Text(
                        text = section.title,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
            }
            if (section.isShorts) {
                fullWidthItem("shorts $index") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(section.videos, key = { it.id }) { ShortsCard(it, onClick = { onVideoClick(it) }) }
                    }
                }
            } else {
                items(section.videos, key = { "video ${it.id}" }, contentType = { "video" }) {
                    VideoCard(it, onClick = { onVideoClick(it) })
                }
            }
        }

        if (status is FeedStatus.Error && status.isMore) fullWidthItem("more error") { ErrorRow(status, onRetry) }
        if (status == FeedStatus.LoadingMore) {
            fullWidthItem("loading more") {
                Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularProgressIndicator() }
            }
        }
    }
}

/** A text with a button in the middle of the screen. */
@Composable
fun FeedMessage(
    text: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    actions: @Composable ColumnScope.() -> Unit = {},
) {
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        if (title != null) {
            Text(title, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge)
        }
        Text(
            text = text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge,
        )
        actions()
    }
}

@Composable
fun RetryButton(onClick: () -> Unit) = Button(onClick) { Text(stringResource(R.string.retry)) }

@Composable
private fun ErrorRow(error: FeedStatus.Error, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(errorText(error), textAlign = TextAlign.Center)
        RetryButton(onRetry)
    }
}

@Composable
private fun errorText(error: FeedStatus.Error) =
    stringResource(if (error.isNetwork) R.string.feed_network_error else R.string.feed_error)

private fun LazyGridScope.fullWidthItem(
    key: String,
    content: @Composable () -> Unit,
) = item(key = key, span = { GridItemSpan(maxLineSpan) }, contentType = key.substringBefore(' ')) { content() }

private const val LOAD_MORE_AHEAD = 6
