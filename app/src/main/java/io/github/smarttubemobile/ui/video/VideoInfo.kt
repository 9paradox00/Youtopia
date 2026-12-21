package io.github.smarttubemobile.ui.video

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.Video
import io.github.smarttubemobile.data.VideoDetails
import io.github.smarttubemobile.ui.common.rememberDeviceFling
import io.github.smarttubemobile.ui.feed.VideoCard
import io.github.smarttubemobile.ui.glass.GlassSurface
import io.github.smarttubemobile.ui.glass.glassContent

/** The title and the channel. */
@Composable
fun VideoHeading(video: Video, modifier: Modifier = Modifier) {
    SelectionContainer(modifier) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                video.title,
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium),
            )
            video.subtitle?.let {
                Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/**
 * All there is under the player, or beside it: what the video is about, the comments, and what to watch next.
 *
 * @param details null until loaded
 * @param heading null if it's elsewhere
 */
@Composable
fun VideoInfo(
    details: VideoDetails?,
    comments: CommentsPager?,
    onComments: () -> Unit,
    onVideoClick: (Video) -> Unit,
    gridState: LazyGridState,
    modifier: Modifier = Modifier,
    heading: (@Composable () -> Unit)? = null,
) {
    val fullWidth: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val hasColumns = maxWidth >= MinCardWidth * 2 + 12.dp
        // Cards beside each other are as far apart as those one under another.
        val side = if (hasColumns) 6.dp else 0.dp
        LazyVerticalGrid(
            columns = GridCells.Adaptive(MinCardWidth),
            modifier = Modifier.glassContent(),
            state = gridState,
            contentPadding = PaddingValues(
                start = side, end = side, top = 4.dp,
                bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
            ),
            flingBehavior = rememberDeviceFling(),
        ) {
            heading?.let { item(key = "heading", span = fullWidth) { it() } }
            if (details == null) {
                item(key = "loading", span = fullWidth) {
                    Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularWavyProgressIndicator() }
                }
                return@LazyVerticalGrid
            }
            details.description?.let { text ->
                item(key = "description", span = fullWidth) { Description(text, Modifier.padding(horizontal = 12.dp - side, vertical = 6.dp)) }
            }
            if (comments != null) {
                item(key = "comments", span = fullWidth) {
                    CommentsCard(comments, onComments, Modifier.padding(horizontal = 12.dp - side, vertical = 6.dp))
                }
            }
            items(details.related, key = { "video ${it.id}" }, contentType = { "video" }) {
                VideoCard(it, onClick = { onVideoClick(it) }, isInRow = hasColumns)
            }
        }
    }
}

/** Only its beginning until it's tapped. */
@Composable
private fun Description(text: String, modifier: Modifier) {
    var isExpanded by rememberSaveable { mutableStateOf(false) }
    var isLong by remember { mutableStateOf(false) }
    GlassSurface(modifier.fillMaxWidth()) {
        Column(
            Modifier
                .fillMaxWidth()
                .then(if (isLong || isExpanded) Modifier.clickable { isExpanded = !isExpanded } else Modifier)
                .animateContentSize()
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            if (isExpanded) {
                SelectionContainer { Text(text, style = MaterialTheme.typography.bodyMedium) }
            } else {
                Text(
                    // An empty line would take one of the two.
                    remember(text) { text.replace(EmptyLines, "\n") },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { isLong = it.hasVisualOverflow },
                )
            }
            if (isLong || isExpanded) MoreLabel(isExpanded, Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
fun MoreLabel(isExpanded: Boolean, modifier: Modifier = Modifier) = Text(
    stringResource(if (isExpanded) R.string.show_less else R.string.show_more),
    modifier,
    color = MaterialTheme.colorScheme.primary,
    style = MaterialTheme.typography.labelLarge,
)

private val EmptyLines = Regex("\n\\s*\n")
private val MinCardWidth = 320.dp
