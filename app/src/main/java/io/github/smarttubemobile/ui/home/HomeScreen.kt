package io.github.smarttubemobile.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.Video
import io.github.smarttubemobile.ui.account.AccountViewModel
import io.github.smarttubemobile.ui.common.Avatar
import io.github.smarttubemobile.ui.common.CenteredMessage
import io.github.smarttubemobile.ui.common.RetryButton
import io.github.smarttubemobile.ui.common.appViewModel
import io.github.smarttubemobile.ui.common.windowRoom
import io.github.smarttubemobile.ui.downloads.DownloadList
import io.github.smarttubemobile.ui.downloads.DownloadedSheet
import io.github.smarttubemobile.ui.downloads.DownloadsViewModel
import io.github.smarttubemobile.ui.feed.Feed
import io.github.smarttubemobile.ui.feed.FeedPager
import io.github.smarttubemobile.ui.feed.FeedStatus
import io.github.smarttubemobile.ui.glass.GlassBarHeight
import io.github.smarttubemobile.ui.glass.GlassButtonSurface
import io.github.smarttubemobile.ui.glass.GlassIconButton
import io.github.smarttubemobile.ui.glass.GlassNavigationBar
import io.github.smarttubemobile.ui.glass.GlassNavigationItem
import io.github.smarttubemobile.ui.glass.GlassScreen
import io.github.smarttubemobile.ui.glass.GlassTopBar
import io.github.smarttubemobile.ui.glass.NavigationPlace
import io.github.smarttubemobile.ui.glass.StatusBarBlur
import io.github.smarttubemobile.ui.glass.glassBarsPadding
import io.github.smarttubemobile.ui.glass.glassContent
import io.github.smarttubemobile.ui.glass.rememberHidingBarState
import kotlinx.coroutines.launch

