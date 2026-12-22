package io.github.youtopia.ui.feed

import android.util.Log
import io.github.youtopia.data.AppError
import io.github.youtopia.data.FeedGroup
import io.github.youtopia.data.Video
import io.github.youtopia.data.safeDescription
import io.github.youtopia.data.toAppError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FeedSection(val videos: List<Video>) {
    /** Shown as a row of their own. */
    val isShorts: Boolean = videos.isNotEmpty() && videos.all { it.isShorts }
}

sealed interface FeedStatus {
    /** Nothing has been asked for yet. */
    data object Idle : FeedStatus
    data object Loading : FeedStatus
    data object LoadingMore : FeedStatus
    data object HasMore : FeedStatus
    data object End : FeedStatus

    /** @property isMore whether it's a next page that failed rather than the first one */
    data class Failed(val error: AppError, val isMore: Boolean) : FeedStatus
}

data class FeedState(
    val sections: List<FeedSection> = emptyList(),
    val status: FeedStatus = FeedStatus.Idle,
    /** Changes when other videos come in place of the old ones, rather than after them. */
    val generation: Int = 0,
)

/**
 * Moves the videos that would be left alone in a row before the Shorts to after them, for there to be no holes between.
 * The last ones stay: more of them may come.
 */
internal fun List<FeedSection>.inFullRows(columns: Int): List<FeedSection> {
    val lastIndex = indexOfLast { !it.isShorts }
    var left = emptyList<Video>()
    return flatMapIndexed { index, section ->
        if (section.isShorts) return@flatMapIndexed listOf(section)
        val videos = left + section.videos
        val whole = if (index == lastIndex) videos.size else videos.size - videos.size % columns
        left = videos.drop(whole)
        if (whole > 0) listOf(FeedSection(videos.take(whole))) else emptyList()
    }
}

fun FeedState.videos(): List<Video> = sections.flatMap { it.videos }

fun FeedState.without(ids: Set<String>): FeedState =
    if (ids.isEmpty()) this
    else copy(sections = sections.map { section -> FeedSection(section.videos.filter { it.id !in ids }) }.filter { it.videos.isNotEmpty() })

/**
 * Turns groups of videos into an endless feed: first the groups as they come, then the next pages of the first group
 * that has them, then of the second one and so on. No video is shown twice.
 *
 * To be used on the main thread, [scope] included.
 *
 * @param continuesShorts whether to go on with groups of Shorts as well, rather than leave them as they come
 */
class FeedPager(private val scope: CoroutineScope, private val continuesShorts: Boolean = false) {
    private val _state = MutableStateFlow(FeedState())
    val state: StateFlow<FeedState> = _state.asStateFlow()

    private var source: () -> Flow<List<FeedGroup>> = { error("load() hasn't been called") }
    private var job: Job? = null
    private val continuations = ArrayDeque<suspend () -> FeedGroup?>()
    private val seen = HashSet<String>()
    /** Whether next pages go into the last section rather than a new one. */
    private var lastSectionIsOpen = false

    /** One that goes on from where this one has got to, on its own. */
    fun copy(scope: CoroutineScope): FeedPager = FeedPager(scope, continuesShorts).also {
        it.source = source
        it.continuations += continuations
        it.seen += seen
        it.lastSectionIsOpen = lastSectionIsOpen
        val status = if (continuations.isEmpty()) FeedStatus.End else FeedStatus.HasMore
        it._state.value = _state.value.copy(status = status)
    }

    /** Drops what's there and loads another feed. */
    fun load(source: () -> Flow<List<FeedGroup>>) {
        this.source = source
        _state.update { FeedState(generation = it.generation + 1) }
        refresh()
    }

    /** Loads the feed anew. What's there stays until the first page arrives. */
    fun refresh() = launch(FeedStatus.Loading, isMore = false) {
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
        if (status != FeedStatus.HasMore && (status as? FeedStatus.Failed)?.isMore != true) return

        launch(FeedStatus.LoadingMore, isMore = true) {
            var emptyPages = 0
            while (continuations.isNotEmpty()) {
                val page = continuations.first()()
                val videos = page?.videos.orEmpty().filter { seen.add(it.id) }
                emptyPages = if (videos.isEmpty()) emptyPages + 1 else 0
                if (videos.isNotEmpty()) append(videos)

                continuations.removeFirst()
                val next = page?.next
                // After its end a feed may start over, that is, return what has been shown already.
                if (next != null && emptyPages < MAX_EMPTY_PAGES) {
                    continuations.addFirst(next)
                } else {
                    lastSectionIsOpen = false
                    emptyPages = 0
                }

                if (videos.isNotEmpty()) break
            }
        }
    }

    fun remove(videoId: String) = _state.update { it.without(setOf(videoId)) }

    /** Repeats what has failed. */
    fun retry() {
        if ((_state.value.status as? FeedStatus.Failed)?.isMore == true) loadMore() else refresh()
    }

    private fun addGroup(group: FeedGroup): FeedSection? {
        val section = FeedSection(group.videos.filter { seen.add(it.id) })
        // A shelf of Shorts goes on sideways, endlessly: not among other videos.
        if (group.next != null && (continuesShorts || !section.isShorts)) continuations += group.next
        return section.takeIf { it.videos.isNotEmpty() }
    }

    private fun append(videos: List<Video>) {
        _state.update {
            val last = it.sections.lastOrNull()
            it.copy(
                sections = if (lastSectionIsOpen && last != null) {
                    it.sections.dropLast(1) + last.copy(videos = last.videos + videos)
                } else {
                    it.sections + FeedSection(videos)
                }
            )
        }
        lastSectionIsOpen = true
    }

    private fun launch(status: FeedStatus, isMore: Boolean, block: suspend () -> Unit) {
        job?.cancel()
        _state.update { it.copy(status = status) }
        job = scope.launch {
            val result = try {
                block()
                if (continuations.isEmpty()) FeedStatus.End else FeedStatus.HasMore
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Couldn't load a feed: ${e.safeDescription}")
                FeedStatus.Failed(e.toAppError(), isMore)
            }
            _state.update { it.copy(status = result) }
        }
    }

    private companion object {
        const val TAG = "Feed"
        const val MAX_EMPTY_PAGES = 3
    }
}
