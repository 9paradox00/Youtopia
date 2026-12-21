package io.github.smarttubemobile.ui.history

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.Video
import io.github.smarttubemobile.ui.common.BackButton
import io.github.smarttubemobile.ui.common.CenteredMessage
import io.github.smarttubemobile.ui.common.appViewModel
import io.github.smarttubemobile.ui.feed.Feed
import io.github.smarttubemobile.ui.feed.FeedStatus
import io.github.smarttubemobile.ui.feed.RefreshStringBox
import io.github.smarttubemobile.ui.glass.GlassScreen
import io.github.smarttubemobile.ui.glass.GlassTopBar
import io.github.smarttubemobile.ui.glass.StatusBarBlur
import io.github.smarttubemobile.ui.glass.glassBarsPadding
import io.github.smarttubemobile.ui.glass.glassContent
import io.github.smarttubemobile.ui.glass.rememberHidingBarState
import io.github.smarttubemobile.ui.home.AccountFeedViewModel
import io.github.smarttubemobile.ui.playlists.VideoMenus

/** What the account has watched, on any device. */
@Composable
fun HistoryScreen(
    onBack: () -> Unit,
    onVideoClick: (Video) -> Unit,
    onSignIn: (hasAccounts: Boolean) -> Unit,
    viewModel: AccountFeedViewModel = appViewModel { app, _ -> AccountFeedViewModel(app.accounts, source = app.youTube::history) },
) {
    val feed by viewModel.feed.collectAsStateWithLifecycle()
    val grid = rememberLazyGridState()
    val bar = rememberHidingBarState()
    val padding = glassBarsPadding()

    GlassScreen {
        VideoMenus(onSignIn) {
            Box(Modifier.nestedScroll(bar.nestedScrollConnection)) {
                RefreshStringBox(
                    isRefreshing = feed.status == FeedStatus.Loading && feed.sections.isNotEmpty(),
                    onRefresh = viewModel::refresh,
                    gridState = grid,
                    contentPadding = padding,
                ) {
                    Feed(
                        state = feed,
                        onVideoClick = onVideoClick,
                        onLoadMore = viewModel::loadMore,
                        onRetry = viewModel::retry,
                        modifier = Modifier.glassContent(),
                        gridState = grid,
                        contentPadding = padding,
                    ) {
                        CenteredMessage(stringResource(R.string.history_empty))
                    }
                }
            }
            StatusBarBlur(Modifier.align(Alignment.TopCenter))
            GlassTopBar(
                title = stringResource(R.string.history),
                modifier = Modifier.align(Alignment.TopCenter),
                state = bar,
                navigation = { BackButton(onBack) },
            )
        }
    }
}
