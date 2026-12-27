package io.github.youtopia.data

import android.util.Log
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** @property next what to ask for the next page with, null if it isn't told */
class ShortsPage(val entries: List<Entry>, val next: String?) {
    /** @property params what YouTube wants back when asked about this one */
    class Entry(val id: String, val pictureUrl: String?, val params: String = "")
}

/**
 * Shorts to go through without choosing: those from the subscriptions among the ones YouTube shows to everybody, in no
 * order. What hasn't been seen of them is kept on the device, so the next time there's something to begin with before
 * YouTube is asked for more. None comes twice.
 *
 * To be used on the main thread, [scope] included, which outlives any screen.
 *
 * @param account whose they are, once it's known
 * @param page some more that everybody gets, see [QuickRequests.page]
 * @param subscribed new ones of the account
 * @param find what one of a page is called: a page doesn't tell
 * @param usual the core's way to all of them, in case YouTube changes something about these
 * @param isUnwanted whether the user doesn't want to see it, see [Blacklist]
 */
class EndlessShorts(
    file: File,
    private val scope: CoroutineScope,
    private val account: suspend () -> String,
    private val page: suspend (token: String?) -> ShortsPage,
    private val subscribed: suspend () -> List<Video>,
    private val find: suspend (videoId: String) -> QuickVideo?,
    private val usual: () -> Flow<List<FeedGroup>>,
    private val isUnwanted: suspend (Video) -> Boolean = { false },
) {
    private val store: DataStore<Kept> = DataStoreFactory.create(
        serializer = KeptSerializer,
        corruptionHandler = ReplaceFileCorruptionHandler { Kept() },
        produceFile = { file },
    )

    /** The same as in the [store], which takes a while to get to. */
    private var kept: Kept? = null

    /** Those that come first, for them to be got ready. */
    suspend fun first(): List<Video> = unseen(kept().unseen).take(FIRST)

    /** Some at once if there are any, then more. */
    fun shorts(): Flow<List<FeedGroup>> = flow {
        val unseen = unseen(kept().unseen)
        if (unseen.isNotEmpty()) emit(listOf(FeedGroup(title = null, unseen.take(FIRST), next = null)))
        val rest = unseen.drop(FIRST)
        val others = try {
            others(isPageNeeded = rest.size < ENOUGH)
        } catch (e: IOException) {
            if (rest.isNotEmpty()) emit(listOf(FeedGroup(title = null, rest, next = null)))
            throw e
        }
        val mix = mixed(listOf(rest.shuffled()) + others)
        keep(mix)
        emit(listOf(FeedGroup(title = null, mix, ::more)))
    }

    private suspend fun others(isPageNeeded: Boolean): List<List<Video>> = coroutineScope {
        val subscriptions = async {
            try {
                unseen(subscribed()).shuffled()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The others will do.
                Log.w(TAG, "None from the subscriptions: ${e.safeDescription}")
                emptyList()
            }
        }
        val page = if (isPageNeeded) nextPage() else emptyList()
        listOf(subscriptions.await(), page)
    }

    private suspend fun more(): FeedGroup {
        val videos = nextPage()
        keep(videos)
        return FeedGroup(title = null, videos, ::more)
    }

    private suspend fun nextPage(): List<Video> = coroutineScope {
        val page = page(kept().next)
        if (page.next != null) change { it.copy(next = page.next) }
        val seen = kept().seen.toSet()
        val entries = page.entries.filter { it.id !in seen }.distinctBy { it.id }
        // Their streams come along, so it's not in vain.
        val videos = entries.map { entry -> async { find(entry.id)?.let { entry.toVideo(it) } } }.awaitAll().filterNotNull().filterNot { isUnwanted(it) }
        if (videos.isNotEmpty() || page.entries.isNotEmpty() && entries.isEmpty()) return@coroutineScope videos
        Log.w(TAG, "The usual way: ${page.entries.size} on a page")
        unseen(usual().toList().flatten().flatMap { it.videos })
    }

    private fun ShortsPage.Entry.toVideo(found: QuickVideo) =
        Video(id, found.title, found.author, found.author, pictureUrl, isShorts = true, isRecommended = true)

    private suspend fun unseen(videos: List<Video>): List<Video> = kept().seen.toSet().let { seen ->
        videos.filter { it.id !in seen && !isUnwanted(it) }.map { it.copy(isRecommended = true) }
    }

    private suspend fun keep(videos: List<Video>) = change {
        it.copy(unseen = (it.unseen + videos).filter { video -> video.id !in it.seen }.distinctBy(Video::id).take(MAX_UNSEEN))
    }

    fun onSeen(videoId: String) {
        scope.launch {
            change { kept ->
                if (kept.seen.lastOrNull() == videoId) kept
                else kept.copy(unseen = kept.unseen.filter { it.id != videoId }, seen = (kept.seen - videoId + videoId).takeLast(MAX_SEEN))
            }
        }
    }

    private suspend fun kept(): Kept {
        val account = account()
        kept?.takeIf { it.account == account }?.let { return it }
        val stored = try {
            store.data.first()
        } catch (e: IOException) {
            Log.w(TAG, "Couldn't read them: ${e.safeDescription}")
            Kept()
        }
        return (stored.takeIf { it.account == account } ?: Kept(account)).also { kept = it }
    }

    private suspend fun change(change: (Kept) -> Kept) {
        val old = kept()
        val new = change(old)
        if (new == old) return
        kept = new
        scope.launch {
            try {
                store.updateData { new }
            } catch (e: IOException) {
                Log.w(TAG, "Couldn't keep them: ${e.safeDescription}")
            }
        }
    }

    /** @property next see [ShortsPage.next]: it's good for long */
    @Serializable
    private data class Kept(
        val account: String = "",
        val next: String? = null,
        val unseen: List<Video> = emptyList(),
        val seen: List<String> = emptyList(),
    )

    private object KeptSerializer : Serializer<Kept> {
        override val defaultValue = Kept()

        override suspend fun readFrom(input: InputStream): Kept = try {
            Json.decodeFromString(input.readBytes().decodeToString())
        } catch (e: SerializationException) {
            throw CorruptionException("Not what was written", e)
        }

        override suspend fun writeTo(t: Kept, output: OutputStream) = output.write(Json.encodeToString(t).encodeToByteArray())
    }

    companion object {
        private const val TAG = "Shorts"

        /** They're got ready in advance, so they stay in their places. */
        const val FIRST = 5

        /** With so many there's no need to ask for others yet. */
        private const val ENOUGH = 15
        private const val MAX_UNSEEN = 40
        private const val MAX_SEEN = 500
    }
}
