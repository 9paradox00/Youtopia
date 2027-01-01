package io.github.youtopia.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.github.youtopia.appContainer
import io.github.youtopia.data.Channel
import io.github.youtopia.data.Playlist
import io.github.youtopia.data.Video
import io.github.youtopia.data.YouTubeLink
import io.github.youtopia.tv.KnownTv
import io.github.youtopia.ui.account.AccountScreen
import io.github.youtopia.ui.account.BlacklistScreen
import io.github.youtopia.ui.account.SignInScreen
import io.github.youtopia.ui.channel.ChannelScreen
import io.github.youtopia.ui.common.NoticesHost
import io.github.youtopia.ui.common.appViewModel
import io.github.youtopia.ui.feed.FeedPager
import io.github.youtopia.ui.feed.LocalOpenShelf
import io.github.youtopia.ui.glass.LocalTakenBottom
import io.github.youtopia.ui.glass.TakenBottom
import io.github.youtopia.ui.history.HistoryScreen
import io.github.youtopia.ui.home.HomeScreen
import io.github.youtopia.ui.links.LinkScreen
import io.github.youtopia.ui.links.LinkTarget
import io.github.youtopia.ui.playlists.LocalEnqueue
import io.github.youtopia.ui.playlists.LocalIsInFront
import io.github.youtopia.ui.playlists.LocalOpenChannelOf
import io.github.youtopia.ui.playlists.PlaylistScreen
import io.github.youtopia.ui.playlists.PlaylistsScreen
import io.github.youtopia.ui.search.SearchScreen
import io.github.youtopia.ui.shorts.AnyShort
import io.github.youtopia.ui.shorts.ShortsScreen
import io.github.youtopia.ui.video.VideoScreen
import io.github.youtopia.ui.video.VideoViewModel
import kotlinx.serialization.Serializable

@Serializable
data object HomeKey : NavKey

@Serializable
data object SearchKey : NavKey

@Serializable
data object AccountKey : NavKey

@Serializable
data object SignInKey : NavKey

@Serializable
data object HistoryKey : NavKey

@Serializable
data object BlacklistKey : NavKey

@Serializable
data object PlaylistsKey : NavKey

@Serializable
data class PlaylistKey(val playlist: Playlist) : NavKey

/** @property videoId the video it was opened from */
@Serializable
data class ChannelKey(val channel: Channel, val videoId: String) : NavKey

@Serializable
data class ChannelSearchKey(val channel: Channel) : NavKey

@Serializable
data class LinkKey(val link: YouTubeLink) : NavKey

