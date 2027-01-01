package io.github.youtopia.data

import android.util.Log
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** A page of the account's history, the last watched first. @property next what to ask for the next one with, null if there's none */
class HistoryPage(val videos: List<Video>, val next: String?)

/** @property position null if it isn't told */
@Serializable
data class LastWatched(val video: Video, val position: WatchPosition?)

/**
 * What has been watched to the end isn't to be recommended again. Not even if it's liked, until it's a year old.
 *
 * It's known of what's been watched on this device, and of the account's history. The whole of that is long and comes in small
 * pages, so it's gone through once, bit by bit, and from then on only what's new.
 *
 * To be used on the main thread, [scope] included, which outlives any screen.
 *
 * @param history a page of the account's, the first one without a token. Null if YouTube doesn't give it.
 * @param isHistoryKept whether YouTube learns of what's watched here
 * @param mayGoThrough whether the old history may be loaded now
 * @param isLiked by the user
 * @param publishedMs when it was published, null if it isn't known
 * @param learned told of what's new in the history, the last watched first
 */
class WatchedVideos(
    file: File,
    private val accounts: StateFlow<AccountState?>,
    private val scope: CoroutineScope,
    private val history: suspend (token: String?) -> HistoryPage?,
    private val isHistoryKept: Flow<Boolean>,
    private val mayGoThrough: () -> Boolean,
    private val isLiked: suspend (videoId: String) -> Boolean,
    private val publishedMs: suspend (videoId: String) -> Long?,
    private val learned: (List<Video>) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
) {
    /**
     * @property finished the last one at the end
     * @property checks of those of them that would have been recommended: whether they may be
     * @property before the last one until another was watched
     * @property top the first page of the history as it was the last time
     * @property next where to go on through the old history
     * @property pages how many of the old ones have been gone through
     */
    @Serializable
    private data class Kept(
        val finished: List<String> = emptyList(),
        val checks: Map<String, Check> = emptyMap(),
        val last: LastWatched? = null,
        val before: LastWatched? = null,
        val top: List<String> = emptyList(),
        val next: String? = null,
        val pages: Int = 0,
    )

    @Serializable
    private data class Check(val mayBeRecommended: Boolean, val atMs: Long)

    private val store = AccountStore(file, Kept.serializer(), Kept(), accounts, scope)

    /** How many have been watched to the end. */
    val count: StateFlow<Int> = store.current.map { it.finished.size }.stateIn(scope, SharingStarted.Eagerly, 0)

    /** The ids of those not to be recommended. */
    val unwanted: StateFlow<Set<String>> = store.current
        .distinctUntilChanged { old, new -> old.finished === new.finished && old.checks === new.checks }
        .map { it.unwanted }
        .stateIn(scope, SharingStarted.Eagerly, emptySet())

    /** The ids of those that may be recommended all the same. */
    val allowed: StateFlow<Set<String>> = store.current
        .distinctUntilChanged { old, new -> old.checks === new.checks }
        .map { it.allowed }
        .stateIn(scope, SharingStarted.Eagerly, emptySet())

    /** The last one watched if there's something left of it, on any device. Not if it has been watched to the end before. */
    val unfinished: StateFlow<Video?> = store.current
        .map { kept -> kept.last?.takeIf { it.isUnfinishedIn(kept) }?.let { it.video.copy(watched = it.position) } }
        .stateIn(scope, SharingStarted.Eagerly, null)

    private var syncing: Job? = null
    private var checking: Job? = null
    private val toCheck = LinkedHashSet<String>()

    init {
        // They belong to an account.
        scope.launch {
            accounts.map { it?.selected?.id }.distinctUntilChanged().collectLatest {
                syncing?.cancel()
                checking?.cancel()
                toCheck.clear()
            }
        }
    }

    /** The same as [unwanted], but waits until it's read. */
    suspend fun known(): Set<String> = store.read().unwanted

    /** The same as [allowed], but waits until it's read. */
    suspend fun knownAllowed(): Set<String> = store.read().allowed

    /** The id of what was [unfinished] when the video was opened. It's the same whether or not that one has begun to play. */
    suspend fun unfinishedBefore(videoId: String): String? {
        val kept = store.read()
        return listOfNotNull(kept.last, kept.before).firstOrNull { it.video.id != videoId }?.takeIf { it.isUnfinishedIn(kept) }?.video?.id
    }

    /** Not for Shorts and streams. */
    fun onWatched(video: Video, positionMs: Long, durationMs: Long) {
        val position = WatchPosition(positionMs, durationMs, now())
        val account = store.account ?: return
        scope.launch {
            store.edit(account) { kept ->
                // It may have been opened by its address alone.
                val last = if (video.title.isBlank()) kept.last else LastWatched(video.copy(watched = null), position)
                kept.withLast(last).with(if (position.isWatched) listOf(video.id) else emptyList())
            }
        }
    }

    /** Looks at what else the account has watched. */
    fun sync() {
        if (accounts.value?.selected == null || syncing?.isActive == true) return
        val account = store.account ?: return
        syncing = scope.launch {
            try {
                learnNew(account)
                if (mayGoThrough()) goThroughOld(account)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't look through the history: ${e.safeDescription}")
            }
        }
    }

    private suspend fun learnNew(account: String) {
        val known = store.read().top.toSet()
        val first = history(null) ?: return
        val isKept = isHistoryKept.first()
        val watched = ArrayList(first.videos)
        var page = first
        var pages = 1
        // One of them alone may have been watched again.
        while (known.isNotEmpty() && page.next != null && watched.count { it.id in known } < minOf(known.size, SURE) && pages < NEW_PAGES) {
            page = history(page.next) ?: break
            watched += page.videos
            pages++
        }
        learned(watched)
        // The first time, or after so long that the rest may as well be gone through as an old one.
        val isAnew = known.isEmpty() || pages == NEW_PAGES
        store.edit(account) { kept ->
            kept.with(watched.finished()).withLast(lastOf(kept.last, first.videos, isKept)).copy(
                top = first.videos.map { it.id }.ifEmpty { kept.top },
                next = if (isAnew) page.next else kept.next,
                pages = if (isAnew) 0 else kept.pages,
            )
        }
    }

    private suspend fun goThroughOld(account: String) {
        var kept = store.read()
        val found = ArrayList<String>()
        for (page in 1..PAGES_AT_ONCE) {
            val token = kept.next ?: break
            delay(PAUSE_MS)
            val old = history(token) ?: run {
                delay(REFUSED_MS)
                history(token)
            }
            if (old == null) Log.w(TAG, "No more of the history after ${kept.pages} pages")
            found += old?.videos.orEmpty().finished()
            // One that isn't given is tried again the next time, but not forever.
            val pages = kept.pages + if (old != null) 1 else REFUSED_PAGES
            kept = kept.copy(next = (if (old != null) old.next else token).takeIf { pages < MAX_PAGES }, pages = pages)
            if (kept.next == null || old == null || page % PAGES_TO_KEEP == 0 || page == PAGES_AT_ONCE) {
                val (next, count) = kept.next to kept.pages
                val some = found.toList()
                store.edit(account) { it.withOld(some).copy(next = next, pages = count) }
                found.clear()
            }
            if (old == null) break
        }
    }

    /** One watched on another device is only known from the history, and one just watched here may not be there yet. */
    private fun lastOf(here: LastWatched?, history: List<Video>, isKept: Boolean): LastWatched? {
        val told = history.firstOrNull { !it.isShorts && !it.isLive && it.title.isNotBlank() }?.let { LastWatched(it.copy(watched = null), it.watched) } ?: return here
        val isLaterHere = here != null && history.none { it.id == here.video.id } &&
            (!isKept || now() - (here.position?.atMs ?: 0) < TELLING_MS)
        return when {
            here == null -> told
            here.video.id == told.video.id -> LastWatched(told.video, laterPosition(here.position, told.position))
            isLaterHere -> here
            else -> told
        }
    }

    /**
     * Finds out whether these, which YouTube has recommended though they've been watched to the end, may be recommended from
     * now on.
     */
    fun check(videoIds: Collection<String>) {
        if (accounts.value?.selected == null) return
        val account = store.account ?: return
        // Of some of them only YouTube has told.
        scope.launch { store.edit(account) { it.with(videoIds.toList()) } }
        toCheck += videoIds.filter { id -> store.current.value.checks[id].let { it == null || now() - it.atMs > CHECK_AGAIN_MS } }
        if (toCheck.isEmpty() || checking?.isActive == true) return
        checking = scope.launch {
            // Not to slow down what they've come with.
            delay(CHECK_AFTER_MS)
            while (toCheck.isNotEmpty()) {
                val id = toCheck.first()
                attempt { Check(isLiked(id) && (publishedMs(id) ?: now()) < now() - YEAR_MS, now()) }
                    .onSuccess { store.edit(account) { kept -> kept.copy(checks = kept.checks + (id to it)) } }
                    .onFailure { Log.w(TAG, "No telling whether it's liked: ${it.safeDescription}") }
                toCheck -= id
            }
        }
    }

    /** It's been liked, or isn't any more. */
    fun onLikeChanged(videoId: String) {
        val account = store.account ?: return
        scope.launch { store.edit(account) { if (videoId in it.checks) it.copy(checks = it.checks - videoId) else it } }
    }

    private val Kept.unwanted get() = finished.filterTo(HashSet()) { checks[it]?.mayBeRecommended != true }
    private val Kept.allowed get() = checks.filterValues { it.mayBeRecommended }.keys

    private fun LastWatched.isUnfinishedIn(kept: Kept) = position?.isWatched != true && video.id !in kept.finished

    private fun Kept.withLast(new: LastWatched?) = copy(last = new, before = if (new?.video?.id == last?.video?.id) before else last)

    private fun Kept.with(more: List<String>): Kept {
        val new = more.toSet() - finished.toHashSet()
        return if (new.isEmpty()) this else trimmed(finished + new)
    }

    /** Before the others: they're the first to go. */
    private fun Kept.withOld(more: List<String>): Kept {
        val new = more.toSet() - finished.toHashSet()
        return if (new.isEmpty()) this else trimmed(new.reversed() + finished)
    }

    private fun Kept.trimmed(all: List<String>): Kept {
        val left = all.takeLast(MAX_FINISHED)
        return copy(finished = left, checks = if (left.size == all.size) checks else checks.filterKeys(left.toHashSet()::contains))
    }

    private fun List<Video>.finished() = filter { !it.isShorts && !it.isLive && it.watched?.isWatched == true }.map { it.id }

    private companion object {
        const val TAG = "Watched"

        const val MAX_FINISHED = 6_000

        /** As many of the known ones tell that everything before them is known, too. */
        const val SURE = 3
        const val NEW_PAGES = 30

        /** A page has two or three videos and takes a third of a second. */
        const val PAGES_AT_ONCE = 300
        const val PAGES_TO_KEEP = 15
        const val MAX_PAGES = 1_500
        const val PAUSE_MS = 150L

        /** At times YouTube refuses for a few seconds. */
        const val REFUSED_MS = 5_000L
        const val REFUSED_PAGES = 300

        const val TELLING_MS = 2 * 60_000L
        const val CHECK_AFTER_MS = 3_000L
        const val DAY_MS = 24 * 60 * 60_000L
        const val YEAR_MS = 365 * DAY_MS
        const val CHECK_AGAIN_MS = 30 * DAY_MS
    }
}
