package io.github.smarttubemobile.ui.feed

import android.util.Log
import io.github.smarttubemobile.data.FeedGroup
import io.github.smarttubemobile.data.Video
import io.github.smarttubemobile.data.isNetworkError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FeedSection(val title: String?, val videos: List<Video>) {
    val isShorts = videos.all { it.isShorts }
}

sealed interface FeedStatus {
    /** Nothing has been asked for yet. */
    data object Initial : FeedStatus
    data object Loading : FeedStatus
    data object LoadingMore : FeedStatus
    data object HasMore : FeedStatus
    data object End : FeedStatus
    /** @property isMore whether it's the next page that failed, not the first one */
    data class Error(val isNetwork: Boolean, val isMore: Boolean) : FeedStatus
}

data class FeedState(
    val sections: List<FeedSection> = emptyList(),
    val status: FeedStatus = FeedStatus.Initial,
    /** Changes when other videos come in place of the old ones, rather than after them. */
    val generation: Int = 0,
)

/**
 * Turns groups of videos into an endless feed: first the groups as they come, then the next pages of the first
 * group that has them, then of the second one and so on. No video is repeated.
 *
 * Not thread-safe: [scope] and the callers have to be on the main thread.
 */
class FeedPager(private val scope: CoroutineScope) {
    private class Continuation(val title: String?, val load: suspend () -> FeedGroup?)

    private val _state = MutableStateFlow(FeedState())
    val state = _state.asStateFlow()

    private var source: () -> Flow<List<FeedGroup>> = { error("load() hasn't been called") }
    private var job: Job? = null
    private val continuations = ArrayDeque<Continuation>()
    private val seen = HashSet<String>()
    private var lastSectionIsOpen = false

    /** Drops what's there and loads a new feed. */
    fun load(source: () -> Flow<List<FeedGroup>>) {
        this.source = source
        _state.update { FeedState(generation = it.generation + 1) }
        refresh()
    }

    /** What's there stays until the first page arrives. */
    fun refresh() = launchLoading(FeedStatus.Loading, isMore = false) {
        continuations.clear()
        seen.clear()
        var sections = emptyList<FeedSection>()
        val generation = _state.value.generation + 1
        source().collect { groups ->
            sections = sections + groups.mapNotNull(::addGroup)
            if (sections.isNotEmpty()) _state.value = FeedState(sections, FeedStatus.Loading, generation)
        }
        // With a single group its next pages belong right under it.
        lastSectionIsOpen = sections.size == 1 && continuations.size == 1
        _state.update { it.copy(sections = sections) }
    }

    fun loadMore() {
        val status = _state.value.status
        if (status != FeedStatus.HasMore && (status as? FeedStatus.Error)?.isMore != true) return

        launchLoading(FeedStatus.LoadingMore, isMore = true) {
            var emptyPages = 0
            while (continuations.isNotEmpty()) {
                val current = continuations.first()
                val page = current.load()
                val videos = page?.videos.orEmpty().filter { seen.add(it.id) }
                emptyPages = if (videos.isEmpty()) emptyPages + 1 else 0
                if (videos.isNotEmpty()) append(current.title, videos)

                continuations.removeFirst()
                val next = page?.loadMore
                // After its end a feed may start over, that is, return what's already there.
                if (next != null && emptyPages < MAX_EMPTY_PAGES) {
                    continuations.addFirst(Continuation(current.title, next))
                } else {
                    lastSectionIsOpen = false
                    emptyPages = 0
                }

                if (videos.isNotEmpty()) break
            }
        }
    }

    fun retry() {
        if ((_state.value.status as? FeedStatus.Error)?.isMore == true) loadMore() else refresh()
    }

    private fun addGroup(group: FeedGroup): FeedSection? {
        val videos = group.videos.filter { seen.add(it.id) }
        val section = FeedSection(group.title, videos)
        val isShortsShelf = videos.isNotEmpty() && section.isShorts
        if (group.loadMore != null && !isShortsShelf) {
            continuations += Continuation(group.title, group.loadMore)
        }
        return section.takeIf { videos.isNotEmpty() }
    }

    private fun append(title: String?, videos: List<Video>) {
        _state.update {
            val last = it.sections.lastOrNull()
            it.copy(
                sections = if (lastSectionIsOpen && last != null) {
                    it.sections.dropLast(1) + last.copy(videos = last.videos + videos)
                } else {
                    it.sections + FeedSection(title, videos)
                }
            )
        }
        lastSectionIsOpen = true
    }

    private fun launchLoading(status: FeedStatus, isMore: Boolean, block: suspend () -> Unit) {
        job?.cancel()
        _state.update { it.copy(status = status) }
        job = scope.launch {
            val result = try {
                block()
                if (continuations.isEmpty()) FeedStatus.End else FeedStatus.HasMore
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Couldn't load a feed", e)
                FeedStatus.Error(e.isNetworkError, isMore)
            }
            _state.update { it.copy(status = result) }
        }
    }

    private companion object {
        const val TAG = "FeedPager"
        const val MAX_EMPTY_PAGES = 3
    }
}