/** @param link what another app has asked to open, until it's taken */
@Composable
fun AppNavigation(link: YouTubeLink?, onLinkTaken: () -> Unit) {
    val backStack = rememberNavBackStack(HomeKey)
    val videos = appViewModel { app, saved -> VideoViewModel(app.context, app.youTube, app.settings, app.marks, app.endlessShorts, app.quickStreams, app.streams, app.downloads, app.accounts, app.blacklist, app.recommendations, app.isOnline, app.notices, app.tvs, saved) }
    val openedVideo by videos.video.collectAsStateWithLifecycle()
    val isMinimized by videos.isMinimized.collectAsStateWithLifecycle()
    var isCovered by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val openVideo = { video: Video ->
        focus.clearFocus()
        videos.open(video)
    }
    val shorts by videos.shorts.collectAsStateWithLifecycle()
    val openShorts = { video: Video, feed: FeedPager ->
        focus.clearFocus()
        videos.openShorts(video, feed)
    }
    val openShelf = { video: Video, shelf: List<Video> ->
        focus.clearFocus()
        videos.openShorts(video, shelf)
    }
    val openPlaylist = { playlist: Playlist, video: Video, feed: FeedPager ->
        focus.clearFocus()
        videos.openPlaylist(playlist, video, feed)
    }
    // Over the video there's no room for another screen, so it goes on in its small window. Shorts have none.
    val leaveVideo = { if (shorts != null) videos.close() else videos.setMinimized(true) }
    // How many screens there are when it's time to come back to the Shorts.
    var shortsWaitUnder by rememberSaveable { mutableIntStateOf(0) }
    val openChannel = { channel: Channel, videoId: String ->
        val isThere = (backStack.lastOrNull() as? ChannelKey)?.channel?.id == channel.id
        if (shorts != null && !isMinimized && !isThere) {
            shortsWaitUnder = backStack.size
            videos.putShortsAside()
        } else {
            leaveVideo()
        }
        if (!isThere) backStack.add(ChannelKey(channel, videoId))
    }
    LaunchedEffect(backStack.size) {
        if (shorts != null && isMinimized && backStack.size <= shortsWaitUnder) videos.resumeShorts()
    }
    val signIn = { hasAccounts: Boolean ->
        leaveVideo()
        backStack.open(if (hasAccounts) AccountKey else SignInKey)
    }

    val openLink: (YouTubeLink) -> Unit = { link ->
        focus.clearFocus()
        val current = openedVideo
        if (link is YouTubeLink.ToVideo && link.id == current?.id) {
            videos.reopen(link.startMs)
        } else {
            if (current != null) leaveVideo()
            // One that's still being looked for isn't wanted any more.
            if (backStack.lastOrNull() is LinkKey) backStack.pop()
            backStack.add(LinkKey(link))
        }
    }
    val openChannelOf = { video: Video -> openLink(YouTubeLink.ToChannelOf(video.id)) }
    LaunchedEffect(link) {
        if (link == null) return@LaunchedEffect
        onLinkTaken()
        openLink(link)
    }
    val openTarget = { key: LinkKey, target: LinkTarget ->
        backStack.close(key)
        when (target) {
            is LinkTarget.ToVideo -> videos.open(target.video, target.startMs, target.playlist)
            is LinkTarget.ToPlaylist -> backStack.open(PlaylistKey(target.playlist))
            is LinkTarget.ToChannel -> openChannel(target.channel, target.videoId)
        }
    }

    val tvs = LocalContext.current.appContainer.tvs
    var isRemoteAsked by rememberSaveable { mutableStateOf(false) }
    var isRemoteShown by remember { mutableStateOf(false) }
    val sendToTv = { tv: KnownTv, video: Video, positionMs: Long ->
        tvs.send(tv, video, positionMs)
        // There it goes on without this phone.
        videos.leaveForTv()
        backStack.popToFirst()
        isRemoteAsked = true
    }

    val takenBottom = remember { TakenBottom() }
    Box {
        val isInFront = openedVideo == null || isMinimized
        CompositionLocalProvider(
            LocalIsInFront provides isInFront,
            LocalEnqueue provides videos::enqueue,
            LocalTakenBottom provides takenBottom,
            LocalOpenShelf provides openShelf,
            LocalOpenChannelOf provides openChannelOf,
        ) {
            Screens(
                backStack, videos, openVideo, openShorts, openPlaylist, openTarget, openChannel, signIn, isInFront, isRemoteAsked, onRemoteOpened = { isRemoteAsked = false }, onRemoteShown = { isRemoteShown = it },
                if (isCovered) Modifier.unseen() else Modifier,
            )
        }
        // Over the remote control it'd only be in the way.
        val isUnseen = isMinimized && isRemoteShown && videos.isLeftForTv.collectAsStateWithLifecycle().value
        openedVideo?.takeIf { !isUnseen }?.let {
            when (val list = shorts) {
                null -> CompositionLocalProvider(LocalEnqueue provides videos::enqueue, LocalOpenChannelOf provides openChannelOf) {
                    VideoScreen(it, videos, takenBottom, openVideo, openChannel, openLink, signIn, onSendToTv = sendToTv, onCovering = { isCovered = it })
                }
                else -> if (!isMinimized) ShortsScreen(it, list, videos, openChannel, openLink, signIn, onCovering = { isCovered = it })
            }
        }
        CompositionLocalProvider(LocalTakenBottom provides takenBottom) { NoticesHost(LocalContext.current.appContainer.notices) }
    }
}

/** Under the video that covers it all, nothing is drawn or read out in vain. */
private fun Modifier.unseen() = drawWithContent {}.clearAndSetSemantics {}

