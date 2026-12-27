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
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * A file that keeps something for every account apart, and for a guest as well. What was kept for an account goes along
 * with it.
 *
 * @param empty what there is until something has been kept
 */
class AccountStore<T : Any>(
    file: File,
    serializer: KSerializer<T>,
    private val empty: T,
    private val accounts: StateFlow<AccountState?>,
    scope: CoroutineScope,
) {
    private val store: DataStore<Map<String, T>> = DataStoreFactory.create(
        serializer = MapFileSerializer(MapSerializer(String.serializer(), serializer)),
        corruptionHandler = ReplaceFileCorruptionHandler { emptyMap() },
        produceFile = { file },
    )

    private val all: Flow<Map<String, T>> = store.data.catch { e ->
        if (e !is IOException) throw e
        Log.e(TAG, "Couldn't read ${file.name}", e)
        emit(emptyMap())
    }

    /** Of the selected account, [empty] until it's read. */
    val current: StateFlow<T> = combine(all, accounts.filterNotNull()) { all, state -> all[state.key] ?: empty }
        .stateIn(scope, SharingStarted.Eagerly, empty)

    init {
        scope.launch {
            var known = accounts.filterNotNull().first()
            accounts.filterNotNull().collect { state ->
                val gone = known.keys - state.keys
                known = state
                if (gone.isNotEmpty()) update { it - gone }
            }
        }
    }

    /** The same as [current], but waits until it's read. */
    suspend fun read(): T {
        val key = accounts.filterNotNull().first().key
        return all.first()[key] ?: empty
    }

    /** The one selected, to be given to [edit]: by then it may be another one. Null until it's known. */
    val account: String? get() = accounts.value?.key

    suspend fun edit(account: String, change: (T) -> T) = update { all ->
        val old = all[account] ?: empty
        val new = change(old)
        if (new == old) all else all + (account to new)
    }

    private suspend fun update(change: (Map<String, T>) -> Map<String, T>) {
        try {
            store.updateData { change(it) }
        } catch (e: IOException) {
            Log.e(TAG, "Couldn't keep it", e)
        }
    }

    private val AccountState.key get() = selected?.id?.toString() ?: GUEST
    private val AccountState.keys get() = accounts.map { it.id.toString() }.toSet()

    private class MapFileSerializer<T>(private val serializer: KSerializer<Map<String, T>>) : Serializer<Map<String, T>> {
        override val defaultValue = emptyMap<String, T>()

        override suspend fun readFrom(input: InputStream): Map<String, T> = try {
            Json.decodeFromString(serializer, input.readBytes().decodeToString())
        } catch (e: SerializationException) {
            throw CorruptionException("Not what was written", e)
        }

        override suspend fun writeTo(t: Map<String, T>, output: OutputStream) =
            output.write(Json.encodeToString(serializer, t).encodeToByteArray())
    }

    companion object {
        private const val TAG = "AccountStore"
        const val GUEST = "guest"
    }
}
