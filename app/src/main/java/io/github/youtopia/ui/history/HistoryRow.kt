package io.github.youtopia.ui.history

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import io.github.youtopia.R
import io.github.youtopia.data.Video
import io.github.youtopia.ui.common.rememberDeviceFling
import io.github.youtopia.ui.feed.FeedState
import io.github.youtopia.ui.feed.FeedStatus
import io.github.youtopia.ui.feed.LocalWatchPositions
import io.github.youtopia.ui.feed.VideoCard
import io.github.youtopia.ui.feed.videos
import io.github.youtopia.ui.home.AccountFeedViewModel
import io.github.youtopia.ui.playlists.LocalIsInFront
import io.github.youtopia.ui.touch.felt
import io.github.youtopia.ui.video.blockTouches
import kotlinx.coroutines.delay

/** What has been watched last, in a line. The title opens all of it. Nothing at all if there's nothing. */
@Composable
fun HistoryRow(feed: FeedState, state: LazyListState, onVideoClick: (Video) -> Unit, onShowAll: () -> Unit, modifier: Modifier = Modifier) {
    val videos = remember(feed) { feed.lastWatched() }
    val isLoading = videos.isEmpty() && (feed.status == FeedStatus.Idle || feed.status == FeedStatus.Loading)
    if (videos.isEmpty() && !isLoading) return

    // Otherwise it would stay at the video it's at, with the new ones out of sight before it.
    var shownGeneration by rememberSaveable { mutableIntStateOf(feed.generation) }
    LaunchedEffect(feed.generation) {
        if (shownGeneration != feed.generation) {
            shownGeneration = feed.generation
            state.scrollToItem(0)
        }
    }

    Column(modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        Row(
            Modifier
                .padding(horizontal = 8.dp)
                .clip(CircleShape)
                .clickable(onClickLabel = stringResource(R.string.show_history), role = Role.Button, onClick = onShowAll.felt())
                .heightIn(min = 40.dp)
                .padding(start = 12.dp, end = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.history), style = MaterialTheme.typography.titleMedium)
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                Modifier.size(22.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyRow(
            state = state,
            // The cards have margins of their own.
            contentPadding = PaddingValues(horizontal = 6.dp),
            flingBehavior = rememberDeviceFling(),
            userScrollEnabled = !isLoading,
        ) {
            // Their place is kept, or the videos below would jump.
            if (isLoading) items(PLACEHOLDERS) {
                Box(Modifier.width(CardWidth).clearAndSetSemantics {}) {
                    VideoCard(Video(id = "", title = ""), onClick = {}, isInRow = true, size = 2)
                    Box(Modifier.matchParentSize().blockTouches())
                }
            } else items(videos, key = { it.id }) {
                VideoCard(it, onClick = { onVideoClick(it) }, Modifier.width(CardWidth), isInRow = true, size = 2)
            }
        }
    }
}

/** Loads the history anew once something else has been watched, as soon as the video is out of the way. */
@Composable
fun KeepHistoryFresh(viewModel: AccountFeedViewModel) {
    val positions = LocalWatchPositions.current
    val isInFront = LocalIsInFront.current
    var checkedAtMs by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(viewModel, isInFront) {
        if (!isInFront) return@LaunchedEffect
        // YouTube is told as the video is left.
        delay(TELLING_MS)
        val last = positions.value.maxByOrNull { it.value.atMs } ?: return@LaunchedEffect
        if (last.value.atMs <= checkedAtMs) return@LaunchedEffect
        checkedAtMs = System.currentTimeMillis()
        if (viewModel.feed.value.videos().firstOrNull()?.id != last.key) viewModel.refresh()
    }
}

/** Without Shorts, of which there may be dozens between two videos, unless there's nothing else. */
internal fun FeedState.lastWatched(): List<Video> {
    val videos = videos()
    return videos.filter { !it.isShorts }.ifEmpty { videos }.take(MAX_SHOWN)
}

private val CardWidth = 176.dp
private const val PLACEHOLDERS = 4
private const val MAX_SHOWN = 20
private const val TELLING_MS = 2_000L
