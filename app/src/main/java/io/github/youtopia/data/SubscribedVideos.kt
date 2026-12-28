package io.github.youtopia.data

import android.util.Log
import java.io.File
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/**
 * What the channels the account is subscribed to have published lately. A guest has nothing of it.
 *
 * All of it is kept, so that only what's new has to be asked for. YouTube tells how old a video is only roughly and in words,
 * so of the new ones the time is taken when they're found, and only the first time, or after a while, their ages are asked for.
 *
 * To be used on the main thread, [scope] included, which outlives any screen.
 *
 * @param channels the names of all the channels: feeds don't tell more of whose a video is
 * @param uploads their videos page by page, the newest first
 * @param published told of the last video of every channel that has any recent ones
 * @param ages the same videos page by page with how old they are, null where it isn't told
 */
class SubscribedVideos(
    file: File,
    private val accounts: StateFlow<AccountState?>,
    private val scope: CoroutineScope,
    private val channels: suspend () -> List<String>,
    private val uploads: () -> Flow<List<Video>>,
    private val ages: () -> Flow<Map<String, Duration?>>,
    private val published: (List<Video>) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** @property publishedMs 0 if it isn't known, which is only so for old ones  @property shownMs when it was last in sight, 0 if it hasn't been */
    @Serializable
    private data class Upload(val video: Video, val publishedMs: Long, val shownMs: Long = 0)

    /** @property uploads the newest first  @property hasChannels whether they were kept with the ids of their channels */
    @Serializable
    private data class Kept(
        val names: Set<String> = emptySet(),
        val namesAtMs: Long = 0,
        val uploads: List<Upload> = emptyList(),
        val atMs: Long = 0,
        val hasChannels: Boolean = false,
    )

    private val store = AccountStore(file, Kept.serializer(), Kept(), accounts, scope)
    private var updating: Job? = null

    val names: Flow<Set<String>> = store.current.map { it.names }.distinctUntilChanged()

    init {
        // They belong to an account.
        scope.launch { accounts.map { it?.selected?.id }.distinctUntilChanged().drop(1).collectLatest { updating?.cancel() } }
    }

    /** The same as [names], but waits until they're read. */
    suspend fun known(): Set<String> = store.read().names

    /** All that's kept of them, the newest first. */
    suspend fun all(): List<Video> = store.read().uploads.map { it.video }

    /**
     * Those of the [favourites] that are recent enough, in the order they're to be shown in: first the ones that haven't been in
     * sight, the newest first, and then those that haven't been for longest. Of both there's one of every channel, then a second
     * one of each and so on, for a channel with many not to take the places of all the others.
     */
    suspend fun queue(favourites: Set<String>): List<Video> {
        val time = now()
        val (new, shown) = store.read().uploads
            .filter { it.publishedMs > time - RECENT_MS && it.video.channelName in favourites && !it.video.isShorts && it.video.watched == null }
            .sortedBy { it.shownMs }
            .partition { it.shownMs == 0L }
        return (new.byTurns() + shown.byTurns()).map { it.video }
    }

    private fun List<Upload>.byTurns(): List<Upload> {
        val turns = HashMap<String?, Int>()
        return map { it to turns.merge(it.video.channelName, 1, Int::plus)!! }.sortedBy { it.second }.map { it.first }
    }

    fun onShown(videoIds: Collection<String>) {
        val account = store.account ?: return
        val time = now()
        fun isNews(upload: Upload) = upload.video.id in videoIds && time - upload.shownMs !in 0..<SAME_LOOK_MS
        if (store.current.value.uploads.none(::isNews)) return
        scope.launch {
            store.edit(account) { kept -> kept.copy(uploads = kept.uploads.map { if (isNews(it)) it.copy(shownMs = time) else it }) }
        }
    }

    /** The user has subscribed to a channel, or isn't subscribed any more. */
    fun onChanged() {
        val account = store.account ?: return
        scope.launch { store.edit(account) { it.copy(namesAtMs = 0) } }
    }

    /** Looks for new ones. @return what to wait for if they're needed at once */
    fun update(): Job? {
        updating?.takeIf { it.isActive }?.let { return it }
        if (accounts.value?.selected == null) return null
        val account = store.account ?: return null
        return scope.launch {
            // Neither waits for the other: the app may be closed soon.
            launch { orNothing { learnNames(account) } }
            launch {
                orNothing { findUploads(account) }
                published(store.read().uploads.filter { it.publishedMs > now() - RECENT_MS && !it.video.isShorts }.map { it.video }.distinctBy { it.channelName })
            }
        }.also { updating = it }
    }

    private suspend fun orNothing(load: suspend () -> Unit) {
        try {
            load()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "No subscriptions: ${e.safeDescription}")
        }
    }

    private suspend fun findUploads(account: String) {
        val kept = store.read()
        val atMs = now()
        val known = kept.uploads.mapTo(HashSet()) { it.video.id }
        val isLongAgo = !kept.hasChannels || atMs - kept.atMs !in 0..<LONG_MS
        val ages = if (isLongAgo) recentAges() else emptyMap()

        val found = ArrayList<Video>()
        var pages = 0
        uploads().transformWhile { page ->
            emit(page)
            pages++
            pages < MAX_PAGES && page.none { it.id in known } && (!isLongAgo || page.any { it.id in ages })
        }.collect { page -> found += page.filter { !it.isLive } }
        if (found.isEmpty()) return

        store.edit(account) { old ->
            val olds = old.uploads.associateBy { it.video.id }
            // Below one that's known there are only older ones, which have been out of the feed for some reason.
            val firstKnown = found.indexOfFirst { it.id in olds }.let { if (it < 0) found.size else it }
            val news = found.mapIndexed { index, video ->
                olds[video.id]?.copy(video = video) ?: Upload(
                    video = video,
                    publishedMs = when {
                        isLongAgo -> ages[video.id]?.let { atMs - it.inWholeMilliseconds } ?: 0
                        index < firstKnown -> atMs
                        else -> 0
                    },
                )
            }.distinctBy { it.video.id }
            val ids = news.mapTo(HashSet()) { it.video.id }
            old.copy(uploads = (news + old.uploads.filter { it.video.id !in ids }).take(MAX_UPLOADS), atMs = atMs, hasChannels = true)
        }
    }

    /** Of the recent ones only. */
    private suspend fun recentAges(): Map<String, Duration> {
        val all = HashMap<String, Duration>()
        var pages = 0
        ages().takeWhile { page ->
            val told = page.values.filterNotNull()
            page.forEach { (id, age) -> if (age != null && age < TOLD_IN_DAYS) all[id] = age }
            pages++
            pages < MAX_AGE_PAGES && (told.isEmpty() || told.any { it < TOLD_IN_DAYS })
        }.collect { }
        // Without them old ones would pass for new.
        if (pages == 0) throw IOException("No ages")
        return all
    }

    private suspend fun learnNames(account: String) {
        if (now() - store.read().namesAtMs in 0..<DAY_MS) return
        val names = channels()
        // It's more likely that YouTube hasn't told.
        if (names.isNotEmpty()) store.edit(account) { it.copy(names = names.toSet(), namesAtMs = now()) }
    }

    private companion object {
        const val TAG = "Subscribed"
        const val DAY_MS = 24 * 60 * 60_000L
        const val RECENT_MS = 15 * DAY_MS

        /** From then on YouTube tells only the weeks: "2 weeks ago" is anything up to 20 days. */
        val TOLD_IN_DAYS = 14.days

        /** By then too many may have come for their time to be guessed. */
        const val LONG_MS = DAY_MS
        const val MAX_PAGES = 12
        const val MAX_AGE_PAGES = 25
        const val MAX_UPLOADS = 500
        const val SAME_LOOK_MS = 60_000L
    }
}

/** How old something is by what YouTube says in English, like "2 days ago" or "Streamed 3w ago". Null if it doesn't say. */
internal fun ageOf(text: String?): Duration? {
    val (count, unit) = AGE.find(text ?: return null)?.destructured ?: return null
    val one = when (unit.lowercase().let { if (it.length > 1) it.removeSuffix("s") else it }) {
        "s", "sec", "second" -> 1.seconds
        "m", "min", "minute" -> 1.minutes
        "h", "hr", "hour" -> 1.hours
        "d", "day" -> 1.days
        "w", "wk", "week" -> 7.days
        "mo", "month" -> 30.days
        else -> 365.days
    }
    return one * count.toInt()
}

private val AGE = Regex("""\b(\d{1,3})\s*(seconds?|secs?|s|minutes?|mins?|m|hours?|hrs?|h|days?|d|weeks?|wks?|w|months?|mo|years?|yrs?|y)\.?\s+ago\b""", RegexOption.IGNORE_CASE)
