package io.github.youtopia.data

import android.util.Log
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
data class HiddenVideo(val id: String, val title: String, val channel: String? = null, val thumbnailUrl: String? = null)

/** What isn't to be recommended, the last hidden first. Channels go by their names: feeds don't tell more of them. */
@Serializable
data class Hidden(val videos: List<HiddenVideo> = emptyList(), val channels: List<String> = emptyList()) {
    private val ids by lazy { videos.mapTo(HashSet()) { it.id } }
    private val names by lazy { channels.toHashSet() }

    operator fun contains(video: Video): Boolean = video.id in ids || video.channelName.let { it != null && it in names }
}

/**
 * Videos and channels the user doesn't want to be recommended. They're hidden at once and for good, but YouTube is told only
 * after the time for a change of mind: there's no way to take it back later.
 *
 * To be used on the main thread, [scope] included, which outlives any screen.
 *
 * @param waitMs how long to wait with that
 * @param tell tells YouTube, so that it recommends fewer like these
 */
class Blacklist(
    file: File,
    private val accounts: StateFlow<AccountState?>,
    private val scope: CoroutineScope,
    private val waitMs: Long = UNDO_MS + SPARE_MS,
    private val tell: suspend (Dismissal, isChannel: Boolean) -> Unit,
) {
    private val store = AccountStore(file, Hidden.serializer(), Hidden(), accounts, scope)

    /** Of the selected account. */
    val hidden: StateFlow<Hidden> = store.current

    /** The same as [hidden], but waits until it's read. */
    suspend fun known(): Hidden = store.read()

    /** Those that may still be brought back with [undo]. */
    private val waiting = MutableStateFlow(emptyMap<Any, Job>())

    /** The same as [hidden] but for those that may be brought back in a moment. */
    val settled: StateFlow<Hidden> = combine(hidden, waiting) { hidden, waiting ->
        if (waiting.isEmpty()) hidden else Hidden(hidden.videos.filter { it.id !in waiting }, hidden.channels.filter { Channel(it) !in waiting })
    }.stateIn(scope, SharingStarted.Eagerly, Hidden())

    private data class Channel(val name: String)

    init {
        // They belong to an account.
        scope.launch {
            accounts.map { it?.selected?.id }.distinctUntilChanged().drop(1).collect {
                waiting.value.values.forEach(Job::cancel)
                waiting.value = emptyMap()
            }
        }
    }

    fun hide(video: Video) {
        if (hide(video.id, video.dismissal, isChannel = false)) edit { hidden ->
            val entry = HiddenVideo(video.id, video.title, video.channelName, video.thumbnailUrl)
            hidden.copy(videos = (listOf(entry) + hidden.videos.filter { it.id != video.id }).take(MAX_VIDEOS))
        }
    }

    /** Does nothing if it isn't known whose the video is. */
    fun hideChannelOf(video: Video) {
        val name = video.channelName ?: return
        if (hide(Channel(name), video.dismissal, isChannel = true)) edit { it.copy(channels = listOf(name) + (it.channels - name)) }
    }

    /** @return false if that's on its way already */
    private fun hide(key: Any, dismissal: Dismissal?, isChannel: Boolean): Boolean {
        // A cancelled one is only on its way back.
        if (waiting.value[key]?.isActive == true) return false
        val job = scope.launch {
            delay(waitMs)
            waiting.update { it - key }
            // Without them it's only this app's business.
            if (dismissal == null || accounts.value?.selected == null) return@launch
            try {
                tell(dismissal, isChannel)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // It's hidden here all the same.
                Log.w(TAG, "YouTube doesn't know: ${e.safeDescription}")
            }
        }
        waiting.update { it + (key to job) }
        return true
    }

    /** YouTube isn't told if there's still time, see [UNDO_MS]. */
    fun undo(video: Video, isChannel: Boolean) {
        if (isChannel) removeChannel(video.channelName ?: return) else removeVideo(video.id)
    }

    fun removeVideo(id: String) =
        remove(id, isIn = { hidden -> hidden.videos.any { it.id == id } }) { hidden -> hidden.copy(videos = hidden.videos.filter { it.id != id }) }

    fun removeChannel(name: String) = remove(Channel(name), isIn = { name in it.channels }) { it.copy(channels = it.channels - name) }

    private fun remove(key: Any, isIn: (Hidden) -> Boolean, change: (Hidden) -> Hidden) {
        val job = waiting.value[key]
        job?.cancel()
        val edit = edit(change)
        if (job != null) scope.launch {
            edit?.join()
            // Until then it would pass for one of the [settled].
            hidden.first { !isIn(it) }
            // It may have been hidden again meanwhile.
            waiting.update { if (it[key] === job) it - key else it }
        }
    }

    private fun edit(change: (Hidden) -> Hidden): Job? {
        val account = store.account ?: return null
        return scope.launch { store.edit(account, change) }
    }

    companion object {
        private const val TAG = "Blacklist"

        /** How long to offer to undo it. */
        const val UNDO_MS = 6_000L

        /** For a tap at the last moment. */
        private const val SPARE_MS = 500L

        /** Older ones aren't recommended any more anyway. */
        private const val MAX_VIDEOS = 2_000
    }
}
