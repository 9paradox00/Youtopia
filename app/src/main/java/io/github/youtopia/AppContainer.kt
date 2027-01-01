package io.github.youtopia

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.content.edit
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.DatabaseProvider
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpEngineDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import com.liskovsoft.googlecommon.common.helpers.DefaultHeaders
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import io.github.youtopia.data.AccountRepository
import io.github.youtopia.data.Blacklist
import io.github.youtopia.data.Categories
import io.github.youtopia.data.CommentCounts
import io.github.youtopia.data.CoreClients
import io.github.youtopia.data.EndlessShorts
import io.github.youtopia.data.FavouriteChannels
import io.github.youtopia.data.FeedGroup
import io.github.youtopia.data.GuestHome
import io.github.youtopia.data.HttpStack
import io.github.youtopia.data.KeptFeed
import io.github.youtopia.data.KeptHome
import io.github.youtopia.data.Mark
import io.github.youtopia.data.MarkRepository
import io.github.youtopia.data.NextParts
import io.github.youtopia.data.ProoflessClients
import io.github.youtopia.data.QuickClient
import io.github.youtopia.data.QuickStreams
import io.github.youtopia.data.Recommendations
import io.github.youtopia.data.neverEmpty
import io.github.youtopia.data.RememberedDns
import io.github.youtopia.data.ShownVideos
import io.github.youtopia.data.StreamCheck
import io.github.youtopia.data.StreamRepository
import io.github.youtopia.data.SubscribedVideos
import io.github.youtopia.data.StreamServer
import io.github.youtopia.data.SurroundSound
import io.github.youtopia.data.Video
import io.github.youtopia.data.WatchHistory
import io.github.youtopia.data.WatchedVideos
import io.github.youtopia.data.YouTubeRepository
import io.github.youtopia.data.hasHttpEngine
import io.github.youtopia.data.isDataSaved
import io.github.youtopia.data.isOnline
import io.github.youtopia.data.networkChanges
import io.github.youtopia.data.safeDescription
import io.github.youtopia.downloads.DownloadRepository
import io.github.youtopia.downloads.ExportState
import io.github.youtopia.downloads.FileExports
import io.github.youtopia.settings.Look
import io.github.youtopia.settings.SettingsRepository
import io.github.youtopia.tv.FullRemote
import io.github.youtopia.tv.HomeNetwork
import io.github.youtopia.tv.RealTvWays
import io.github.youtopia.tv.RemoteIdentity
import io.github.youtopia.tv.TvFinder
import io.github.youtopia.tv.TvRemote
import io.github.youtopia.tv.TvRepository
import io.github.youtopia.tv.TvSleep
import io.github.youtopia.ui.common.Notices
import io.github.youtopia.updates.ReleaseSource
import io.github.youtopia.updates.UpdateInstaller
import io.github.youtopia.updates.UpdateRepository
import io.github.youtopia.updates.UpdateService
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

/** Everything that lives as long as the app, created on first use. */
class AppContainer(val context: Context) {
    /** For work that outlives any screen. */
    private val scope = CoroutineScope(SupervisorJob())

    private val commentCounts = CommentCounts()
    private val core by lazy {
        RememberedDns.giveToCore(context, scope)
        commentCounts.listenToCore()
        YouTubeServiceManager.instance()
    }

    /** One listener for all who wait for the network: the system only lets an app have a hundred. */
    val isOnline: Flow<Boolean> by lazy {
        context.isOnline().shareIn(scope, SharingStarted.WhileSubscribed(replayExpirationMillis = 0), replay = 1)
    }

    val youTube by lazy { YouTubeRepository(core.contentService, core.mediaItemService, core.commentsService, core.liveChatService, { accounts.state.value?.selected?.id }, commentCounts::of) }
    private val guestHome by lazy { GuestHome(history::lastWatched, youTube::related, youTube::popular) }
    /** The feed of the selected account, or the one for a guest. */
    fun home(): Flow<List<FeedGroup>> =
        keptHome.keeping(recommendations.arranged((if (accounts.state.value?.selected != null) youTube.home() else guestHome.videos()).neverEmpty()))
            // Not before, so as not to slow the feed down.
            .onCompletion { problem ->
                if (problem != null) return@onCompletion
                watched.sync()
                favourites.sync()
            }

