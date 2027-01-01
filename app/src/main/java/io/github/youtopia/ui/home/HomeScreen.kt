package io.github.youtopia.ui.home

import androidx.activity.compose.BackHandler
import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.youtopia.R
import io.github.youtopia.appContainer
import io.github.youtopia.data.Channel
import io.github.youtopia.data.Playlist
import io.github.youtopia.data.Video
import io.github.youtopia.tv.TvControl
import io.github.youtopia.ui.account.AccountViewModel
import io.github.youtopia.ui.common.Avatar
import io.github.youtopia.ui.common.CenteredMessage
import io.github.youtopia.ui.common.RetryButton
import io.github.youtopia.ui.common.appViewModel
import io.github.youtopia.ui.common.windowRoom
import io.github.youtopia.ui.downloads.DownloadList
import io.github.youtopia.ui.downloads.DownloadedSheet
import io.github.youtopia.ui.downloads.DownloadsViewModel
import io.github.youtopia.ui.feed.Feed
import io.github.youtopia.ui.feed.FeedPager
import io.github.youtopia.ui.feed.FeedState
import io.github.youtopia.ui.feed.FeedStatus
import io.github.youtopia.ui.feed.RefreshStringBox
import io.github.youtopia.ui.feed.videoIdOf
import io.github.youtopia.ui.feed.videos
import io.github.youtopia.ui.glass.GlassBarHeight
import io.github.youtopia.ui.glass.GlassButtonSurface
import io.github.youtopia.ui.glass.GlassIconButton
import io.github.youtopia.ui.glass.GlassNavigationBar
import io.github.youtopia.ui.glass.GlassNavigationItem
import io.github.youtopia.ui.glass.GlassScreen
import io.github.youtopia.ui.glass.GlassTopBar
import io.github.youtopia.ui.glass.NavigationPlace
import io.github.youtopia.ui.glass.StatusBarBlur
import io.github.youtopia.ui.glass.glassBarsPadding
import io.github.youtopia.ui.glass.glassContent
import io.github.youtopia.ui.glass.rememberHidingBarState
import io.github.youtopia.ui.history.HISTORY_EMPTY_PAGES
import io.github.youtopia.ui.history.Past
import io.github.youtopia.ui.playlists.LocalIsInFront
import io.github.youtopia.ui.playlists.VideoMenus
import io.github.youtopia.ui.shorts.AnyShort
import io.github.youtopia.ui.shorts.WaitForShort
import io.github.youtopia.ui.subscriptions.SubscribedChannelsViewModel
import io.github.youtopia.ui.subscriptions.SubscriptionsFeed
import io.github.youtopia.ui.tv.RemoteBar
import io.github.youtopia.ui.tv.RemoteScreen
import io.github.youtopia.ui.tv.RemoteSheet
import io.github.youtopia.ui.tv.RemoteSheets
import io.github.youtopia.ui.tv.isRemoteSideways
import io.github.youtopia.ui.updates.UpdateSheet
import io.github.youtopia.ui.updates.UpdatesViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.launch


private enum class Tab(val title: Int) {
    Home(R.string.home), Shorts(R.string.shorts), Subscriptions(R.string.subscriptions), Downloads(R.string.downloads), Remote(R.string.remote)
}

