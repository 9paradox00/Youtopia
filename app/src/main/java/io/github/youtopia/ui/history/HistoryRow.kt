package io.github.youtopia.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.youtopia.R
import io.github.youtopia.appContainer
import io.github.youtopia.data.Mark
import io.github.youtopia.data.Video
import io.github.youtopia.ui.common.rememberDeviceFling
import io.github.youtopia.ui.feed.FeedState
import io.github.youtopia.ui.feed.FeedStatus
import io.github.youtopia.ui.feed.LocalWatchPositions
import io.github.youtopia.ui.feed.VideoCard
import io.github.youtopia.ui.feed.videos
import io.github.youtopia.ui.glass.chosenColor
import io.github.youtopia.ui.home.AccountFeedViewModel
import io.github.youtopia.ui.playlists.LocalIsInFront
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.touch.felt
import io.github.youtopia.ui.video.blockTouches
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map

/** What the user may look for again. */
enum class Past(val title: Int, val showAll: Int, val empty: Int) {
    History(R.string.history, R.string.show_history, R.string.history_empty),
    Liked(R.string.liked_videos, R.string.show_liked, R.string.playlist_empty),
}

/**
 * What has been watched or liked last, in a line.
 *
 * @param shown which of the two the [feed] is of
 * @param choices what there is to choose from
 */
@Composable
fun PastRow(
    shown: Past,
    choices: List<Past>,
    onChoose: (Past) -> Unit,
    feed: FeedState,
    state: LazyListState,
    onVideoClick: (Video) -> Unit,
    onShowAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val videos = remember(feed) { feed.lastWatched() }
    val isLoading = videos.isEmpty() && (feed.status == FeedStatus.Idle || feed.status == FeedStatus.Loading)

    // Otherwise it would stay at the video it's at, with the new ones out of sight before it.
    var shownGeneration by rememberSaveable { mutableIntStateOf(feed.generation) }
    LaunchedEffect(feed.generation) {
        if (shownGeneration != feed.generation) {
            shownGeneration = feed.generation
            state.scrollToItem(0)
        }
    }

    Column(modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).selectableGroup()) {
                choices.forEach { choice -> Choice(choice, isShown = choice == shown, isAlone = choices.size == 1, Modifier.weight(1f, fill = false)) { onChoose(choice) } }
            }
            IconButton(onShowAll.felt()) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(shown.showAll), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (videos.isEmpty() && !isLoading) Text(
            // Then there's something to try again with below.
            if (feed.status is FeedStatus.Failed) "" else stringResource(shown.empty),
            Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        ) else LazyRow(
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

@Composable
private fun Choice(past: Past, isShown: Boolean, isAlone: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier
            .clip(CircleShape)
            .then(if (isShown && !isAlone) Modifier.background(chosenColor.copy(alpha = 0.12f)) else Modifier)
            .then(if (isAlone) Modifier else Modifier.selectable(isShown, role = Role.Tab, onClick = onClick.felt(Touch.Choice)))
            .heightIn(min = 40.dp)
            .padding(horizontal = 12.dp),
        Alignment.Center,
    ) {
        Text(
            stringResource(past.title),
            color = if (isShown) colors.onSurface else colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

/** Loads the liked ones anew once the user has liked another one, or doesn't like one any more. */
@Composable
fun KeepLikedFresh(viewModel: AccountFeedViewModel) {
    val marks = LocalContext.current.appContainer.marks.marks
    LaunchedEffect(viewModel) {
        marks.map { marks -> marks.filterKeys { it is Mark.VideoLike } }.distinctUntilChanged().drop(1).collectLatest {
            // YouTube has to learn of it first.
            delay(TELLING_MS)
            viewModel.refresh()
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
