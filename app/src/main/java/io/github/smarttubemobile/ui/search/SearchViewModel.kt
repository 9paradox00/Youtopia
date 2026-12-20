package io.github.smarttubemobile.ui.search

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.smarttubemobile.data.YouTubeRepository
import io.github.smarttubemobile.ui.appViewModelFactory
import io.github.smarttubemobile.ui.feed.FeedPager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class SearchViewModel(private val repository: YouTubeRepository) : ViewModel() {
    private val pager = FeedPager(viewModelScope)
    val results = pager.state

    private val _suggestions = MutableStateFlow<List<String>>(emptyList())
    val suggestions = _suggestions.asStateFlow()

    private var query: String? = null
    private var suggestionsJob: Job? = null

    /** Does nothing if it's what has been found already. */
    fun search(query: String) {
        if (query == this.query) return
        this.query = query
        pager.load { repository.search(query) }
    }

    fun suggest(text: String) {
        suggestionsJob?.cancel()
        suggestionsJob = viewModelScope.launch {
            delay(TYPING_PAUSE_MS)
            try {
                _suggestions.value = repository.suggestions(text.trim())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // One can search without them.
                Log.w(TAG, "No suggestions: ${e.javaClass.simpleName}")
            }
        }
    }

    fun loadMore() = pager.loadMore()
    fun retry() = pager.retry()

    companion object {
        private const val TAG = "Search"
        private const val TYPING_PAUSE_MS = 200L
        val Factory = appViewModelFactory { SearchViewModel(it.youTube) }
    }
}
