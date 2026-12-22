package io.github.youtopia.ui.subscriptions

import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.youtopia.R
import io.github.youtopia.data.Channel
import io.github.youtopia.data.SubscribedChannel
import io.github.youtopia.data.Video
import io.github.youtopia.ui.common.Avatar
import io.github.youtopia.ui.common.CenteredMessage
import io.github.youtopia.ui.common.RetryButton
import io.github.youtopia.ui.common.rememberDeviceFling
import io.github.youtopia.ui.common.windowRoom
import io.github.youtopia.ui.feed.Feed
import io.github.youtopia.ui.feed.FeedStatus
import io.github.youtopia.ui.feed.RefreshStringBox
import io.github.youtopia.ui.glass.GlassPill
import io.github.youtopia.ui.glass.glassContent
import io.github.youtopia.ui.glass.smoothShape
import io.github.youtopia.ui.history.HistoryRow
import io.github.youtopia.ui.history.KeepHistoryFresh
import io.github.youtopia.ui.home.AccountFeedViewModel
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.touch.felt

/**
 * Videos of the channels the account is subscribed to, under a row of these channels and one of what's been watched last.
 * A tap on a channel leaves only its videos.
 *
 * @param history null if it isn't kept
 * @param channelGridState for the videos of a single channel, so that those of all of them keep their place meanwhile
 */
@Composable
fun SubscriptionsFeed(
    viewModel: AccountFeedViewModel,
    channels: SubscribedChannelsViewModel,
    history: AccountFeedViewModel?,
    gridState: LazyGridState,
    channelGridState: LazyGridState,
    contentPadding: PaddingValues,
    onVideoClick: (Video) -> Unit,
    onChannelClick: (Channel, videoId: String) -> Unit,
    onHistoryClick: () -> Unit,
    onSignInClick: () -> Unit,
) {
    val state by channels.state.collectAsStateWithLifecycle()
    val isGuest by viewModel.isGuest.collectAsStateWithLifecycle()
    val all by viewModel.feed.collectAsStateWithLifecycle()
    val ofChannel by channels.pager.state.collectAsStateWithLifecycle()
    val selected = state.selected
    val feed = if (selected == null) all else ofChannel
    val grid = if (selected == null) gridState else channelGridState
    val row = rememberLazyListState()
    val watched = history?.feed?.collectAsStateWithLifecycle()?.value
    val historyRow = rememberLazyListState()
    if (history != null) KeepHistoryFresh(history)
    // What's instead of the videos doesn't scroll, and would be pushed out of a low window.
    val hasRoomForHistory = feed.sections.isNotEmpty() || !windowRoom().isLow

    val context = LocalContext.current
    val openChannel by rememberUpdatedState(onChannelClick)
    LaunchedEffect(channels) {
        channels.found.collect {
            if (it != null) openChannel(it.first, it.second)
            else Toast.makeText(context, R.string.channel_not_found, Toast.LENGTH_LONG).show()
        }
    }

    RefreshStringBox(
        isRefreshing = feed.status == FeedStatus.Loading && feed.sections.isNotEmpty(),
        onRefresh = {
            if (selected == null) {
                viewModel.refresh()
                history?.refresh()
                channels.load()
            } else {
                channels.pager.refresh()
            }
        },
        gridState = grid,
        contentPadding = contentPadding,
    ) {
        // Each of the two has a grid of its own.
        key(selected == null) {
            Feed(
                state = feed,
                onVideoClick = onVideoClick,
                onLoadMore = { if (selected == null) viewModel.loadMore() else channels.pager.loadMore() },
                onRetry = {
                    if (selected == null) {
                        viewModel.retry()
                        if (state.channels.isNullOrEmpty()) channels.load()
                    } else {
                        channels.pager.retry()
                    }
                },
                modifier = Modifier.glassContent(),
                gridState = grid,
                contentPadding = contentPadding,
                header = if (isGuest) null else {
                    {
                        ChannelRow(
                            state.channels, selected, row,
                            onClick = { channel -> channels.select(channel.takeIf { it.key != selected?.key }) },
                        )
                        if (selected != null) ChannelActions(
                            isOpening = state.isOpening,
                            canOpen = feed.sections.isNotEmpty(),
                            onShowAll = { channels.select(null) },
                            onOpen = channels::open,
                        ) else if (watched != null && hasRoomForHistory) HistoryRow(watched, historyRow, onVideoClick, onHistoryClick)
                    }
                },
            ) {
                when {
                    isGuest -> GuestHint(onSignInClick)
                    selected != null -> CenteredMessage(stringResource(R.string.channel_empty))
                    else -> CenteredMessage(stringResource(R.string.feed_empty)) { RetryButton(viewModel::refresh) }
                }
            }
        }
    }
}

