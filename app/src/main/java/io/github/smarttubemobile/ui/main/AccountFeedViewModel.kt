package io.github.smarttubemobile.ui.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.smarttubemobile.data.AccountRepository
import io.github.smarttubemobile.data.FeedGroup
import io.github.smarttubemobile.ui.appViewModelFactory
import io.github.smarttubemobile.ui.feed.FeedPager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** A feed that belongs to the account, so it's loaded anew whenever another one is selected. */
class AccountFeedViewModel(
    accounts: AccountRepository,
    source: () -> Flow<List<FeedGroup>>,
) : ViewModel() {
    private val pager = FeedPager(viewModelScope)
    val feed = pager.state

    val isGuest = accounts.state.map { it != null && it.selected == null }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    init {
        viewModelScope.launch {
            accounts.state.filterNotNull()
                .map { it.selected?.source?.id }
                .distinctUntilChanged()
                .collect { pager.load(source) }
        }
    }

    fun refresh() = pager.refresh()
    fun loadMore() = pager.loadMore()
    fun retry() = pager.retry()

    companion object {
        val HomeFactory = appViewModelFactory { AccountFeedViewModel(it.accounts, it.youTube::home) }
        val SubscriptionsFactory = appViewModelFactory { AccountFeedViewModel(it.accounts, it.youTube::subscriptions) }
    }
}