@Composable
fun HomeScreen(
    onVideoClick: (Video) -> Unit,
    onShortsClick: (Video, FeedPager) -> Unit,
    anyShort: AnyShort,
    onSearchClick: () -> Unit,
    onAccountClick: () -> Unit,
    onSignInClick: () -> Unit,
    onChannelClick: (Channel, videoId: String) -> Unit,
    onHistoryClick: () -> Unit,
    onPlaylistClick: (Playlist) -> Unit,
    isRemoteAsked: Boolean,
    onRemoteOpened: () -> Unit,
    onRemoteShown: (Boolean) -> Unit,
    onTakeBack: (Video, positionMs: Long) -> Unit,
    onAlong: (TvControl) -> Unit,
    accountViewModel: AccountViewModel = appViewModel { app, _ -> AccountViewModel(app.accounts, app.settings, app.look) },
) {
    val accounts by accountViewModel.state.collectAsStateWithLifecycle()
    val keepsHistory by accountViewModel.keepHistory.collectAsStateWithLifecycle()
    var chosenTab by rememberSaveable { mutableStateOf(Tab.Home) }
    // A Short is to be opened once there's one, over the tab that was chosen before: that's where Back leads from it.
    var isShortAwaited by rememberSaveable { mutableStateOf(false) }
    val tab = if (isShortAwaited) Tab.Shorts else chosenTab
    val tvs by LocalContext.current.appContainer.tvs.state.collectAsStateWithLifecycle()
    var remoteSheet by rememberSaveable { mutableStateOf<RemoteSheet?>(null) }
    // Here rather than in the tabs, so that each keeps its place.
    val grids = Tab.entries.associateWith { rememberLazyGridState() }
    val savedTabs = rememberSaveableStateHolder()
    val scope = rememberCoroutineScope()
    // With accounts there already it's enough to select one.
    val onGuestSignIn = if (accounts?.accounts.isNullOrEmpty()) onSignInClick else onAccountClick

    val topBar = rememberHidingBarState()
    val navigation = if (windowRoom().isWide) NavigationPlace.Side else NavigationPlace.Bottom
    val padding = glassBarsPadding(navigation)
    val settings = LocalContext.current.appContainer.settings
    val areShortsAtOnce by settings.shortsAtOnce.collectAsStateWithLifecycle(null)
    val columns by settings.homeColumns.collectAsStateWithLifecycle(1)
    val downloads = appViewModel { app, _ -> DownloadsViewModel(app.downloads) }
    val downloaded by downloads.downloads.collectAsStateWithLifecycle()
    var managedId by rememberSaveable { mutableStateOf<String?>(null) }
    var isManaging by rememberSaveable { mutableStateOf(false) }

    val updates = appViewModel { app, _ -> UpdatesViewModel(app.updates, app.settings) }
    val update by updates.state.collectAsStateWithLifecycle()
    val isUpdateNew by updates.isNew.collectAsStateWithLifecycle()
    var isUpdating by rememberSaveable { mutableStateOf(false) }
    val isInFront = LocalIsInFront.current
    LaunchedEffect(isUpdateNew, isInFront) {
        if (isUpdateNew) {
            isUpdating = true
            updates.setOffered()
        }
    }

    // Not to be loaded before they're needed.
    val channels =
        if (tab == Tab.Subscriptions) appViewModel { app, _ -> SubscribedChannelsViewModel(app.accounts, app.youTube) } else null
    val channelGrid = rememberLazyGridState()
    val liked = Playlist(Playlist.LIKED, stringResource(R.string.liked_videos))
    val isChannelSelected = channels?.state?.collectAsStateWithLifecycle()?.value?.selected != null

    // Made anew under a Short that's come back to, it'd take the way back from it.
    BackHandler(enabled = tab != Tab.Home && isInFront) {
        when {
            isShortAwaited -> isShortAwaited = false
            isChannelSelected -> channels?.select(null)
            else -> chosenTab = Tab.Home
        }
    }
    // Something else has been opened meanwhile, or the tab isn't there any more.
    LaunchedEffect(isInFront) { if (!isInFront) isShortAwaited = false }
    LaunchedEffect(areShortsAtOnce) {
        if (areShortsAtOnce != true) return@LaunchedEffect
        if (chosenTab == Tab.Shorts) chosenTab = Tab.Home
        anyShort.lookUp()
    }

    if (tab == Tab.Remote) DisposableEffect(Unit) {
        onRemoteShown(true)
        onDispose { onRemoteShown(false) }
    }
    LaunchedEffect(isRemoteAsked) {
        if (!isRemoteAsked) return@LaunchedEffect
        isShortAwaited = false
        chosenTab = Tab.Remote
        onRemoteOpened()
    }

    // Without a TV there's nothing to control.
    LaunchedEffect(Unit) {
        snapshotFlow { tvs.saved.isEmpty() }.drop(1).filter { it }.collect {
            remoteSheet = null
            if (chosenTab == Tab.Remote) chosenTab = Tab.Home
        }
    }

    fun onTabClick(clicked: Tab) {
        topBar.show()
        if (clicked == Tab.Shorts && areShortsAtOnce != false) {
            if (!isShortAwaited) isShortAwaited = !anyShort.open()
            return
        }
        isShortAwaited = false
        val grid = if (isChannelSelected) channelGrid else grids.getValue(tab)
        if (tab == clicked) scope.launch { grid.animateScrollToItem(0) } else chosenTab = clicked
    }

    GlassScreen {
        VideoMenus(onSignIn = { onGuestSignIn() }) {
            Box(Modifier.fillMaxSize().nestedScroll(topBar.nestedScrollConnection)) {
                savedTabs.SaveableStateProvider(tab) {
                    if (isShortAwaited) WaitForShort(
                        short = anyShort,
                        onReady = { isShortAwaited = !anyShort.open() },
                        contentPadding = padding,
                        modifier = Modifier.glassContent(),
                    ) else if (tab == Tab.Remote) RemoteScreen(
                        isInFront, padding, onSheet = { remoteSheet = it }, onTakeBack = { video, positionMs -> onTakeBack(video, positionMs) },
                        onAlong = onAlong,
                    ) else if (tab == Tab.Downloads) DownloadList(
                        downloads = downloaded,
                        onClick = { onVideoClick(it.video) },
                        onMore = {
                            managedId = it.info.id
                            isManaging = true
                        },
                        contentPadding = padding,
                        gridState = grids.getValue(tab),
                        modifier = Modifier.glassContent(),
                    ) else if (channels != null) SubscriptionsFeed(
                        viewModel = appViewModel("subscriptions") { app, _ ->
                            AccountFeedViewModel(app.accounts, source = app.youTube::subscriptions)
                        },
                        channels = channels,
                        history = if (!keepsHistory) null else appViewModel("history") { app, _ ->
                            AccountFeedViewModel(app.accounts, maxEmptyPages = HISTORY_EMPTY_PAGES, source = app.youTube::history)
                        },
                        liked = { appViewModel("liked") { app, _ -> AccountFeedViewModel(app.accounts, source = { app.youTube.playlist(liked) }) } },
                        gridState = grids.getValue(tab),
                        channelGridState = channelGrid,
                        contentPadding = padding,
                        onVideoClick = onVideoClick,
                        onChannelClick = onChannelClick,
                        onPastClick = { if (it == Past.Liked) onPlaylistClick(liked) else onHistoryClick() },
                        onSignInClick = onGuestSignIn,
                    ) else AccountFeed(
                        viewModel = when (tab) {
                            Tab.Home -> appViewModel("home") { app, _ -> AccountFeedViewModel(app.accounts, blacklist = app.blacklist, recommendations = app.recommendations, getReady = app::getReady, kept = app::keptBeginning, source = app::home) }
                            else -> appViewModel("shorts") { app, _ ->
                                AccountFeedViewModel(app.accounts, isForShorts = true, app.blacklist, getReady = app::getReady, source = app::shorts)
                            }
                        },
                        gridState = grids.getValue(tab),
                        contentPadding = padding,
                        isForShorts = tab == Tab.Shorts,
                        columns = if (tab == Tab.Home) columns else 1,
                        onVideoClick = { video, feed -> if (tab == Tab.Shorts) onShortsClick(video, feed) else onVideoClick(video) },
                        // Not before, so as not to slow the videos down. Nor while they're scrolled: the player takes a few frames to make.
                        onLoaded = {
                            if (tab == Tab.Home && areShortsAtOnce == true) scope.launch {
                                grids.getValue(Tab.Home).awaitRest()
                                anyShort.prepare()
                            }
                        },
                    )
                }
            }
            // Nothing scrolls under the clock there, and the blur would hide the top of the remote control.
            val isRemoteUpHere = tab == Tab.Remote && isRemoteSideways()
            if (!isRemoteUpHere) StatusBarBlur(Modifier.align(Alignment.TopCenter))
            if (tab == Tab.Remote) {
                if (!isRemoteUpHere) RemoteBar(onSheet = { remoteSheet = it }, Modifier.align(Alignment.TopCenter))
            } else GlassTopBar(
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
                items = listOfNotNull(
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
                    // The first TV is only saved once it's connected to, with this tab open already.
                    if (tvs.saved.isEmpty() && tab != Tab.Remote) null
                    else GlassNavigationItem(stringResource(R.string.remote), ImageVector.vectorResource(R.drawable.ic_remote)) { onTabClick(Tab.Remote) },
                ),
                selected = tab.ordinal,
                place = navigation,
                modifier = Modifier.align(
                    if (navigation == NavigationPlace.Side) Alignment.CenterStart else Alignment.BottomCenter,
                ),
            )
            DownloadedSheet(
                visible = isManaging,
                download = downloaded?.find { it.info.id == managedId },
                onRetry = downloads::retry,
                onRemove = downloads::remove,
                onDismiss = { isManaging = false },
            )
            RemoteSheets(remoteSheet.takeIf { tab == Tab.Remote }, onSheet = { remoteSheet = it })
            UpdateSheet(isUpdating, update, updates, onDismiss = { isUpdating = false })
        }
    }
}

