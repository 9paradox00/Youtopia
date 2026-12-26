package io.github.youtopia.ui.shorts

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.youtopia.R
import io.github.youtopia.ui.common.CenteredMessage
import io.github.youtopia.ui.common.RetryButton
import io.github.youtopia.ui.feed.Feed
import io.github.youtopia.ui.feed.FeedState
import io.github.youtopia.ui.feed.videos
import kotlinx.coroutines.flow.StateFlow

/**
 * The way to a Short that isn't chosen.
 *
 * @property lookUp finds out in advance where to load the first ones from
 * @property prepare has one ready to be opened at once
 * @property open false if there's none yet, and [state] tells how it goes
 */
class AnyShort(val state: StateFlow<FeedState>, val lookUp: () -> Unit, val prepare: () -> Unit, val open: () -> Boolean, val retry: () -> Unit)

/** In place of the Shorts until there's one to open. @param onReady asks to open it */
@Composable
fun WaitForShort(short: AnyShort, onReady: () -> Unit, contentPadding: PaddingValues, modifier: Modifier = Modifier) {
    val state by short.state.collectAsStateWithLifecycle()
    val ready by rememberUpdatedState(onReady)
    val count = state.videos().size
    LaunchedEffect(count) { if (count > 0) ready() }
    // Only how it goes: they aren't to be seen before one is open.
    Feed(state.copy(sections = emptyList()), onVideoClick = {}, onLoadMore = {}, short.retry, modifier, contentPadding = contentPadding) {
        CenteredMessage(stringResource(R.string.feed_empty)) { RetryButton(short.retry) }
    }
}