/** All but the video, which is over them. */
@Composable
private fun Screens(
    backStack: NavBackStack<NavKey>,
    videos: VideoViewModel,
    openVideo: (Video) -> Unit,
    openShorts: (Video, FeedPager) -> Unit,
    openPlaylist: (Playlist, Video, FeedPager) -> Unit,
    openTarget: (LinkKey, LinkTarget) -> Unit,
    openChannel: (Channel, videoId: String) -> Unit,
    signIn: (hasAccounts: Boolean) -> Unit,
    isInFront: Boolean,
    isRemoteAsked: Boolean,
    onRemoteOpened: () -> Unit,
    onRemoteShown: (Boolean) -> Unit,
    modifier: Modifier,
) {
    NavDisplay(
        backStack = backStack,
        modifier = modifier,
        onBack = { backStack.pop() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = entryProvider {
            entry<HomeKey> {
                HomeScreen(
                    onVideoClick = openVideo,
                    onShortsClick = openShorts,
                    anyShort = AnyShort(videos.shortsMixState, videos::lookUpAnyShort, videos::prepareAnyShort, videos::openAnyShort, videos::retryShortsMix),
                    onSearchClick = { backStack.open(SearchKey) },
                    onAccountClick = { backStack.open(AccountKey) },
                    onSignInClick = { backStack.open(SignInKey) },
                    onChannelClick = openChannel,
                    onHistoryClick = { backStack.open(HistoryKey) },
                    onPlaylistClick = { backStack.open(PlaylistKey(it)) },
                    isRemoteAsked = isRemoteAsked,
                    onRemoteOpened = onRemoteOpened,
                    onRemoteShown = onRemoteShown,
                    onTakeBack = { video, positionMs -> videos.open(video, positionMs, playlist = null) },
                    onAlong = videos::openAlong,
                )
            }
            entry<SearchKey> {
                SearchScreen(onBack = { backStack.close(SearchKey) }, onVideoClick = openVideo, onSignIn = signIn)
            }
            entry<AccountKey> {
                AccountScreen(
                    onBack = { backStack.close(AccountKey) },
                    onAddAccount = { backStack.open(SignInKey) },
                    onPlaylistClick = { backStack.open(PlaylistKey(it)) },
                    onPlaylistsClick = { backStack.open(PlaylistsKey) },
                    onBlacklistClick = { backStack.open(BlacklistKey) },
                )
            }
            entry<BlacklistKey> { BlacklistScreen(onBack = { backStack.close(BlacklistKey) }) }
            entry<HistoryKey> {
                HistoryScreen(onBack = { backStack.close(HistoryKey) }, onVideoClick = openVideo, onSignIn = signIn)
            }
            entry<PlaylistsKey> {
                PlaylistsScreen(onBack = { backStack.close(PlaylistsKey) }, onPlaylistClick = { backStack.open(PlaylistKey(it)) })
            }
            entry<PlaylistKey> {
                PlaylistScreen(
                    playlist = it.playlist,
                    onBack = { backStack.close(it) },
                    onVideoClick = { video, feed -> openPlaylist(it.playlist, video, feed) },
                    onSignIn = signIn,
                )
            }
            entry<ChannelKey> {
                // Its own Shorts go on with more of them.
                CompositionLocalProvider(LocalOpenChannelOf provides null, LocalOpenShelf provides null) {
                    ChannelScreen(
                        channel = it.channel,
                        videoId = it.videoId,
                        isInFront = isInFront,
                        onBack = { backStack.close(it) },
                        onSearchClick = { backStack.open(ChannelSearchKey(it.channel)) },
                        onVideoClick = openVideo,
                        onShortsClick = openShorts,
                        onSignIn = signIn,
                    )
                }
            }
            entry<ChannelSearchKey> {
                CompositionLocalProvider(LocalOpenChannelOf provides null) {
                    SearchScreen(onBack = { backStack.close(it) }, onVideoClick = openVideo, onSignIn = signIn, channel = it.channel)
                }
            }
            entry<LinkKey> {
                LinkScreen(it.link, onBack = { backStack.close(it) }, onFound = { target -> openTarget(it, target) })
            }
            entry<SignInKey> {
                SignInScreen(onBack = { backStack.close(SignInKey) }, onSignedIn = { backStack.popToFirst() })
            }
        },
    )
}

/** Opens [key] unless it's on top already: a second tap shouldn't open the same screen twice. */
fun NavBackStack<NavKey>.open(key: NavKey) {
    if (lastOrNull() != key) add(key)
}

/** Closes the screen on top, but never the first one: that's what leaves the app. */
fun NavBackStack<NavKey>.pop() {
    if (size > 1) removeAt(lastIndex)
}

/** Closes [key] if it's on top: a second tap on Back shouldn't close the screen under it as well. */
fun NavBackStack<NavKey>.close(key: NavKey) {
    if (lastOrNull() == key) pop()
}

fun NavBackStack<NavKey>.popToFirst() {
    while (size > 1) pop()
}
