package io.github.youtopia.ui.search

import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.youtopia.data.Channel
import io.github.youtopia.data.YouTubeRepository
import io.github.youtopia.data.safeDescription
import io.github.youtopia.ui.feed.FeedPager
import io.github.youtopia.ui.feed.FeedState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Kept through the app being closed in the background: the query and whether it's being edited.
 *
 * @param channel the only one to search in, null for all of YouTube
 */
class SearchViewModel(
    private val youTube: YouTubeRepository,
    private val saved: SavedStateHandle,
    private val channel: Channel? = null,
) : ViewModel() {
    private val pager = FeedPager(viewModelScope)
    val results: StateFlow<FeedState> = pager.state

    /** What the results are for, null before the first search. */
    val query: StateFlow<String?> = saved.getStateFlow(QUERY, null)

    /** Whether suggestions are shown rather than results. */
    val isEditing: StateFlow<Boolean> = saved.getStateFlow(EDITING, true)

    private val typed = MutableStateFlow<String?>(null)
    private val _suggestions = MutableStateFlow<List<String>>(emptyList())
    val suggestions: StateFlow<List<String>> = _suggestions.asStateFlow()

    private val _past = MutableStateFlow<List<String>>(emptyList())

    /** What was searched for before, the last one first. Only for all of YouTube. */
    val past: StateFlow<List<String>> = _past.asStateFlow()

    init {
        query.value?.let(::load)
        // There are none for a single channel.
        if (channel == null) viewModelScope.launch {
            typed.collectLatest { text ->
                if (text == null) return@collectLatest
                if (text.isBlank()) {
                    _suggestions.value = emptyList()
                    _past.value = youTube.pastSearches()
                    return@collectLatest
                }
                delay(TYPING_PAUSE_MS)
                try {
                    _suggestions.value = youTube.suggestions(text.trim())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // One can search without them.
                    Log.w(TAG, "No suggestions: ${e.safeDescription}")
                }
            }
        }
    }

    /** The text in the search field has changed, or editing has started with it. */
    fun onTextChanged(text: String) {
        typed.value = text
    }

    fun startEditing() {
        saved[EDITING] = true
    }

    /** Shows the results for [text], unless it's blank. */
    fun submit(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        saved[EDITING] = false
        if (trimmed == query.value) return
        saved[QUERY] = trimmed
        load(trimmed)
    }

    fun forget(search: String) = changePast { youTube.forgetSearch(search) }

    fun forgetAll() = changePast { youTube.forgetSearches() }

    private fun changePast(change: suspend () -> Unit) {
        viewModelScope.launch {
            change()
            _past.value = youTube.pastSearches()
        }
    }

    fun loadMore() = pager.loadMore()
    fun retry() = pager.retry()

    private fun load(query: String) = pager.load { if (channel == null) youTube.search(query) else youTube.searchChannel(channel, query) }

    private companion object {
        const val TAG = "Search"
        const val QUERY = "query"
        const val EDITING = "editing"
        const val TYPING_PAUSE_MS = 200L
    }
}