private enum class Tab(val title: Int) {
    Home(R.string.home), Shorts(R.string.shorts), Subscriptions(R.string.subscriptions), Downloads(R.string.downloads)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onVideoClick: (Video) -> Unit,
    onShortsClick: (Video, FeedPager) -> Unit,
    onSearchClick: () -> Unit,
    onAccountClick: () -> Unit,
    onSignInClick: () -> Unit,
    accountViewModel: AccountViewModel = appViewModel { app, _ -> AccountViewModel(app.accounts, app.settings) },
) {
    val accounts by accountViewModel.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    // Here rather than in the tabs, so that each keeps its place.
    val grids = Tab.entries.associateWith { rememberLazyGridState() }
    val savedTabs = rememberSaveableStateHolder()
    val scope = rememberCoroutineScope()
    // With accounts there already it's enough to select one.
    val onGuestSignIn = if (accounts?.accounts.isNullOrEmpty()) onSignInClick else onAccountClick

    val topBar = rememberHidingBarState()
    val navigation = if (windowRoom().isWide) NavigationPlace.Side else NavigationPlace.Bottom
    val padding = glassBarsPadding(navigation)
    val downloads = appViewModel { app, _ -> DownloadsViewModel(app.downloads) }
    val downloaded by downloads.downloads.collectAsStateWithLifecycle()
    var managedId by rememberSaveable { mutableStateOf<String?>(null) }
    var isManaging by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = tab != Tab.Home) { tab = Tab.Home }

    fun onTabClick(clicked: Tab) {
        topBar.show()
        if (tab == clicked) scope.launch { grids.getValue(tab).animateScrollToItem(0) } else tab = clicked
    }

    GlassScreen {
        Box(Modifier.fillMaxSize().nestedScroll(topBar.nestedScrollConnection)) {
            savedTabs.SaveableStateProvider(tab) {
                if (tab == Tab.Downloads) DownloadList(
                    downloads = downloaded,
                    onClick = { onVideoClick(it.video) },
                    onMore = {
                        managedId = it.video.id
                        isManaging = true
                    },
                    contentPadding = padding,
                    gridState = grids.getValue(tab),
                    modifier = Modifier.glassContent(),
                ) else AccountFeed(
                    viewModel = when (tab) {
                        Tab.Home -> appViewModel("home") { app, _ -> AccountFeedViewModel(app.accounts, source = app.youTube::home) }
                        Tab.Shorts -> appViewModel("shorts") { app, _ ->
                            AccountFeedViewModel(app.accounts, isForShorts = true, app.youTube::shorts)
                        }
                        else -> appViewModel("subscriptions") { app, _ ->
                            AccountFeedViewModel(app.accounts, source = app.youTube::subscriptions)
                        }
                    },
                    gridState = grids.getValue(tab),
                    contentPadding = padding,
                    isForShorts = tab == Tab.Shorts,
                    onVideoClick = { video, feed -> if (tab == Tab.Shorts) onShortsClick(video, feed) else onVideoClick(video) },
                    onSignInClick = onGuestSignIn,
                )
            }
        }
        StatusBarBlur(Modifier.align(Alignment.TopCenter))
        GlassTopBar(
            title = stringResource(tab.title),
            modifier = Modifier.align(Alignment.TopCenter),
            state = topBar,
        ) {
            GlassIconButton(Icons.Default.Search, stringResource(R.string.search), onSearchClick)
            GlassButtonSurface(onAccountClick, Modifier.size(GlassBarHeight)) {
                Avatar(accounts?.selected?.avatarUrl, stringResource(R.string.account), size = 36.dp)
            }
        }
        GlassNavigationBar(
            items = listOf(
                GlassNavigationItem(stringResource(R.string.home), Icons.Default.Home) { onTabClick(Tab.Home) },
                GlassNavigationItem(stringResource(R.string.shorts), ImageVector.vectorResource(R.drawable.ic_shorts)) {
                    onTabClick(Tab.Shorts)
                },
                GlassNavigationItem(stringResource(R.string.subscriptions), ImageVector.vectorResource(R.drawable.ic_subscriptions)) {
                    onTabClick(Tab.Subscriptions)
                },
                GlassNavigationItem(stringResource(R.string.downloads), ImageVector.vectorResource(R.drawable.ic_download)) {
                    onTabClick(Tab.Downloads)
                },
            ),
            selected = tab.ordinal,
            place = navigation,
            modifier = Modifier.align(
                if (navigation == NavigationPlace.Side) Alignment.CenterStart else Alignment.BottomCenter,
            ),
        )
        DownloadedSheet(
            visible = isManaging,
            download = downloaded?.find { it.video.id == managedId },
            onRetry = downloads::retry,
            onRemove = downloads::remove,
            onDismiss = { isManaging = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountFeed(
    viewModel: AccountFeedViewModel,
    gridState: LazyGridState,
    contentPadding: PaddingValues,
    isForShorts: Boolean,
    onVideoClick: (Video, FeedPager) -> Unit,
    onSignInClick: () -> Unit,
) {
    val feed by viewModel.feed.collectAsStateWithLifecycle()
    val isGuest by viewModel.isGuest.collectAsStateWithLifecycle()

    val isRefreshing = feed.status == FeedStatus.Loading && feed.sections.isNotEmpty()
    val refresh = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = viewModel::refresh,
        modifier = Modifier.fillMaxSize(),
        state = refresh,
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = refresh,
                isRefreshing = isRefreshing,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = contentPadding.calculateTopPadding()),
            )
        },
    ) {
        Feed(
            state = feed,
            onVideoClick = { onVideoClick(it, viewModel.pager) },
            onLoadMore = viewModel::loadMore,
            onRetry = viewModel::retry,
            modifier = Modifier.glassContent(),
            gridState = gridState,
            contentPadding = contentPadding,
            hasShortsInGrid = isForShorts,
        ) {
            // Shorts are there without an account as well.
            if (isGuest && !isForShorts) {
                CenteredMessage(stringResource(R.string.guest_hint), title = stringResource(R.string.not_signed_in)) {
                    Button(onSignInClick) { Text(stringResource(R.string.sign_in_action)) }
                }
            } else {
                CenteredMessage(stringResource(R.string.feed_empty)) { RetryButton(viewModel::refresh) }
            }
        }
    }
}
