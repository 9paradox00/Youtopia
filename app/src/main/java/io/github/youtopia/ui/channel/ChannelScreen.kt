package io.github.youtopia.ui.channel

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.youtopia.R
import io.github.youtopia.data.Channel
import io.github.youtopia.data.Video
import io.github.youtopia.ui.common.Avatar
import io.github.youtopia.ui.common.BackButton
import io.github.youtopia.ui.common.CenteredMessage
import io.github.youtopia.ui.common.MarkMessages
import io.github.youtopia.ui.common.SubscribeButton
import io.github.youtopia.ui.common.UnsubscribeQuestion
import io.github.youtopia.ui.common.appViewModel
import io.github.youtopia.ui.common.rememberDeviceFling
import io.github.youtopia.ui.feed.Feed
import io.github.youtopia.ui.feed.FeedPager
import io.github.youtopia.ui.feed.FeedState
import io.github.youtopia.ui.glass.GlassIconButton
import io.github.youtopia.ui.glass.GlassPill
import io.github.youtopia.ui.glass.GlassScreen
import io.github.youtopia.ui.glass.GlassSnackbar
import io.github.youtopia.ui.glass.GlassSurface
import io.github.youtopia.ui.glass.GlassTopBar
import io.github.youtopia.ui.glass.StatusBarBlur
import io.github.youtopia.ui.glass.chosenColor
import io.github.youtopia.ui.glass.glassBarsPadding
import io.github.youtopia.ui.glass.glassContent
import io.github.youtopia.ui.glass.onChosenColor
import io.github.youtopia.ui.glass.rememberHidingBarState
import io.github.youtopia.ui.playlists.VideoMenus
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.touch.felt

/**
 * A channel with its videos, sorted into tabs as YouTube has them.
 *
 * @param videoId a video of the channel
 * @param isInFront whether no video covers it
 */
@Composable
fun ChannelScreen(
    channel: Channel,
    videoId: String,
    isInFront: Boolean,
    onBack: () -> Unit,
    onSearchClick: () -> Unit,
    onVideoClick: (Video) -> Unit,
    onShortsClick: (Video, FeedPager) -> Unit,
    onSignIn: (hasAccounts: Boolean) -> Unit,
    viewModel: ChannelViewModel = appViewModel { app, _ -> ChannelViewModel(channel, videoId, app.youTube, app.marks) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val isSubscribed by viewModel.isSubscribed.collectAsStateWithLifecycle()
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var order by rememberSaveable { mutableIntStateOf(0) }
    val tab = state.sections.getOrNull(selected)
    val isSorted = tab != null && tab === state.sorted
    // The first order is the one they're in anyway.
    val section = if (isSorted && order > 0) state.orders.getOrNull(order) ?: tab else tab
    LaunchedEffect(isSorted, order) { if (isSorted) viewModel.loadOrder(order) }
    val feed = section?.feed?.collectAsStateWithLifecycle()?.value ?: FeedState(status = state.status)
    // Each tab keeps its place.
    val savedTabs = rememberSaveableStateHolder()
    val tabs = rememberLazyListState()
    val bar = rememberHidingBarState()
    val snackbar = remember { SnackbarHostState() }
    var isUnsubscribing by rememberSaveable { mutableStateOf(false) }
    MarkMessages(snackbar, viewModel.problems, isEnabled = isInFront, onSignIn)

    GlassScreen {
        VideoMenus(onSignIn, snackbar = snackbar) {
            savedTabs.SaveableStateProvider(if (isSorted) "$selected $order" else "$selected") {
                Feed(
                    state = feed,
                    onVideoClick = { if (it.isShorts && section != null) onShortsClick(it, section.pager) else onVideoClick(it) },
                    onLoadMore = { section?.loadMore() },
                    onRetry = { section?.retry() ?: viewModel.load() },
                    modifier = Modifier.nestedScroll(bar.nestedScrollConnection).glassContent(),
                    contentPadding = glassBarsPadding(),
                    hasShortsInGrid = true,
                    header = {
                        ChannelHeader(channel, isSubscribed, onSubscribe = { if (it) viewModel.setSubscribed(true) else isUnsubscribing = true })
                        if (state.sections.size > 1) Tabs(state.sections, selected, tabs, onClick = { selected = it })
                        if (isSorted) Orders(state.orders, order, onClick = { order = it })
                    },
                ) {
                    CenteredMessage(stringResource(R.string.channel_empty))
                }
            }
            StatusBarBlur(Modifier.align(Alignment.TopCenter))
            GlassTopBar(title = null, Modifier.align(Alignment.TopCenter), bar, navigation = { BackButton(onBack) }) {
                GlassIconButton(Icons.Default.Search, stringResource(R.string.search_in_channel), onSearchClick)
            }
            SnackbarHost(
                snackbar,
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 8.dp),
            ) { GlassSnackbar(it) }
        }
        UnsubscribeQuestion(
            isUnsubscribing, channel.name,
            onConfirm = { viewModel.setSubscribed(false) },
            onDismiss = { isUnsubscribing = false },
        )
    }
}

@Composable
private fun ChannelHeader(channel: Channel, isSubscribed: Boolean, onSubscribe: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(channel.avatarUrl, contentDescription = null, size = 80.dp)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(channel.name, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            channel.subscribers?.let {
                Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            SubscribeButton(isSubscribed, onSubscribe, Modifier.padding(top = 4.dp))
        }
    }
}

/** What the videos are sorted by, on a single piece of glass. */
@Composable
private fun Orders(orders: List<ChannelSection>, selected: Int, onClick: (Int) -> Unit) = Row(
    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
) {
    val colors = MaterialTheme.colorScheme
    GlassSurface(shape = CircleShape) {
        Row(Modifier.selectableGroup().padding(4.dp)) {
            orders.forEachIndexed { index, order ->
                val isSelected = index == selected
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(if (isSelected) chosenColor.copy(alpha = 0.16f) else Color.Transparent)
                        .selectable(isSelected, role = Role.RadioButton, onClick = { onClick(index) }.felt(Touch.Choice))
                        .heightIn(min = 40.dp)
                        .padding(horizontal = 16.dp),
                    Alignment.Center,
                ) {
                    Text(
                        order.title.orEmpty(),
                        color = if (isSelected) colors.onSurface else colors.onSurfaceVariant,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun Tabs(sections: List<ChannelSection>, selected: Int, state: LazyListState, onClick: (Int) -> Unit) {
    LazyRow(
        Modifier.selectableGroup(),
        state,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        flingBehavior = rememberDeviceFling(),
    ) {
        itemsIndexed(sections) { index, section ->
            val colors = MaterialTheme.colorScheme
            val isSelected = index == selected
            GlassPill(
                onClick = { onClick(index) },
                Modifier.semantics {
                    role = Role.Tab
                    this.selected = isSelected
                },
                color = if (isSelected) chosenColor else null,
            ) {
                Text(
                    section.title ?: stringResource(R.string.videos),
                    color = if (isSelected) onChosenColor else colors.onSurface,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
            }
        }
    }
}