    private val keptHome by lazy {
        KeptHome(context.filesDir.resolve("home.json"), CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), account = ::account)
    }

    /** What to show until [home] comes: enough to scroll through meanwhile. */
    suspend fun keptBeginning(): KeptFeed = recommendations.arranged(keptHome.feed(), count = 24)

    val blacklist by lazy {
        Blacklist(context.filesDir.resolve("blacklist.json"), accounts.state, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), tell = youTube::dismiss)
    }
    val watched by lazy {
        WatchedVideos(
            file = context.filesDir.resolve("watched.json"),
            accounts = accounts.state,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            history = youTube::historyPage,
            isHistoryKept = settings.player.map { it.keepHistory },
            mayGoThrough = { !context.isDataSaved },
            isLiked = { checkNotNull(youTube.marks(it)) { "No marks" }.isLiked },
            publishedMs = quickClient::publishedMs,
            learned = {
                favourites.learn(it)
                nextParts.learn(it)
            },
        ).also { watched ->
            scope.launch(Dispatchers.Main.immediate) {
                var known = emptyMap<Mark, Boolean>()
                marks.marks.collect { marks ->
                    (marks.entries - known.entries).forEach { (mark, _) -> if (mark is Mark.VideoLike) watched.onLikeChanged(mark.videoId) }
                    known = marks
                }
            }
        }
    }
    val shown by lazy {
        ShownVideos(context.filesDir.resolve("shown.json"), accounts.state, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), opened = { history.lastWatched().toSet() })
    }
    private val favourites by lazy {
        FavouriteChannels(
            context.filesDir.resolve("favourites.json"), accounts.state, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            history = youTube::historyPage, latest = { youTube.videosOf(it).firstOrNull() }, mayGoThrough = { !context.isDataSaved },
        )
    }
    private val subscribed by lazy {
        SubscribedVideos(
            file = context.filesDir.resolve("uploads.json"),
            accounts = accounts.state,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            channels = { youTube.subscribedChannels().map { it.name } },
            uploads = youTube::uploads,
            ages = youTube::uploadAges,
            published = { favourites.check(it) },
        ).also { subscribed ->
            scope.launch(Dispatchers.Main.immediate) {
                marks.marks.map { all -> all.filterKeys { it is Mark.Subscription } }.distinctUntilChanged().drop(1).collect { subscribed.onChanged() }
            }
        }
    }
    val nextParts by lazy {
        NextParts(
            context.filesDir.resolve("series.json"), accounts.state, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            videos = youTube::videosOf, uploads = { subscribed.all() }, watchedAt = { history.positions.first()[it]?.atMs },
        )
    }
    private val categories by lazy {
        Categories(context.filesDir.resolve("categories.json"), CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), quickClient::category)
    }
    val recommendations by lazy {
        Recommendations(
            blacklist, watched, shown, subscribed, favourites, nextParts, categories, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            opened = { history.lastWatched().toSet() },
        )
    }

    val marks by lazy { MarkRepository(youTube, accounts.state, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)) }
    val streams by lazy {
        val check = StreamCheck(::openStream)
        val proofless = object : ProoflessClients {
            override suspend fun tv(videoId: String) = runInterruptible(Dispatchers.IO) { CoreClients.tv(videoId) }
            override fun needsAccount() = CoreClients.needsAccount()
            override suspend fun headset(videoId: String) = runInterruptible(Dispatchers.IO) { CoreClients.headset(videoId) }
            override fun forget() = CoreClients.forget()
        }
        StreamRepository(core, check::isRefused, proofless, scope, SystemClock::elapsedRealtime)
    }
    private val quickClient by lazy { QuickClient(context.getSharedPreferences("shorts", Context.MODE_PRIVATE), SurroundSound(context)::canPlay) }
    val quickStreams by lazy {
        // The core is what the first request goes through.
        core
        QuickStreams(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), quickClient::find, streams::streams, SystemClock::elapsedRealtime, StreamServer(::openStream)::connect).also { quick ->
            scope.launch(Dispatchers.Main.immediate) { context.networkChanges().collect { quick.forget() } }
        }
    }

    /** For [videos] that are being looked at, one of which may be opened. To be called on the main thread. */
    fun lookUpVisible(videos: List<Video>) {
        if (!context.isDataSaved) quickStreams.lookUpVisible(videos)
    }

    /** Those to choose from. */
    fun shorts(): Flow<List<FeedGroup>> {
        core
        return youTube.shorts(hasAccount = accounts.state.value?.selected != null, quickClient::page)
    }
    /** Those that come without choosing. */
    val endlessShorts by lazy {
        EndlessShorts(
            file = context.filesDir.resolve("shorts.json"),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            account = ::account,
            page = quickClient::page,
            subscribed = { if (accounts.state.value?.selected != null) youTube.subscribedShorts() else emptyList() },
            find = quickStreams::find,
            usual = youTube::anyShorts,
            isUnwanted = { it in blacklist.known() },
        )
    }

    /** The key of the selected account once it's known, empty for a guest. */
    private suspend fun account(): String = accounts.state.filterNotNull().first().selected?.id?.toString().orEmpty()

    /** For the [first] video of a feed: it's likely to be opened. Also has the core ready, for what only it can get. */
    suspend fun getReady(first: Video) {
        withContext(Dispatchers.Main.immediate) { quickStreams.lookUpAhead(listOf(first)) }
        streams.getReady(first.id)
    }
    /** One for all that keeps streams: they share a file. */
    private val database by lazy(::createDatabase)
    val httpStack by lazy { HttpStack(context) }
    private fun openStream(url: String) = httpStack.open(url).apply { setRequestProperty("User-Agent", DefaultHeaders.APP_USER_AGENT) }

    /** Reads the streams. */
    val http: DataSource.Factory by lazy(::createHttp)
    /**
     * Reads them through another one, in the end [http], and keeps what has been loaded for when one goes back to it or opens
     * it again. Shorts even go round. What was seen the longest ago makes room for the new, and Android may take the room back
     * at any time.
     */
    val keptHttp: (Video, DataSource.Factory) -> DataSource.Factory by lazy(::createKeptHttp)
    val downloads by lazy {
        DownloadRepository(context, database, streams, http, { youTube.skipSegments(it) }, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate))
    }
    /** For what there's to say whatever screen is open. */
    val notices = Notices(context)
    val exports by lazy {
        FileExports(context, downloads, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)) {
            val text = if (it is ExportState.Done) AppLanguage.of(context).getString(R.string.file_saved, it.folder) else AppLanguage.of(context).getString(R.string.file_not_saved)
            notices.tell(text)
        }
    }
    val accounts by lazy { AccountRepository(core.signInService, scope) }
    val settings by lazy { SettingsRepository(context) }
    val look by lazy { Look(context) }
    val updates by lazy {
        val releases = ReleaseSource()
        val installer = UpdateInstaller(context)
        UpdateRepository(
            installed = BuildConfig.VERSION_CODE,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            latest = { withContext(Dispatchers.IO) { releases.latest() } },
            installer = { update, onStep ->
                context.keepGoing<UpdateService>()
                installer.install(releases, update, onStep)
            },
        )
    }
    val history by lazy {
        WatchHistory(
            file = context.filesDir.resolve("positions.json"),
            accounts = accounts.state,
            isTold = settings.player.map { it.keepHistory },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            tell = youTube::tellWatched,
        )
    }

    val tvSleep by lazy { TvSleep(context) }
    val homeNetwork by lazy { HomeNetwork(context, scope) }
    val tvs by lazy {
        val kept = context.getSharedPreferences("tv", Context.MODE_PRIVATE)
        val id = kept.getString("id", null) ?: UUID.randomUUID().toString().also { kept.edit { putString("id", it) } }
        val identity by lazy { RemoteIdentity.of(context.filesDir) }
        TvRepository(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            ways = RealTvWays(
                TvFinder(homeNetwork::newSocket, homeNetwork::bind),
                TvRemote(httpStack::open, Build.MODEL, id),
                FullRemote({ identity }, Build.MODEL, homeNetwork::newSocket),
                homeNetwork::neighbours,
            ),
            mayLook = { homeNetwork.isThere && homeNetwork.isAllowed },
            mayAsk = { homeNetwork.isThere },
            kept = kept.getString("tvs", null),
            keep = { kept.edit { putString("tvs", it) } },
            about = {
                try {
                    youTube.details(it).video
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("Tv", "Nothing about it: ${e.safeDescription}")
                    null
                }
            },
            now = SystemClock::elapsedRealtime,
        )
    }

    @OptIn(UnstableApi::class)
    private fun createDatabase(): DatabaseProvider = StandaloneDatabaseProvider(context)

    @OptIn(UnstableApi::class)
    private fun createKeptHttp(): (Video, DataSource.Factory) -> DataSource.Factory {
        fun cache(name: String, bytes: Long) = SimpleCache(context.cacheDir.resolve(name), LeastRecentlyUsedCacheEvictor(bytes), database)
        // A long video would push all the Shorts out.
        val shorts = cache("shorts", SHORTS_CACHE_BYTES)
        val videos = cache("videos", minOf(VIDEOS_CACHE_BYTES, context.cacheDir.usableSpace / FREE_SHARE))
        return { video, upstream ->
            CacheDataSource.Factory().setCache(if (video.isShorts) shorts else videos).setUpstreamDataSourceFactory(upstream).setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                // The address is another one each time it's looked up, but what's there is the same.
                .setCacheKeyFactory { spec -> CACHE_KEY.joinToString(" ", "${video.id} ") { spec.uri.getQueryParameter(it).orEmpty() } }
        }
    }

    @OptIn(UnstableApi::class)
    private fun createHttp(): DataSource.Factory {
        val older = DefaultHttpDataSource.Factory().setUserAgent(DefaultHeaders.APP_USER_AGENT).setAllowCrossProtocolRedirects(true)
        if (!hasHttpEngine()) return older
        val engine = httpStack.engine ?: return older
        return HttpEngineDataSource.Factory(engine, Dispatchers.IO.asExecutor()).setUserAgent(DefaultHeaders.APP_USER_AGENT)
    }

    private companion object {
        const val SHORTS_CACHE_BYTES = 100L * 1024 * 1024

        /** Some 20 minutes in Full HD. */
        const val VIDEOS_CACHE_BYTES = 400L * 1024 * 1024

        /** Where there's little room left, only this part of it. */
        const val FREE_SHARE = 20

        /** The format, when it was made, and which of the sounds it is. */
        val CACHE_KEY = listOf("itag", "lmt", "xtags")
    }
}
