package io.github.smarttubemobile.ui.channel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.smarttubemobile.data.Channel
import io.github.smarttubemobile.data.FeedGroup
import io.github.smarttubemobile.data.Mark
import io.github.smarttubemobile.data.MarkProblem
import io.github.smarttubemobile.data.MarkRepository
import io.github.smarttubemobile.data.YouTubeRepository
import io.github.smarttubemobile.data.safeDescription
import io.github.smarttubemobile.data.toAppError
import io.github.smarttubemobile.ui.feed.FeedPager
import io.github.smarttubemobile.ui.feed.FeedState
import io.github.smarttubemobile.ui.feed.FeedStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * A part of a channel, on a tab of its own.
 *
 * @property title null for the one YouTube hasn't named
 * @property hasVideos whether they're ordinary videos rather than Shorts or live streams
 */
class ChannelSection(val title: String?, val pager: FeedPager, val hasVideos: Boolean = true) {
    val feed: StateFlow<FeedState> = pager.state
    fun loadMore() = pager.loadMore()
    fun retry() = pager.retry()
}

/**
 * @property status of the sections themselves: each goes on with more videos on its own
 * @property orders what the videos in [sorted] may be sorted by, the order they're in already first. Each has the videos
 * in it once [ChannelViewModel.loadOrder] has been called.
 */
data class ChannelState(
    val sections: List<ChannelSection> = emptyList(),
    val status: FeedStatus = FeedStatus.Loading,
    val orders: List<ChannelSection> = emptyList(),
) {
    /** YouTube puts the videos right after what's live now. */
    val sorted: ChannelSection? = if (orders.isEmpty()) null else sections.firstOrNull { it.hasVideos }
}

/** @param videoId a video of the channel */
class ChannelViewModel(
    private val channel: Channel,
    private val videoId: String,
    private val youTube: YouTubeRepository,
    private val marks: MarkRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(ChannelState())
    val state: StateFlow<ChannelState> = _state.asStateFlow()

    val isSubscribed: StateFlow<Boolean> = marks.marks
        .map { it[Mark.Subscription(channel.id)] ?: channel.isSubscribed }
        .stateIn(viewModelScope, SharingStarted.Eagerly, channel.isSubscribed)

    val problems: SharedFlow<MarkProblem> = marks.problems

    private var job: Job? = null

    /** By the number of the order. */
    private var firstPages: List<(suspend () -> FeedGroup?)?> = emptyList()

    init {
        load()
        viewModelScope.launch {
            val orders = try {
                youTube.channelOrders(channel)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The videos are there as they are.
                Log.w(TAG, "No orders: ${e.safeDescription}")
                return@launch
            }
            firstPages = orders.map { it.next }
            _state.update { state -> state.copy(orders = orders.map { ChannelSection(it.title, FeedPager(viewModelScope)) }) }
        }
    }

    fun loadOrder(index: Int) {
        val page = firstPages.getOrNull(index) ?: return
        val pager = _state.value.orders[index].pager
        if (pager.state.value.status != FeedStatus.Idle) return
        pager.load { flow { emit(listOfNotNull(page()?.let { FeedGroup(null, it.videos, it.next) })) } }
    }

    fun load() {
        job?.cancel()
        job = viewModelScope.launch {
            _state.update { ChannelState(orders = it.orders) }
            val status = try {
                youTube.channel(channel.id).collect { groups ->
                    val sections = groups.filter { it.videos.isNotEmpty() }.map(::section)
                    _state.update { it.copy(sections = it.sections + sections) }
                }
                FeedStatus.End
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't load a channel: ${e.safeDescription}")
                FeedStatus.Failed(e.toAppError(), isMore = false)
            }
            _state.update { it.copy(status = status) }
        }
    }

    fun setSubscribed(isSubscribed: Boolean) = marks.setSubscribed(channel.id, videoId, isSubscribed)

    private fun section(group: FeedGroup): ChannelSection {
        val pager = FeedPager(viewModelScope, continuesShorts = true)
        // The tab has the title already.
        pager.load { flowOf(listOf(FeedGroup(null, group.videos, group.next))) }
        return ChannelSection(group.title, pager, hasVideos = !group.videos.all { it.isLive || it.isShorts })
    }

    private companion object {
        const val TAG = "Channel"
    }
}
