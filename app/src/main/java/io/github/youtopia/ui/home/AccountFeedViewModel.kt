package io.github.youtopia.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.youtopia.data.AccountRepository
import io.github.youtopia.data.Blacklist
import io.github.youtopia.data.FeedGroup
import io.github.youtopia.data.KeptFeed
import io.github.youtopia.data.Recommendations
import io.github.youtopia.data.Video
import io.github.youtopia.ui.feed.FeedPager
import io.github.youtopia.ui.feed.FeedState
import io.github.youtopia.ui.feed.FeedStatus
import io.github.youtopia.ui.feed.startingWith
import io.github.youtopia.ui.feed.videos
import io.github.youtopia.ui.feed.withOneShelf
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
 * @param blacklist what isn't to be in it
 * @param recommendations for the one that all the rules are for: they know of the [blacklist] as well. All its Shorts are in one row.
 * @param getReady told of the first video once it's there
 * @param kept see [FeedPager.load]
 * @param maxEmptyPages see [FeedPager]. The history has many of them.
 */
class AccountFeedViewModel(
    accounts: AccountRepository,
    isForShorts: Boolean = false,
    blacklist: Blacklist? = null,
    recommendations: Recommendations? = null,
    getReady: suspend (first: Video) -> Unit = {},
    kept: suspend () -> KeptFeed = { KeptFeed() },
    maxEmptyPages: Int = 3,
    source: () -> Flow<List<FeedGroup>>,
) : ViewModel() {
    val pager = FeedPager(viewModelScope, continuesShorts = isForShorts, maxEmptyPages, hasOneShelf = recommendations != null)
    val feed: StateFlow<FeedState> =
        when {
            recommendations != null -> combine(pager.state, recommendations.unwanted, recommendations.first) { state, unwanted, first ->
                state.without { it in unwanted }.startingWith(first).withOneShelf()
            }.stateIn(viewModelScope, SharingStarted.Eagerly, pager.state.value)
            blacklist != null -> combine(pager.state, blacklist.hidden) { state, hidden -> state.without { it in hidden } }
                .stateIn(viewModelScope, SharingStarted.Eagerly, pager.state.value)
            else -> pager.state
        }

    val isGuest: StateFlow<Boolean> = accounts.state
        .map { it != null && it.selected == null }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    init {
        viewModelScope.launch {
            // Not while they're from the last time: it'd only slow the new ones down.
            getReady(feed.filterNot { it.isKept }.mapNotNull { it.videos().firstOrNull() }.first())
        }
        // For good only when they can't come back.
        if (blacklist != null) viewModelScope.launch {
            combine(pager.state, blacklist.settled, ::Pair).collect { (_, settled) -> pager.remove { it in settled } }
        }
        // There may be something on the next page.
        viewModelScope.launch {
            combine(pager.state, feed, ::Pair).collect { (all, left) ->
                if (all.status == FeedStatus.HasMore && all.sections.isNotEmpty() && left.sections.isEmpty()) pager.loadMore()
            }
        }
        viewModelScope.launch {
            accounts.state.filterNotNull()
                .map { it.selected?.id }
                .distinctUntilChanged()
                .collect { pager.load(kept, rearranged = { recommendations?.rearranged(it) ?: it }, source) }
        }
    }

    fun refresh() = pager.refresh()
    fun loadMore() = pager.loadMore()
    fun retry() = pager.retry()
}
