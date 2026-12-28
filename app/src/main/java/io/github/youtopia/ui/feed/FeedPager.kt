package io.github.youtopia.ui.feed

import android.util.Log
import io.github.youtopia.data.AppError
import io.github.youtopia.data.FeedGroup
import io.github.youtopia.data.KeptFeed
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

    /** How many places it takes. */
    val items: Int get() = if (isShorts) 1 else videos.size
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
    /** Whether the videos are from the last time, and the feed itself is still on its way. */
    val isKept: Boolean = false,
    /** Whether what was kept has stayed, and the feed comes after it. */
    val isAdded: Boolean = false,
) {
    /** Whether others are about to come in place of the videos. */
    val isRefreshing: Boolean get() = status == FeedStatus.Loading && sections.isNotEmpty() && !isKept && !isAdded
}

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

/**
 * All the Shorts in a single row after the first [VIDEOS_BEFORE_SHELF] videos, or after all of them if there are fewer.
 *
 * @param isWhole whether no others are about to come. Until then the row waits for enough of them, not to be moved down later.
 */
internal fun List<FeedSection>.withOneShelf(isWhole: Boolean = true): List<FeedSection> {
    val shelf = FeedSection(flatMap { it.videos }.filter { it.isShorts })
    if (shelf.videos.isEmpty()) return this
    val others = map { section -> FeedSection(section.videos.filter { !it.isShorts }) }.filter { it.videos.isNotEmpty() }
    var left = VIDEOS_BEFORE_SHELF
    val all = others.flatMap { section ->
        val before = section.videos.take(left)
        val isPlace = left > 0 && before.size == left
        left -= before.size
        if (isPlace) listOf(FeedSection(before), shelf, FeedSection(section.videos.drop(before.size))).filter { it.videos.isNotEmpty() } else listOf(section)
    }
    return if (left > 0 && isWhole) all + shelf else all
}

private const val VIDEOS_BEFORE_SHELF = 3

/** As many of them as there are [count] items in: a video, or a row of Shorts. */
private fun List<FeedSection>.firstItems(count: Int): List<FeedSection> {
    var left = count
    return mapNotNull { section ->
        when {
            left <= 0 -> null
            section.isShorts -> section.also { left -= it.items }
            else -> FeedSection(section.videos.take(left)).also { left -= it.items }
        }
    }
}

fun FeedState.videos(): List<Video> = sections.flatMap { it.videos }

fun FeedState.without(isUnwanted: (Video) -> Boolean): FeedState =
    if (videos().none(isUnwanted)) this
    else copy(sections = sections.map { section -> FeedSection(section.videos.filterNot(isUnwanted)) }.filter { it.videos.isNotEmpty() })

/** The same with the Shorts [withOneShelf] by what's left of the videos. Without any it isn't there: it's never the first. */
fun FeedState.withOneShelf(): FeedState =
    if (sections.all { it.isShorts }) copy(sections = emptyList()) else copy(sections = sections.withOneShelf())

/** The same with this one before all the others, wherever it was. Nothing changes while there are no others. */
fun FeedState.startingWith(video: Video?): FeedState {
    if (video == null || sections.isEmpty()) return this
    val others = without { it.id == video.id }.sections
    val next = others.firstOrNull { !it.isShorts }
    return copy(sections = listOf(FeedSection(listOf(video) + next?.videos.orEmpty())) + (others - setOfNotNull(next)))
}

/**
 * Turns groups of videos into an endless feed: first the groups as they come, then the next pages of the first group
 * that has them, then of the second one and so on. No video is shown twice.
 *
 * To be used on the main thread, [scope] included.
 *
 * @param continuesShorts whether to go on with groups of Shorts as well, rather than leave them as they come
 * @param hasOneShelf whether all the Shorts go into a single row, see [withOneShelf]
 * @param maxEmptyPages after how many pages without anything new it passes for the end
 */