@Composable
private fun AccountFeed(
    viewModel: AccountFeedViewModel,
    gridState: LazyGridState,
    contentPadding: PaddingValues,
    isForShorts: Boolean,
    columns: Int,
    onVideoClick: (Video, FeedPager) -> Unit,
    onLoaded: () -> Unit,
) {
    val feed by viewModel.feed.collectAsStateWithLifecycle()

    KeepPlaceOfReturned(feed, gridState)
    if (!isForShorts) TellShown(gridState)
    val loaded by rememberUpdatedState(onLoaded)
    val isLoaded = feed.sections.isNotEmpty() && feed.status != FeedStatus.Loading
    LaunchedEffect(isLoaded, feed.generation) { if (isLoaded) loaded() }

    fun onUsed() = viewModel.pager.onUsed(items = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.plus(1 + USED_AHEAD) ?: 0)
    if (feed.isKept) LaunchedEffect(gridState) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }.collect { onUsed() }
    }

    // Started once there's something to watch: what Android and the startup measurements count.
    ReportDrawnWhen { feed.sections.isNotEmpty() || feed.status is FeedStatus.Failed || feed.status == FeedStatus.End }
    RefreshStringBox(
        isRefreshing = feed.isRefreshing,
        onRefresh = viewModel::refresh,
        gridState = gridState,
        contentPadding = contentPadding,
    ) {
        Feed(
            state = feed,
            onVideoClick = {
                onUsed()
                onVideoClick(it, viewModel.pager)
            },
            onLoadMore = viewModel::loadMore,
            onRetry = viewModel::retry,
            modifier = Modifier.glassContent(),
            gridState = gridState,
            contentPadding = contentPadding,
            hasShortsInGrid = isForShorts,
            columns = columns,
        ) {
            CenteredMessage(stringResource(R.string.feed_empty)) { RetryButton(viewModel::refresh) }
        }
    }
}

