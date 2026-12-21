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
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * What has been watched. Where each video was left is kept on this device, for every account apart and for a guest as
 * well. With an account YouTube is told of it, too: it's what its recommendations go by.
 *
 * To be used on the main thread, [scope] included, which outlives any screen.
 *
 * @param isTold whether the user wants YouTube to know
 * @param tell what tells it: it fails without an account
 */
class WatchHistory(
    file: File,
    private val accounts: StateFlow<AccountState?>,
    private val isTold: Flow<Boolean>,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
    private val tell: suspend (videoId: String, positionMs: Long) -> Unit,
) {
    private val store: DataStore<Map<String, Map<String, WatchPosition>>> = DataStoreFactory.create(
        serializer = PositionSerializer,
        corruptionHandler = ReplaceFileCorruptionHandler { emptyMap() },
        produceFile = { file },
    )

    /** Of the selected account, by the video's id. */
    val positions: StateFlow<Map<String, WatchPosition>> = combine(
        store.data.catch { e ->
            if (e !is IOException) throw e
            Log.e(TAG, "Couldn't read the positions", e)
            emit(emptyMap())
        },
        accounts.filterNotNull(),
    ) { all, state -> all[state.key].orEmpty() }.stateIn(scope, SharingStarted.Eagerly, emptyMap())

    private var telling: Job? = null

    init {
        scope.launch {
            var known = accounts.filterNotNull().first()
            accounts.filterNotNull().collect { state ->
                val gone = known.keys - state.keys
                known = state
                if (gone.isNotEmpty()) edit { it - gone }
            }
        }
    }

    /** The ids of what the selected account, or a guest, has watched here, the last first. */
    suspend fun lastWatched(): List<String> {
        val key = accounts.filterNotNull().first().key
        val all = store.data.catch { e -> if (e is IOException) emit(emptyMap()) else throw e }.first()
        return all[key].orEmpty().entries.sortedByDescending { it.value.atMs }.map { it.key }
    }

    /** Where to go on with [video], null to start from the beginning. */
    fun resumeMs(video: Video): Long? =
        if (video.isLive || video.isShorts) null else laterPosition(positions.value[video.id], video.watched)?.resumeMs

    fun keep(videoId: String, positionMs: Long, durationMs: Long) {
        val key = accounts.value?.key ?: return
        val position = WatchPosition(positionMs, durationMs, now())
        scope.launch {
            edit { all ->
                val positions = all[key].orEmpty() + (videoId to position)
                all + (key to if (positions.size <= MAX_KEPT) positions else positions - positions.minBy { it.value.atMs }.key)
            }
        }
    }

    /** Does nothing for a guest, or while it's still telling something else. */
    fun tellYouTube(videoId: String, positionMs: Long) {
        if (accounts.value?.selected == null || telling?.isActive == true) return
        telling = scope.launch {
            if (!isTold.first()) return@launch
            try {
                tell(videoId, positionMs)
                Log.d(TAG, "YouTube knows")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // It'll be told again a little later.
                Log.w(TAG, "YouTube doesn't know: ${e.safeDescription}")
            }
        }
    }

    private suspend fun edit(change: (Map<String, Map<String, WatchPosition>>) -> Map<String, Map<String, WatchPosition>>) {
        try {
            store.updateData { change(it) }
        } catch (e: IOException) {
            Log.e(TAG, "Couldn't keep a position", e)
        }
    }

    private val AccountState.key get() = selected?.id?.toString() ?: GUEST
    private val AccountState.keys get() = accounts.map { it.id.toString() }.toSet()

    private object PositionSerializer : Serializer<Map<String, Map<String, WatchPosition>>> {
        override val defaultValue = emptyMap<String, Map<String, WatchPosition>>()

        override suspend fun readFrom(input: InputStream): Map<String, Map<String, WatchPosition>> = try {
            Json.decodeFromString(input.readBytes().decodeToString())
        } catch (e: SerializationException) {
            throw CorruptionException("Not what was written", e)
        }

        override suspend fun writeTo(t: Map<String, Map<String, WatchPosition>>, output: OutputStream) =
            output.write(Json.encodeToString(t).encodeToByteArray())
    }

    private companion object {
        const val TAG = "History"
        const val GUEST = "guest"
        const val MAX_KEPT = 500
    }
}
