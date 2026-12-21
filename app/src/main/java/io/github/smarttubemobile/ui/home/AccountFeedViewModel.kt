package io.github.smarttubemobile.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.smarttubemobile.data.AccountRepository
import io.github.smarttubemobile.data.FeedGroup
import io.github.smarttubemobile.ui.feed.FeedPager
import io.github.smarttubemobile.ui.feed.FeedState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * A feed that belongs to the account, loaded anew whenever another one is selected.
 *
 * @param isForShorts whether there's nothing else in it
 */
class AccountFeedViewModel(
    accounts: AccountRepository,
    isForShorts: Boolean = false,
    source: () -> Flow<List<FeedGroup>>,
) : ViewModel() {
    val pager = FeedPager(viewModelScope, continuesShorts = isForShorts)
    val feed: StateFlow<FeedState> = pager.state

    val isGuest: StateFlow<Boolean> = accounts.state
        .map { it != null && it.selected == null }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    init {
        viewModelScope.launch {
            accounts.state.filterNotNull()
                .map { it.selected?.id }
                .distinctUntilChanged()
                .collect { pager.load(source) }
        }
    }

    fun refresh() = pager.refresh()
    fun loadMore() = pager.loadMore()
    fun retry() = pager.retry()
}
