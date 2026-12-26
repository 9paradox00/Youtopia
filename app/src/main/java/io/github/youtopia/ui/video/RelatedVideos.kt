package io.github.youtopia.ui.video

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.youtopia.R
import io.github.youtopia.data.Video
import io.github.youtopia.ui.common.rememberDeviceFling
import io.github.youtopia.ui.feed.LookUpVisible
import io.github.youtopia.ui.feed.VideoCard
import io.github.youtopia.ui.glass.GlassSheet

/** What to watch next, over the video in full screen. */
@Composable
fun BoxScope.RelatedVideosSheet(visible: Boolean, videos: List<Video>, onVideoClick: (Video) -> Unit, onDismiss: () -> Unit) {
    // Nothing is under a camera at the side at first, and what's scrolled goes past it to the very edge.
    val cutout = WindowInsets.displayCutout.asPaddingValues()
    val direction = LocalLayoutDirection.current
    val start = cutout.calculateStartPadding(direction)
    val end = cutout.calculateEndPadding(direction)
    GlassSheet(visible, onDismiss, isWide = true) {
        Text(
            stringResource(R.string.more_videos),
            Modifier.padding(start = 24.dp + start, top = 4.dp, end = 24.dp + end, bottom = 4.dp),
            style = MaterialTheme.typography.titleMedium,
        )
        val rowState = rememberLazyListState()
        LookUpVisible(videos, rowState)
        LazyRow(
            state = rowState,
            contentPadding = PaddingValues(start = 10.dp + start, top = 6.dp, end = 10.dp + end, bottom = 6.dp),
            flingBehavior = rememberDeviceFling(),
        ) {
            items(videos, key = { it.id }) { video ->
                VideoCard(video, onClick = { onVideoClick(video) }, modifier = Modifier.width(236.dp), isInRow = true)
            }
        }
    }
}
