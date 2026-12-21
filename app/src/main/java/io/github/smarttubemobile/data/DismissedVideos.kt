package io.github.smarttubemobile.data

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Recommended videos the user isn't interested in. They're hidden at once, but YouTube is told only after the time for
 * a change of mind: there's no way to take it back later.
 *
 * To be used on the main thread, [scope] included.
 *
 * @param tell tells YouTube
 * @param onFailed when it couldn't be told, which brings the video back
 */
class DismissedVideos(
    accounts: StateFlow<AccountState?>,
    private val scope: CoroutineScope,
    private val tell: suspend (Dismissal) -> Unit,
    private val onFailed: () -> Unit,
) {
    private val _hidden = MutableStateFlow(emptySet<String>())

    /** The ids of all of them. */
    val hidden: StateFlow<Set<String>> = _hidden.asStateFlow()

    private val _told = MutableStateFlow(emptySet<String>())

    /** Those that won't come back. */
    val told: StateFlow<Set<String>> = _told.asStateFlow()

    private val waiting = HashMap<String, Job>()

    init {
        // They belong to an account.
        scope.launch {
            accounts.map { it?.selected?.id }.distinctUntilChanged().collect {
                waiting.values.forEach(Job::cancel)
                waiting.clear()
                _hidden.value = emptySet()
                _told.value = emptySet()
            }
        }
    }

    fun dismiss(video: Video) {
        val dismissal = video.dismissal ?: return
        if (video.id in _hidden.value) return
        _hidden.update { it + video.id }
        waiting[video.id] = scope.launch {
            delay(UNDO_MS + SPARE_MS)
            waiting -= video.id
            try {
                tell(dismissal)
                _told.update { it + video.id }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't dismiss a video: ${e.safeDescription}")
                _hidden.update { it - video.id }
                onFailed()
            }
        }
    }

    /** Has an effect for [UNDO_MS] only. */
    fun undo(videoId: String) {
        waiting.remove(videoId)?.cancel() ?: return
        _hidden.update { it - videoId }
    }

    companion object {
        private const val TAG = "Dismissed"

        /** How long to offer to undo it. */
        const val UNDO_MS = 6_000L

        /** For a tap at the last moment. */
        private const val SPARE_MS = 500L
    }
}
