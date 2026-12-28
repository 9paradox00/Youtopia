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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** @property staying how many of the first groups are still new enough to stay when the feed itself comes, seen or not */
data class KeptFeed(val groups: List<FeedGroup> = emptyList(), val staying: Int = 0)

/**
 * The beginning of the home feed as it was the last time, for there to be something to watch before YouTube answers.
 *
 * To be used on the main thread, [scope] included, which outlives any screen.
 *
 * @param account whose it is, once it's known
 */
class KeptHome(
    file: File,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
    private val account: suspend () -> String,
) {
    private val store: DataStore<Kept> = DataStoreFactory.create(
        serializer = KeptSerializer,
        corruptionHandler = ReplaceFileCorruptionHandler { Kept() },
        produceFile = { file },
    )

    /** Empty if there's none, or if it's of another account. */
    suspend fun feed(): KeptFeed {
        val kept = try {
            store.data.first()
        } catch (e: IOException) {
            Log.w(TAG, "Couldn't read it: ${e.safeDescription}")
            return KeptFeed()
        }
        if (kept.account != account()) return KeptFeed()
        val groups = kept.groups.map { group -> FeedGroup(title = null, group.map { it.video.copy(dismissal = it.dismissal, isRecommended = true) }, next = null) }
        // The clock may have been set back.
        return KeptFeed(groups, staying = if (now() - kept.atMs in 0..<RECENT_MS) groups.size else 0)
    }

    /** The same [feed], the beginning of which is kept as it comes. */
    fun keeping(feed: Flow<List<FeedGroup>>): Flow<List<FeedGroup>> = flow {
        val account = account()
        var groups = emptyList<List<KeptVideo>>()
        var count = 0
        feed.collect { new ->
            emit(new)
            if (count >= MAX_KEPT) return@collect
            // By the next time it'll be over.
            val videos = new.map { group -> group.videos.filter { !it.isLive }.map { KeptVideo(it.copy(dismissal = null, isRecommended = false), it.dismissal) } }
            groups = groups + videos.filter { it.isNotEmpty() }
            count = groups.sumOf { it.size }
            if (count > 0) edit { Kept(account, groups.first(MAX_KEPT), now()) }
        }
    }

    private fun edit(change: (Kept) -> Kept) {
        scope.launch {
            try {
                store.updateData { change(it) }
            } catch (e: IOException) {
                Log.w(TAG, "Couldn't keep it: ${e.safeDescription}")
            }
        }
    }

    /** As many of the groups as there are [count] videos in. */
    private fun List<List<KeptVideo>>.first(count: Int): List<List<KeptVideo>> {
        var left = count
        return mapNotNull { group -> group.take(left).also { left -= it.size }.takeIf { it.isNotEmpty() } }
    }

    @Serializable
    private data class Kept(val account: String = "", val groups: List<List<KeptVideo>> = emptyList(), val atMs: Long = 0)

    /** A video doesn't take its dismissal along by itself. */
    @Serializable
    private data class KeptVideo(val video: Video, val dismissal: Dismissal? = null)

    private object KeptSerializer : Serializer<Kept> {
        override val defaultValue = Kept()

        override suspend fun readFrom(input: InputStream): Kept = try {
            Json.decodeFromString(input.readBytes().decodeToString())
        } catch (e: SerializationException) {
            throw CorruptionException("Not what was written", e)
        }

        override suspend fun writeTo(t: Kept, output: OutputStream) = output.write(Json.encodeToString(t).encodeToByteArray())
    }

    private companion object {
        const val TAG = "Home"

        /** For there to be enough of those that haven't been in sight yet. */
        const val MAX_KEPT = 60

        /** After that others are likely to be of more interest. */
        const val RECENT_MS = 3 * 60 * 60_000L
    }
}
