package io.github.youtopia.updates

import android.util.Log
import io.github.youtopia.data.safeDescription
import kotlin.time.Duration.Companion.hours
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface UpdateState {
    /** It hasn't been checked, or couldn't be, which only matters to those who have asked: see [isFailed]. */
    data class Unknown(val isFailed: Boolean = false) : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState

    /** @property isFailed whether it has been tried and didn't work out */
    data class Available(val update: AppUpdate, val isFailed: Boolean = false) : UpdateState
    data class Downloading(val update: AppUpdate, val progress: Float) : UpdateState
    data class Installing(val update: AppUpdate) : UpdateState

    /** Android has asked the user whether to install it. The question may be left without an answer. */
    data class Asking(val update: AppUpdate) : UpdateState
}

val UpdateState.update: AppUpdate?
    get() = when (this) {
        is UpdateState.Available -> update
        is UpdateState.Downloading -> update
        is UpdateState.Installing -> update
        is UpdateState.Asking -> update
        else -> null
    }

/**
 * New versions of the app itself.
 *
 * To be used on the main thread, [scope] included, which outlives any screen.
 *
 * @param installer closes the app when it's done
 */
class UpdateRepository(
    private val installed: Int,
    private val scope: CoroutineScope,
    private val latest: suspend () -> AppUpdate,
    private val installer: suspend (AppUpdate, onStep: (UpdateState) -> Unit) -> Unit,
    private val clock: TimeSource = TimeSource.Monotonic,
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Unknown())
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private var job: Job? = null
    private var checkedAt: TimeMark? = null

    /** For when the app comes to the front, which it does often. */
    fun checkIfDue() {
        if (checkedAt?.let { it.elapsedNow() < CHECK_EVERY } != true) check()
    }

    fun check() {
        if (job?.isActive == true) return
        val before = _state.value
        _state.value = UpdateState.Checking
        job = scope.launch {
            _state.value = try {
                val update = latest()
                checkedAt = clock.markNow()
                if (update.versionCode > installed) UpdateState.Available(update) else UpdateState.UpToDate
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't check for updates: ${e.safeDescription}")
                // What has been found is still there.
                before as? UpdateState.Available ?: UpdateState.Unknown(isFailed = true)
            }
        }
    }

    fun install() {
        val update = (_state.value as? UpdateState.Available)?.update ?: return
        if (job?.isActive == true) return
        _state.value = UpdateState.Downloading(update, 0f)
        job = scope.launch {
            _state.value = try {
                // The steps come from another thread, and may be late for what's been cancelled.
                installer(update) { step -> _state.update { if (it is UpdateState.Available) it else step } }
                UpdateState.UpToDate
            } catch (e: CancellationException) {
                throw e
            } catch (_: InstallDeclinedException) {
                UpdateState.Available(update)
            } catch (e: Exception) {
                Log.e(TAG, "Couldn't update to ${update.versionName}", e)
                UpdateState.Available(update, isFailed = true)
            }
        }
    }

    /** Stops the download, or stops waiting for the user's answer. Once it's being installed it's too late. */
    fun cancel() {
        val state = _state.value
        if (state !is UpdateState.Downloading && state !is UpdateState.Asking) return
        val update = state.update ?: return
        job?.cancel()
        _state.value = UpdateState.Available(update)
    }

    private companion object {
        const val TAG = "Updates"
        val CHECK_EVERY = 6.hours
    }
}
