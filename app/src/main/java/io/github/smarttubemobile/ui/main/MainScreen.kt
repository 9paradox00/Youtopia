package io.github.smarttubemobile.ui.main

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.Video
import io.github.smarttubemobile.ui.account.AccountViewModel
import io.github.smarttubemobile.ui.account.Avatar
import io.github.smarttubemobile.ui.feed.Feed
import io.github.smarttubemobile.ui.feed.FeedMessage
import io.github.smarttubemobile.ui.feed.FeedStatus
import io.github.smarttubemobile.ui.feed.RetryButton
import kotlinx.coroutines.launch

private enum class Tab { Home, Subscriptions }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    onVideoClick: (Video) -> Unit,
    onSearchClick: () -> Unit,
    onAccountClick: () -> Unit,
    onSignInClick: () -> Unit,
    snackbarHost: @Composable () -> Unit,
    accountViewModel: AccountViewModel = viewModel(factory = AccountViewModel.Factory),
) {
    val accounts by accountViewModel.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    // Here rather than in the tabs, so that each keeps its place.
    val homeGrid = rememberLazyGridState()
    val subscriptionsGrid = rememberLazyGridState()
    val savedTabs = rememberSaveableStateHolder()
    val scope = rememberCoroutineScope()

    // With accounts there already it's enough to select one.
    val onGuestSignIn = if (accounts?.accounts.isNullOrEmpty()) onSignInClick else onAccountClick

    BackHandler(enabled = tab != Tab.Home) { tab = Tab.Home }

    fun onTabClick(clicked: Tab) {
        if (tab == clicked) {
            scope.launch { (if (tab == Tab.Home) homeGrid else subscriptionsGrid).animateScrollToItem(0) }
        } else {
            tab = clicked
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(if (tab == Tab.Home) R.string.app_name else R.string.subscriptions))
                },
                actions = {
                    IconButton(onClick = onSearchClick) {
                        Icon(Icons.Default.Search, stringResource(R.string.search))
                    }
                    IconButton(onClick = onAccountClick) {
                        Avatar(accounts?.selected?.avatarUrl, stringResource(R.string.account), size = 32.dp)
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == Tab.Home,
                    onClick = { onTabClick(Tab.Home) },
                    icon = { Icon(Icons.Default.Home, contentDescription = null) },
                    label = { Text(stringResource(R.string.home)) },
                )
                NavigationBarItem(
                    selected = tab == Tab.Subscriptions,
                    onClick = { onTabClick(Tab.Subscriptions) },
                    icon = { Icon(ImageVector.vectorResource(R.drawable.ic_subscriptions), contentDescription = null) },
                    label = { Text(stringResource(R.string.subscriptions)) },
                )
            }
        },
        snackbarHost = snackbarHost,
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            savedTabs.SaveableStateProvider(tab) {
                when (tab) {
                    Tab.Home -> AccountFeed(
                        viewModel = viewModel(key = "home", factory = AccountFeedViewModel.HomeFactory),
                        gridState = homeGrid,
                        onVideoClick = onVideoClick,
                        onSignInClick = onGuestSignIn,
                    )
                    Tab.Subscriptions -> AccountFeed(
                        viewModel = viewModel(key = "subscriptions", factory = AccountFeedViewModel.SubscriptionsFactory),
                        gridState = subscriptionsGrid,
                        onVideoClick = onVideoClick,
                        onSignInClick = onGuestSignIn,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountFeed(
    viewModel: AccountFeedViewModel,
    gridState: LazyGridState,
    onVideoClick: (Video) -> Unit,
    onSignInClick: () -> Unit,
) {
    val feed by viewModel.feed.collectAsStateWithLifecycle()
    val isGuest by viewModel.isGuest.collectAsStateWithLifecycle()

    PullToRefreshBox(
        isRefreshing = feed.status == FeedStatus.Loading && feed.sections.isNotEmpty(),
        onRefresh = viewModel::refresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        Feed(
            state = feed,
            onVideoClick = onVideoClick,
            onLoadMore = viewModel::loadMore,
            onRetry = viewModel::retry,
            gridState = gridState,
        ) {
            if (isGuest) {
                FeedMessage(stringResource(R.string.guest_hint), title = stringResource(R.string.not_signed_in)) {
                    Button(onSignInClick) { Text(stringResource(R.string.sign_in_action)) }
                }
            } else {
                FeedMessage(stringResource(R.string.feed_empty)) { RetryButton(viewModel::refresh) }
            }
        }
    }
}
