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
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * What videos are about, like "Music", for the next one to be of the same. YouTube tells it only of one video at a time, so
 * it's kept on the device, and there's a limit to how much is asked.
 *
 * To be used on the main thread, [scope] included, which outlives any screen.
 *
 * @param find the category of a video, null if YouTube doesn't tell
 */
class Categories(
    file: File,
    private val scope: CoroutineScope,
    private val find: suspend (videoId: String) -> String?,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /**
     * @property known by the ids of the videos, the last found at the end
     * @property askedMs when YouTube was asked during the last hour, once for each time
     */
    @Serializable
    private data class Kept(val known: Map<String, String> = emptyMap(), val askedMs: List<Long> = emptyList())

    private val store: DataStore<Kept> = DataStoreFactory.create(
        serializer = KeptSerializer,
        corruptionHandler = ReplaceFileCorruptionHandler { Kept() },
        produceFile = { file },
    )

    private var last: Pair<Any, Deferred<Set<String>>>? = null

    /**
     * Those of the [others] that are of the same category as the video. None if it takes too long to find out: what has been
     * found by then is for the next time. Whoever asks about the same gets the same answer, so that the player and its screen
     * have one order.
     */
    suspend fun alike(videoId: String, others: List<String>): Set<String> {
        val key = videoId to others
        last?.let { (known, answer) -> if (known == key) return answer.await() }
        val finding = scope.async { categories((listOf(videoId) + others).distinct()) }
        val answer = scope.async {
            val found = withTimeoutOrNull(WAIT_MS.milliseconds) { finding.await() }.orEmpty()
            val category = found[videoId]
            if (category == null) emptySet() else others.filterTo(HashSet()) { found[it] == category }
        }
        last = key to answer
        return answer.await()
    }

    private suspend fun categories(ids: List<String>): Map<String, String> = try {
        val known = store.data.first().known
        val found = find(reserved(ids.filter { it !in known }.take(MAX_AT_ONCE)))
        if (found.isNotEmpty()) {
            store.updateData { kept -> kept.copy(known = (kept.known + found).entries.toList().takeLast(MAX_KEPT).associate { it.toPair() }) }
        }
        known + found
    } catch (e: IOException) {
        Log.e(TAG, "Couldn't read or keep them", e)
        emptyMap()
    }

    /** As many of them as may still be asked about in this hour. */
    private suspend fun reserved(ids: List<String>): List<String> {
        if (ids.isEmpty()) return ids
        var allowed = emptyList<String>()
        store.updateData { kept ->
            val time = now()
            // The clock may have been set back.
            val recent = kept.askedMs.filter { time - it in 0..<HOUR_MS }
            allowed = ids.take((MAX_AN_HOUR - recent.size).coerceAtLeast(0))
            kept.copy(askedMs = recent + allowed.map { time })
        }
        return allowed
    }

    private suspend fun find(ids: List<String>): Map<String, String> = coroutineScope {
        val places = Semaphore(AT_ONCE)
        ids.map { id -> async { places.withPermit { attempt { find.invoke(id) } } } }.awaitAll()
            .mapIndexedNotNull { i, found ->
                found.onFailure { Log.w(TAG, "No category: ${it.safeDescription}") }.getOrNull()?.let { ids[i] to it }
            }
            .toMap()
    }

    private object KeptSerializer : Serializer<Kept> {
        override val defaultValue = Kept()

        override suspend fun readFrom(input: InputStream): Kept = try {
            Json.decodeFromString(Kept.serializer(), input.readBytes().decodeToString())
        } catch (e: SerializationException) {
            throw CorruptionException("Not what was written", e)
        }

        override suspend fun writeTo(t: Kept, output: OutputStream) =
            output.write(Json.encodeToString(Kept.serializer(), t).encodeToByteArray())
    }

    companion object {
        private const val TAG = "Categories"
        private const val HOUR_MS = 60 * 60_000L
        private const val AT_ONCE = 6
        const val WAIT_MS = 1_500L

        /** The video itself among them. */
        const val MAX_AT_ONCE = 20

        /**
         * YouTube stops answering a guest after about a thousand such requests an hour, as yt-dlp's wiki has it, and opening
         * videos takes some of them.
         */
        const val MAX_AN_HOUR = 300
        const val MAX_KEPT = 3_000
    }
}
