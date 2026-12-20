package io.github.smarttubemobile.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.smarttubemobile.data.YouTubeRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class MainViewModel : ViewModel() {
    private val repository = YouTubeRepository()

    /** Proof that the core works on the device. To be removed once there's a search screen. */
    fun logTestSearch() {
        viewModelScope.launch {
            try {
                val videos = repository.search(TEST_QUERY).flatMap { it.mediaItems.orEmpty() }
                Log.i(TAG, "Search '$TEST_QUERY': ${videos.size} items")
                videos.take(5).forEach { Log.i(TAG, "${it.videoId} | ${it.title} | ${it.secondTitle}") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Search failed", e)
            }
        }
    }

    private companion object {
        const val TAG = "CoreTest"
        const val TEST_QUERY = "big buck bunny"
    }
}
