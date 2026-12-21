package io.github.smarttubemobile.ui.video

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.Video
import io.github.smarttubemobile.ui.common.rememberDeviceFling
import io.github.smarttubemobile.ui.feed.VideoCard
import io.github.smarttubemobile.ui.glass.GlassSheet

/** What to watch next, over the video in full screen. */
@Composable
fun BoxScope.RelatedVideosSheet(visible: Boolean, videos: List<Video>, onVideoClick: (Video) -> Unit, onDismiss: () -> Unit) {
    GlassSheet(visible, onDismiss) {
        Text(
            stringResource(R.string.more_videos),
            Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
            style = MaterialTheme.typography.titleMedium,
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp), flingBehavior = rememberDeviceFling()) {
            items(videos, key = { it.id }) { video ->
                VideoCard(video, onClick = { onVideoClick(video) }, modifier = Modifier.width(236.dp), isInRow = true)
            }
        }
    }
}
