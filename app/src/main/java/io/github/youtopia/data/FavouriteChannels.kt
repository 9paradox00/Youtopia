package io.github.youtopia.data

import android.util.Log
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/**
 * The channels the user keeps watching: either several of their videos were watched for the most part among the last
 * [MAX_VIEWS] of the account's history, or most of the last ones a channel has published. The second is for those that publish
 * rarely. YouTube doesn't tell when they were watched, so it goes by their number.
 *
 * To be used on the main thread, [scope] included, which outlives any screen.
 *
 * @param history see [WatchedVideos]
 * @param latest the last videos of a channel by its id, the newest first, null if they aren't given
 * @param mayGoThrough whether that much may be loaded now
 */
class FavouriteChannels(
    file: File,
    private val accounts: StateFlow<AccountState?>,
    private val scope: CoroutineScope,
    private val history: suspend (token: String?) -> HistoryPage?,
    private val latest: suspend (channelId: String) -> List<Video>?,
    private val mayGoThrough: () -> Boolean,
) {
    /** @property isMost whether it has been watched for the most part rather than only been opened */
    @Serializable
    private data class View(val id: String, val channel: String, val isMost: Boolean)

    /** Whether the channel is one of them by what it has published up to the video with [lastId]. */
    @Serializable
    private data class Check(val lastId: String, val isFavourite: Boolean)

    /**
     * @property views the last one first
     * @property checks by the names of the channels
     * @property isWhole whether all that's needed of the old history is there
     * @property next where to go on through it, null for from the beginning
     */
    @Serializable
    private data class Kept(
        val views: List<View> = emptyList(),
        val isWhole: Boolean = false,
        val next: String? = null,
        val pages: Int = 0,
        val checks: Map<String, Check> = emptyMap(),
    ) {
        val favourites: Set<String>
            get() = views.filter { it.isMost }.groupingBy { it.channel }.eachCount().filterValues { it >= ENOUGH }.keys + checks.filterValues { it.isFavourite }.keys
    }

    private val store = AccountStore(file, Kept.serializer(), Kept(), accounts, scope)
    private var going: Job? = null
    private var checking: Job? = null

    val names: StateFlow<Set<String>> = store.current.map { it.favourites }.stateIn(scope, SharingStarted.Eagerly, emptySet())

    init {
        // They belong to an account.
        scope.launch {
            accounts.map { it?.selected?.id }.distinctUntilChanged().drop(1).collectLatest {
                going?.cancel()
                checking?.cancel()
            }
        }
    }

    /** The same as [names], but waits until they're read. */
    suspend fun known(): Set<String> = store.read().favourites

    /** @param videos the beginning of the history, the last watched first */
    fun learn(videos: List<Video>) {
        val account = store.account ?: return
        scope.launch { store.edit(account) { it.copy(views = (videos.views() + it.views).last()) } }
    }

    /**
     * Looks at the channels that have published something since the last time.
     *
     * @param last the last video of each
     */
    fun check(last: List<Video>) {
        if (accounts.value?.selected == null || checking?.isActive == true || !mayGoThrough()) return
        val account = store.account ?: return
        checking = scope.launch {
            try {
                for (video in last) {
                    val channel = video.channelName ?: continue
                    val id = video.channelId ?: continue
                    if (store.read().checks[channel]?.lastId == video.id) continue
                    // It goes on the next time.
                    val videos = latest(id) ?: break
                    val check = Check(video.id, isFavourite = videos.isKeptWatching())
                    store.edit(account) { it.copy(checks = it.checks + (channel to check)) }
                    delay(PAUSE_MS)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't look at a channel: ${e.safeDescription}")
            }
        }
    }

    private fun List<Video>.isKeptWatching(): Boolean {
        val videos = filter { !it.isShorts && !it.isLive }
        // The user may not have got to the last one yet.
        val had = if (videos.firstOrNull()?.watched == null) videos.drop(1) else videos
        return had.take(LAST).count { it.isMost } >= ENOUGH
    }

    /** Looks through the old history, once. */
    fun sync() {
        if (accounts.value?.selected == null || going?.isActive == true || !mayGoThrough()) return
        val account = store.account ?: return
        going = scope.launch {
            try {
                goThrough(account)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't look through the history: ${e.safeDescription}")
            }
        }
    }

    private suspend fun goThrough(account: String) {
        var kept = store.read()
        var found = emptyList<View>()
        while (!kept.isWhole) {
            delay(PAUSE_MS)
            // It goes on the next time.
            val page = history(kept.next) ?: break
            found = found + page.videos.views()
            val pages = kept.pages + 1
            val isWhole = page.next == null || pages >= MAX_PAGES || (kept.views + found).distinctBy { it.id }.size >= MAX_VIEWS
            kept = kept.copy(isWhole = isWhole, next = page.next, pages = pages)
            if (isWhole || pages % PAGES_TO_KEEP == 0) {
                val (some, now) = found to kept
                store.edit(account) { it.copy(views = (it.views + some).last(), isWhole = now.isWhole, next = now.next, pages = now.pages) }
                found = emptyList()
                kept = kept.copy(views = (kept.views + some).last())
            }
        }
    }

    private fun List<Video>.views() = filter { !it.isShorts }.mapNotNull { video ->
        View(video.id, video.channelName ?: return@mapNotNull null, isMost = video.isMost)
    }

    private val Video.isMost get() = (watched?.share ?: 0f) >= MOST

    private fun List<View>.last() = distinctBy { it.id }.take(MAX_VIEWS)

    private companion object {
        const val TAG = "Favourites"
        const val MAX_VIEWS = 300

        /** Of so many videos, either way. */
        const val ENOUGH = 3

        /** Of the ones published. */
        const val LAST = 5
        const val MOST = 0.5f

        /** A page has two or three videos, or none at all. */
        const val MAX_PAGES = 400
        const val PAGES_TO_KEEP = 10
        const val PAUSE_MS = 150L
    }
}
