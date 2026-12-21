package io.github.smarttubemobile.ui.downloads

import android.util.Log
import io.github.smarttubemobile.data.safeDescription
import io.github.smarttubemobile.data.toAppError
import io.github.smarttubemobile.downloads.DownloadRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Finds out what a video can be downloaded in. @param voice which sound goes with the picture, null for the author's own */
class DownloadOptionsLoader(
    private val scope: CoroutineScope,
    private val downloads: DownloadRepository,
    private val voice: suspend () -> String?,
) {
    private val _state = MutableStateFlow<OptionsState>(OptionsState.Loading)

    /** For the video last asked for. */
    val state: StateFlow<OptionsState> = _state.asStateFlow()
    private var job: Job? = null

    fun load(videoId: String) {
        job?.cancel()
        _state.value = OptionsState.Loading
        job = scope.launch {
            _state.value = try {
                OptionsState.Ready(downloads.options(videoId, voice()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Can't be downloaded: ${e.safeDescription}")
                OptionsState.Failed(e.toAppError())
            }
        }
    }

    private companion object {
        const val TAG = "DownloadOptions"
    }
}
