package io.github.youtopia.data

import android.util.Log
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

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
    private val store = AccountStore(file, MapSerializer(String.serializer(), WatchPosition.serializer()), emptyMap(), accounts, scope)

    /** Of the selected account, by the video's id. */
    val positions: StateFlow<Map<String, WatchPosition>> = store.current

    private var telling: Job? = null

    /** The ids of what the selected account, or a guest, has watched here, the last first. */
    suspend fun lastWatched(): List<String> = store.read().entries.sortedByDescending { it.value.atMs }.map { it.key }

    /** Where to go on with [video], null to start from the beginning. */
    fun resumeMs(video: Video): Long? =
        if (video.isLive || video.isShorts) null else laterPosition(positions.value[video.id], video.watched)?.resumeMs

    fun keep(videoId: String, positionMs: Long, durationMs: Long) {
        val account = store.account ?: return
        val position = WatchPosition(positionMs, durationMs, now())
        scope.launch {
            store.edit(account) { all ->
                val positions = all + (videoId to position)
                if (positions.size <= MAX_KEPT) positions else positions - positions.minBy { it.value.atMs }.key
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

    private companion object {
        const val TAG = "History"
        const val MAX_KEPT = 500
    }
}
