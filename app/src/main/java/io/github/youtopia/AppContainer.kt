package io.github.youtopia

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import com.liskovsoft.googlecommon.common.helpers.DefaultHeaders
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import io.github.youtopia.data.AccountRepository
import io.github.youtopia.data.DismissedVideos
import io.github.youtopia.data.FeedGroup
import io.github.youtopia.data.GuestHome
import io.github.youtopia.data.MarkRepository
import io.github.youtopia.data.StreamRepository
import io.github.youtopia.data.WatchHistory
import io.github.youtopia.data.YouTubeRepository
import io.github.youtopia.downloads.DownloadRepository
import io.github.youtopia.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Everything that lives as long as the app, created on first use. */
class AppContainer(val context: Context) {
    private val core by lazy { YouTubeServiceManager.instance() }

    /** For work that outlives any screen. */
    private val scope = CoroutineScope(SupervisorJob())

    val youTube by lazy { YouTubeRepository(core.contentService, core.mediaItemService, core.commentsService, core.liveChatService, { accounts.state.value?.selected?.id }) }
    private val guestHome by lazy { GuestHome(history::lastWatched, youTube::related, youTube::popular) }
    /** The feed of the selected account, or the one for a guest. */
    fun home(): Flow<List<FeedGroup>> = if (accounts.state.value?.selected != null) youTube.home() else guestHome.videos()

    val marks by lazy { MarkRepository(youTube, accounts.state, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)) }
    val dismissed by lazy {
        DismissedVideos(accounts.state, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), youTube::dismiss, marks::tellNotSaved)
    }
    val streams by lazy { StreamRepository(core) }
    /** Reads the streams. */
    @get:OptIn(UnstableApi::class)
    val http: DataSource.Factory by lazy {
        DefaultHttpDataSource.Factory().setUserAgent(DefaultHeaders.APP_USER_AGENT).setAllowCrossProtocolRedirects(true)
    }
    val downloads by lazy {
        DownloadRepository(context, streams, http, { youTube.skipSegments(it) }, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate))
    }
    val accounts by lazy { AccountRepository(core.signInService, scope) }
    val settings by lazy { SettingsRepository(context) }
    val history by lazy {
        WatchHistory(
            file = context.filesDir.resolve("positions.json"),
            accounts = accounts.state,
            isTold = settings.player.map { it.keepHistory },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            tell = youTube::tellWatched,
        )
    }
}
