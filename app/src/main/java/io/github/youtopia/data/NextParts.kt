package io.github.youtopia.data

import android.util.Log
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/**
 * What comes after the parts of series that have been watched for the most part in the last [RECENT_MS].
 *
 * To be used on the main thread, [scope] included, which outlives any screen.
 *
 * @param videos what a channel has published page by page, by its id, the newest first
 * @param uploads what's known already of the channels the user is subscribed to, the newest first
 * @param watchedAt when a video was watched here, null if it wasn't: YouTube doesn't tell when
 */
class NextParts(
    file: File,
    private val accounts: StateFlow<AccountState?>,
    private val scope: CoroutineScope,
    private val videos: (channelId: String) -> Flow<List<Video>>,
    private val uploads: suspend () -> List<Video>,
    private val watchedAt: suspend (videoId: String) -> Long?,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** @property atMs when it was watched  @property next null if there's none yet  @property askedMs when it was looked for */
    @Serializable
    private data class Begun(val video: Video, val atMs: Long, val next: Video? = null, val askedMs: Long = 0)

    /** @property seen how much of the last videos of the history has been watched, in per cent, the last one first */
    @Serializable
    private data class Kept(val begun: List<Begun> = emptyList(), val seen: Map<String, Int> = emptyMap())

    private val store = AccountStore(file, Kept.serializer(), Kept(), accounts, scope)
    private var looking: Job? = null

    init {
        // They belong to an account.
        scope.launch { accounts.map { it?.selected?.id }.distinctUntilChanged().drop(1).collectLatest { looking?.cancel() } }
    }

    /** The next parts, of what was watched last first. */
    suspend fun known(): List<Video> {
        val kept = store.read()
        val begun = kept.begun.recent()
        val had = begun.mapTo(HashSet()) { it.video.id } + kept.seen.keys
        return begun.mapNotNull { it.next }.filter { it.id !in had }.distinctBy { it.id }.take(MAX_SHOWN)
    }

    /** To be told as it goes on. */
    fun onWatched(video: Video, positionMs: Long, durationMs: Long) {
        val account = store.account ?: return
        val time = now()
        if (WatchPosition(positionMs, durationMs, time).share < MOST || video.title.isBlank()) return
        if (store.current.value.begun.any { it.video.id == video.id && time - it.atMs in 0..<SAME_MS }) return
        scope.launch {
            store.edit(account) { it.copy(begun = it.begun.with(listOf(video.copy(watched = null) to time))) }
            look(account)
        }
    }

    /** @param history the beginning of it, the last watched first */
    fun learn(history: List<Video>) {
        val account = store.account ?: return
        val time = now()
        scope.launch {
            val kept = store.read()
            fun percent(video: Video) = ((video.watched?.share ?: 0f) * 100).toInt()
            // What comes before one that hasn't changed has been watched since. The first time nothing is known.
            val new = history.indexOfFirst { kept.seen[it.id] == percent(it) }.coerceAtLeast(0)
            val watched = history.withIndex()
                .filter { (_, video) -> percent(video) >= MOST * 100 && !video.isShorts && !video.isLive }
                .mapNotNull { (index, video) -> (if (index < new) time - index else watchedAt(video.id))?.let { video.copy(watched = null) to it } }
            store.edit(account) { old ->
                val seen = LinkedHashMap<String, Int>()
                history.forEach { seen.putIfAbsent(it.id, percent(it)) }
                old.seen.forEach { (id, percent) -> seen.putIfAbsent(id, percent) }
                Kept(old.begun.with(watched), seen.entries.take(MAX_SEEN).associate { it.toPair() })
            }
            look(account)
        }
    }

    private fun look(account: String) {
        if (looking?.isActive == true) return
        looking = scope.launch {
            try {
                for (begun in store.read().begun.recent()) {
                    val time = now()
                    // It may come out within these days.
                    if (begun.next != null || time - begun.askedMs in 0..<AGAIN_MS) continue
                    val next = find(begun.video)
                    store.edit(account) { kept -> kept.copy(begun = kept.begun.map { if (it.video.id == begun.video.id) it.copy(next = next, askedMs = time) else it }) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't look for the next part: ${e.safeDescription}")
            }
        }
    }

    private suspend fun find(video: Video): Video? {
        val found = ArrayList<Video>()
        val channel = video.channelId
        if (channel != null && video.isNumbered) {
            var pages = 0
            videos(channel).transformWhile { page ->
                emit(page)
                // The later ones come before it.
                ++pages < MAX_PAGES && page.none { it.id == video.id }
            }.collect { found += it }
        } else {
            // Most videos aren't parts of anything: that isn't worth asking for.
            found += uploads().filter { it.channelName == video.channelName }
        }
        return found.partAfter(video)?.takeIf { it.watched == null }
    }

    private fun List<Begun>.recent() = filter { now() - it.atMs in 0..<RECENT_MS }.sortedByDescending { it.atMs }

    private fun List<Begun>.with(watched: List<Pair<Video, Long>>): List<Begun> {
        val old = associateBy { it.video.id }
        val new = watched.map { (video, atMs) ->
            val same = old[video.id]
            // What's playing may not tell of its channel.
            same?.copy(video = if (video.channelId != null) video else same.video, atMs = maxOf(atMs, same.atMs)) ?: Begun(video, atMs)
        }
        return (new + this).distinctBy { it.video.id }.recent().take(MAX_KEPT)
    }

    private companion object {
        const val TAG = "NextParts"
        const val RECENT_MS = 3 * 24 * 60 * 60_000L
        const val AGAIN_MS = 3 * 60 * 60_000L
        const val SAME_MS = 10 * 60_000L
        const val MOST = 0.5f

        /** Not to be a nuisance. */
        const val MAX_SHOWN = 2
        const val MAX_KEPT = 20
        const val MAX_SEEN = 200
        const val MAX_PAGES = 8
    }
}
