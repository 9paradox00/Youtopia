package io.github.youtopia.data

import android.util.Log
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/**
 * What the account is subscribed to, for its recommendations to begin with. A guest has nothing of it.
 *
 * To be used on the main thread, [scope] included, which outlives any screen.
 *
 * @param channels the names of all the channels: feeds don't tell more of whose a video is
 * @param latest their newest videos
 * @param opened the ids of those that have been watched here
 */
class SubscribedVideos(
    file: File,
    private val accounts: StateFlow<AccountState?>,
    private val scope: CoroutineScope,
    private val channels: suspend () -> List<String>,
    private val latest: suspend () -> List<Video>,
    private val opened: suspend () -> Set<String>,
    private val now: () -> Long = System::currentTimeMillis,
) {
    @Serializable
    private data class Kept(val names: Set<String> = emptySet(), val atMs: Long = 0)

    private val store = AccountStore(file, Kept.serializer(), Kept(), accounts, scope)
    private var learning: Job? = null

    /** Of the channels. */
    val names: StateFlow<Set<String>> = store.current.map { it.names }.stateIn(scope, SharingStarted.Eagerly, emptySet())

    /** The same as [names], but waits until they're read. */
    suspend fun known(): Set<String> = store.read().names

    /** The newest videos that haven't been begun, none if there's no telling. */
    suspend fun fresh(): List<Video> {
        if (accounts.value?.selected == null) return emptyList()
        val videos = attempt { latest() }.onFailure { Log.w(TAG, "No videos: ${it.safeDescription}") }.getOrDefault(emptyList())
        learnNames(videos)
        val opened = opened()
        return videos.filter { !it.isShorts && it.watched == null && it.id !in opened }
    }

    /** The user has subscribed to a channel, or isn't subscribed any more. */
    fun onChanged() {
        val account = store.account ?: return
        scope.launch { store.edit(account) { it.copy(atMs = 0) } }
    }

    /** Once a day, and those of the [videos] at once. */
    private fun learnNames(videos: List<Video>) {
        val account = store.account ?: return
        val found = videos.mapNotNullTo(HashSet()) { it.channelName }
        if (learning?.isActive == true) return
        learning = scope.launch {
            store.edit(account) { it.copy(names = it.names + found) }
            if (now() - store.read().atMs in 0..<DAY_MS) return@launch
            try {
                val names = channels()
                // It's more likely that YouTube hasn't told.
                if (names.isNotEmpty() && store.account == account) store.edit(account) { Kept(found + names, now()) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "No channels: ${e.safeDescription}")
            }
        }
    }

    private companion object {
        const val TAG = "Subscribed"
        const val DAY_MS = 24 * 60 * 60_000L
    }
}
