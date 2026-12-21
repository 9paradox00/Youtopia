package io.github.smarttubemobile.ui.subscriptions

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.smarttubemobile.data.AccountRepository
import io.github.smarttubemobile.data.Channel
import io.github.smarttubemobile.data.SubscribedChannel
import io.github.smarttubemobile.data.YouTubeRepository
import io.github.smarttubemobile.data.safeDescription
import io.github.smarttubemobile.ui.feed.FeedPager
import io.github.smarttubemobile.ui.feed.videos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel as Queue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * @property channels null until they're known
 * @property selected the one whose videos are shown instead of everybody's
 * @property isOpening whether its page is on its way
 */
data class SubscribedChannelsState(
    val channels: List<SubscribedChannel>? = null,
    val selected: SubscribedChannel? = null,
    val isOpening: Boolean = false,
)

/** The channels the account is subscribed to, and the videos of one of them. */
class SubscribedChannelsViewModel(accounts: AccountRepository, private val youTube: YouTubeRepository) : ViewModel() {
    private val _state = MutableStateFlow(SubscribedChannelsState())
    val state: StateFlow<SubscribedChannelsState> = _state.asStateFlow()

    /** Of the selected channel. */
    val pager = FeedPager(viewModelScope, continuesShorts = true)

    /** The page to open: a channel along with a video of it, or null if it couldn't be found. */
    private val _found = Queue<Pair<Channel, String>?>(Queue.CONFLATED)
    val found: Flow<Pair<Channel, String>?> = _found.receiveAsFlow()

    private var loading: Job? = null
    private var opening: Job? = null

    init {
        viewModelScope.launch {
            accounts.state.filterNotNull().map { it.selected?.id }.distinctUntilChanged().collect { id ->
                select(null)
                loading?.cancel()
                _state.value = SubscribedChannelsState(channels = if (id == null) emptyList() else null)
                if (id != null) load()
            }
        }
    }

    /** What's there stays until the others arrive. */
    fun load() {
        loading?.cancel()
        loading = viewModelScope.launch {
            val channels = try {
                youTube.subscribedChannels()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The videos are there without them as well, and tell of the problem if there's one.
                Log.w(TAG, "No channels: ${e.safeDescription}")
                _state.value.channels.orEmpty()
            }
            _state.update { it.copy(channels = channels) }
        }
    }

    /** @param channel null for the videos of all of them */
    fun select(channel: SubscribedChannel?) {
        opening?.cancel()
        _state.update { state ->
            // They've been seen now.
            val channels = state.channels?.map { if (it.key == channel?.key) it.copy(hasNew = false) else it }
            state.copy(channels = channels, selected = channel, isOpening = false)
        }
        if (channel != null) pager.load { flow { emit(listOfNotNull(channel.videos())) } }
    }

    /** Finds the page of the selected channel, see [found]. */
    fun open() {
        val channel = _state.value.selected ?: return
        if (_state.value.isOpening) return
        _state.update { it.copy(isOpening = true) }
        opening = viewModelScope.launch {
            val found = try {
                youTube.findChannel(channel, pager.state.value.videos())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "No page of a channel: ${e.safeDescription}")
                null
            }
            _state.update { it.copy(isOpening = false) }
            _found.send(found)
        }
    }

    private companion object {
        const val TAG = "SubscribedChannels"
    }
}
