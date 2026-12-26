package io.github.youtopia.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.youtopia.data.AccountRepository
import io.github.youtopia.data.DismissedVideos
import io.github.youtopia.data.FeedGroup
import io.github.youtopia.data.Video
import io.github.youtopia.ui.feed.FeedPager
import io.github.youtopia.ui.feed.FeedState
import io.github.youtopia.ui.feed.videos
import io.github.youtopia.ui.feed.without
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch


/**
 * A feed that belongs to the account, loaded anew whenever another one is selected.
 *
 * @param isForShorts whether there's nothing else in it
 * @param getReady told of the first video once it's there
 * @param kept see [FeedPager.load]
 */
class AccountFeedViewModel(
    accounts: AccountRepository,
    isForShorts: Boolean = false,
    dismissed: DismissedVideos? = null,
    getReady: suspend (first: Video) -> Unit = {},
    kept: suspend () -> List<FeedGroup> = { emptyList() },
    source: () -> Flow<List<FeedGroup>>,
) : ViewModel() {
    val pager = FeedPager(viewModelScope, continuesShorts = isForShorts)
    val feed: StateFlow<FeedState> =
        if (dismissed == null) pager.state
        else combine(pager.state, dismissed.hidden) { state, hidden -> state.without(hidden) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, pager.state.value)

    val isGuest: StateFlow<Boolean> = accounts.state
        .map { it != null && it.selected == null }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    init {
        viewModelScope.launch {
            // Not while they're from the last time: it'd only slow the new ones down.
            getReady(pager.state.filterNot { it.isKept }.mapNotNull { it.videos().firstOrNull() }.first())
        }
        // For good only when they can't come back.
        if (dismissed != null) viewModelScope.launch {
            combine(pager.state, dismissed.told) { state, told -> state.videos().map { it.id }.filter { it in told } }
                .collect { it.forEach(pager::remove) }
        }
        viewModelScope.launch {
            accounts.state.filterNotNull()
                .map { it.selected?.id }
                .distinctUntilChanged()
                .collect { pager.load(kept, source) }
        }
    }

    fun refresh() = pager.refresh()
    fun loadMore() = pager.loadMore()
    fun retry() = pager.retry()
}