/** @param channels null while they're loading: their place is kept, or the videos would jump */
@Composable
private fun ChannelRow(
    channels: List<SubscribedChannel>?,
    selected: SubscribedChannel?,
    state: LazyListState,
    onClick: (SubscribedChannel) -> Unit,
) {
    if (channels?.isEmpty() == true) return
    LaunchedEffect(selected?.key) {
        // One at the edge is shown whole.
        val layout = state.layoutInfo
        val item = layout.visibleItemsInfo.find { it.key == selected?.key } ?: return@LaunchedEffect
        val before = item.offset - layout.viewportStartOffset - layout.beforeContentPadding
        val after = item.offset + item.size - (layout.viewportEndOffset - layout.afterContentPadding)
        if (before < 0) state.animateScrollBy(before.toFloat()) else if (after > 0) state.animateScrollBy(after.toFloat())
    }
    LazyRow(
        Modifier.fillMaxWidth().selectableGroup(),
        state,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        flingBehavior = rememberDeviceFling(),
        userScrollEnabled = channels != null,
    ) {
        if (channels == null) {
            items(PLACEHOLDERS) { ChannelItem(null, isSelected = false, isDimmed = false, onClick = {}) }
        } else {
            items(channels, key = { it.key }) {
                val isSelected = it.key == selected?.key
                ChannelItem(it, isSelected, isDimmed = selected != null && !isSelected, onClick = { onClick(it) }, Modifier.animateItem())
            }
        }
    }
}

/** @param channel null for one that's loading */
@Composable
private fun ChannelItem(
    channel: SubscribedChannel?,
    isSelected: Boolean,
    isDimmed: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val alpha by animateFloatAsState(if (isDimmed) 0.45f else 1f)
    val newText = stringResource(R.string.has_new_videos)
    Column(
        modifier
            .width(76.dp)
            .clip(smoothShape(20.dp))
            .selectable(isSelected, enabled = channel != null, role = Role.Tab, onClick = onClick.felt(Touch.Choice))
            .semantics { if (channel?.hasNew == true) stateDescription = newText }
            .graphicsLayer { this.alpha = alpha }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val hasRing = channel != null && (isSelected || channel.hasNew)
        Box(
            Modifier
                .size(64.dp)
                .then(if (hasRing) Modifier.border(2.dp, if (isSelected) colors.onSurface else colors.primary, CircleShape) else Modifier)
                .padding(5.dp)
                .clip(CircleShape)
                .background(colors.onSurface.copy(alpha = 0.1f)),
        ) {
            if (channel != null) Avatar(channel.avatarUrl, contentDescription = null, size = 54.dp)
        }
        Text(
            channel?.name.orEmpty(),
            Modifier.padding(horizontal = 4.dp),
            color = if (isSelected || channel?.hasNew == true) colors.onSurface else colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
private fun ChannelActions(isOpening: Boolean, canOpen: Boolean, onShowAll: () -> Unit, onOpen: () -> Unit) = Row(
    Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    GlassPill(onShowAll) { Text(stringResource(R.string.all_subscriptions), style = MaterialTheme.typography.labelLarge, maxLines = 1) }
    // It's found through its videos.
    if (canOpen) GlassPill(onOpen) {
        Text(stringResource(R.string.to_channel), style = MaterialTheme.typography.labelLarge, maxLines = 1)
        if (isOpening) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
    }
}

private const val PLACEHOLDERS = 12

@Composable
private fun GuestHint(onSignInClick: () -> Unit) =
    CenteredMessage(stringResource(R.string.guest_hint), title = stringResource(R.string.not_signed_in)) {
        Button(onSignInClick.felt()) { Text(stringResource(R.string.sign_in_action)) }
    }