/**
 * A grid holds on to the video at its top, so one that comes back before it would be out of sight. This way it's where it
 * was.
 */
@Composable
private fun KeepPlaceOfReturned(feed: FeedState, gridState: LazyGridState) {
    val ids = remember(feed) { feed.videos().map { it.id } }
    val previous = remember { mutableStateOf(feed.generation to ids) }
    SideEffect {
        val (generation, old) = previous.value
        // Next pages only go to the end.
        val isReturned = ids.size > old.size && ids.subList(0, old.size) != old
        // What's first has moved down, for another one to be first.
        val isAnotherFirst = gridState.firstVisibleItemIndex == 0 && ids.firstOrNull() != old.firstOrNull()
        if (generation == feed.generation && (isReturned || isAnotherFirst)) gridState.requestScrollToItem(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset)
        previous.value = feed.generation to ids
    }
}

/** Those that have been looked at make way for others the next time, see [io.github.youtopia.data.ShownVideos]. */
@Composable
private fun TellShown(gridState: LazyGridState) {
    val recommendations = LocalContext.current.appContainer.recommendations
    LaunchedEffect(gridState) {
        snapshotFlow {
            val layout = gridState.layoutInfo
            val top = layout.viewportStartOffset + layout.beforeContentPadding
            val bottom = layout.viewportEndOffset - layout.afterContentPadding
            if (gridState.isScrollInProgress) emptyList()
            else layout.visibleItemsInfo.filter {
                // A third of a card at the edge is enough to know what it is.
                minOf(it.offset.y + it.size.height, bottom) - maxOf(it.offset.y, top) >= it.size.height / 3
            }.mapNotNull { videoIdOf(it.key) }
        }.distinctUntilChanged().collectLatest {
            delay(LOOK_MS)
            recommendations.onShown(it)
        }
    }
}

/** Until it isn't scrolled any more, and not only for a moment between two swipes. */
@OptIn(ExperimentalCoroutinesApi::class)
private suspend fun LazyGridState.awaitRest() {
    snapshotFlow { isScrollInProgress }.mapLatest { isScrolled ->
        if (!isScrolled) delay(REST_MS)
        !isScrolled
    }.first { it }
}

private const val REST_MS = 100L
private const val LOOK_MS = 700L

/** How many of those just below what's in sight count as looked at: they may be there any moment. */
private const val USED_AHEAD = 2