class FeedPager(
    private val scope: CoroutineScope,
    private val continuesShorts: Boolean = false,
    private val maxEmptyPages: Int = MAX_EMPTY_PAGES,
    private val hasOneShelf: Boolean = false,
) {
    private val _state = MutableStateFlow(FeedState())
    val state: StateFlow<FeedState> = _state.asStateFlow()

    private var source: () -> Flow<List<FeedGroup>> = { error("load() hasn't been called") }
    private var rearranged: suspend (List<Video>) -> List<Video> = { it }
    private var job: Job? = null
    private val continuations = ArrayDeque<suspend () -> FeedGroup?>()
    /** See [onUsed]. */
    private var usedItems = 0
    private val seen = HashSet<String>()
    /** Whether next pages go into the last section rather than a new one. */
    private var lastSectionIsOpen = false

    /** One that goes on from where this one has got to, on its own. */
    fun copy(scope: CoroutineScope): FeedPager = FeedPager(scope, continuesShorts, maxEmptyPages, hasOneShelf).also {
        it.source = source
        it.continuations += continuations
        it.seen += seen
        it.lastSectionIsOpen = lastSectionIsOpen
        val status = if (continuations.isEmpty()) FeedStatus.End else FeedStatus.HasMore
        it._state.value = _state.value.copy(status = status)
    }

    /**
     * Drops what's there and loads another feed.
     *
     * @param kept what to show until it comes, from the last time
     * @param rearranged the same videos with others first, for when a [refresh] brings none
     */
    fun load(kept: suspend () -> KeptFeed = { KeptFeed() }, rearranged: suspend (List<Video>) -> List<Video> = { it }, source: () -> Flow<List<FeedGroup>>) {
        this.source = source
        this.rearranged = rearranged
        usedItems = 0
        _state.update { FeedState(generation = it.generation + 1) }
        launch(FeedStatus.Loading, isMore = false) {
            val ids = HashSet<String>()
            val feed = kept()
            val all = feed.groups.map { group -> FeedSection(group.videos.filter { ids.add(it.id) }) }
            onUsed(all.take(feed.staying).arranged(isWhole = false).sumOf { it.items })
            val sections = all.filter { it.videos.isNotEmpty() }.arranged(isWhole = false)
            if (sections.isNotEmpty()) _state.update { it.copy(sections = sections, isKept = true) }
            loadAnew()
        }
    }

    /**
     * The user sees what's there from the last time. The new videos won't take its place then but come after it, not to pull
     * it away from before the eyes.
     *
     * @param items how many have been in sight, a row of Shorts being one of them
     */
    fun onUsed(items: Int) {
        usedItems = maxOf(usedItems, items)
    }

    /**
     * Loads the feed anew. What's there stays until the first page arrives. If none does, videos from further down come to the
     * top.
     */
    fun refresh() {
        usedItems = 0
        _state.update { it.copy(isKept = false, isAdded = false) }
        val old = _state.value.generation
        launch(FeedStatus.Loading, isMore = false) {
            try {
                loadAnew()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val isRaised = _state.value.generation == old && raiseOthers()
                if (!isRaised || e.toAppError() != AppError.NoVideos) throw e
            }
        }
    }

    /** @return false if it has changed nothing */
    private suspend fun raiseOthers(): Boolean {
        val videos = _state.value.sections.filter { !it.isShorts }.flatMap { it.videos }
        val others = rearranged(videos)
        if (others == videos) return false
        _state.update { state ->
            // Some may have been removed meanwhile. Shorts stay where they are.
            val ids = state.sections.flatMapTo(HashSet()) { section -> section.videos.map { it.id } }
            val rest = others.filter { it.id in ids }.iterator()
            state.copy(
                sections = state.sections.map { if (it.isShorts) it else FeedSection(List(it.videos.size) { rest.next() }) },
                generation = state.generation + 1,
            )
        }
        return true
    }

    private suspend fun loadAnew() {
        var isFirst = true
        // Until then the old ones can be gone on with.
        fun begin() {
            if (!isFirst) return
            isFirst = false
            continuations.clear()
            seen.clear()
        }
        var sections = emptyList<FeedSection>()
        var generation = _state.value.generation + 1
        var isAdded = false
        source().collect { groups ->
            val shown = _state.value
            val isKept = isFirst && shown.isKept
            begin()
            if (isKept && usedItems > 0) {
                sections = shown.sections.firstItems(usedItems)
                generation = shown.generation
                isAdded = true
                sections.forEach { section -> section.videos.forEach { seen += it.id } }
            }
            sections = sections + groups.mapNotNull(::addGroup)
            val ready = sections.arranged(isWhole = false)
            if (ready.isNotEmpty()) _state.value = FeedState(ready, FeedStatus.Loading, generation, isAdded = isAdded)
        }
        begin()
        sections = sections.arranged()
        // With a single group its next pages belong right under it.
        lastSectionIsOpen = sections.size == 1 && continuations.size == 1
        _state.update { if (sections.isEmpty()) it.copy(sections = sections) else FeedState(sections, FeedStatus.Loading, generation, isAdded = isAdded) }
    }

    fun loadMore() {
        val status = _state.value.status
        if (status != FeedStatus.HasMore && (status as? FeedStatus.Failed)?.isMore != true) return

        launch(FeedStatus.LoadingMore, isMore = true) {
            var emptyPages = 0
            while (continuations.isNotEmpty()) {
                val page = continuations.first()()
                val videos = page?.videos.orEmpty().filter { seen.add(it.id) }
                // Those that go into the shelf add nothing at the end.
                val isLonger = videos.any { !hasOneShelf || !it.isShorts }
                emptyPages = if (isLonger) 0 else emptyPages + 1
                if (videos.isNotEmpty()) append(videos)

                continuations.removeFirst()
                val next = page?.next
                // After its end a feed may start over, that is, return what has been shown already.
                if (next != null && emptyPages < maxEmptyPages) {
                    continuations.addFirst(next)
                } else {
                    lastSectionIsOpen = false
                    emptyPages = 0
                }

                if (isLonger) break
            }
        }
    }

    fun remove(isUnwanted: (Video) -> Boolean) = _state.update { it.without(isUnwanted) }

    /** Repeats what has failed. */
    fun retry() = when {
        _state.value.isKept -> launch(FeedStatus.Loading, isMore = false) { loadAnew() }
        (_state.value.status as? FeedStatus.Failed)?.isMore == true -> loadMore()
        else -> refresh()
    }

    private fun addGroup(group: FeedGroup): FeedSection? {
        val section = FeedSection(group.videos.filter { seen.add(it.id) })
        // A shelf of Shorts goes on sideways, endlessly: not among other videos.
        if (group.next != null && (continuesShorts || !section.isShorts)) continuations += group.next
        return section.takeIf { it.videos.isNotEmpty() }
    }

    private fun List<FeedSection>.arranged(isWhole: Boolean = true) = if (hasOneShelf) withOneShelf(isWhole) else this

    private fun append(videos: List<Video>) {
        _state.update {
            val last = it.sections.lastOrNull()
            val sections = if (lastSectionIsOpen && last != null && !(hasOneShelf && last.isShorts)) {
                it.sections.dropLast(1) + last.copy(videos = last.videos + videos)
            } else {
                it.sections + FeedSection(videos)
            }
            it.copy(sections = sections.arranged())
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
                val error = e.toAppError()
                // There are some already, so it's only that no others come after them.
                FeedStatus.Failed(error, isMore || error == AppError.NoVideos && _state.value.isKept)
            }
            _state.update { it.copy(status = result) }
        }
    }

    private companion object {
        const val TAG = "Feed"
        const val MAX_EMPTY_PAGES = 3
    }
}
