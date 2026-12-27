package io.github.youtopia.data

import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/**
 * Recommended videos that have been in sight, for a day. YouTube recommends mostly the same ones again and again, so others
 * go before these.
 *
 * To be used on the main thread, [scope] included, which outlives any screen.
 *
 * @param opened the ids of those that have been watched here
 */
class ShownVideos(
    file: File,
    accounts: StateFlow<AccountState?>,
    private val scope: CoroutineScope,
    private val opened: suspend () -> Set<String>,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** When each was seen first. */
    private val store = AccountStore(file, MapSerializer(String.serializer(), Long.serializer()), emptyMap(), accounts, scope)

    fun onShown(videoIds: Collection<String>) {
        val account = store.account ?: return
        if (videoIds.all { it in store.current.value }) return
        scope.launch {
            store.edit(account) { shown -> videoIds.associateWith { now() } + shown.filterValues(::isRecent) }
        }
    }

    /** Those that haven't been opened since, or before. */
    suspend fun unopened(): Set<String> = store.read().filterValues(::isRecent).keys - opened()

    // The clock may have been set back.
    private fun isRecent(atMs: Long) = now() - atMs in 0..<DAY_MS

    private companion object {
        const val DAY_MS = 24 * 60 * 60_000L
    }
}
