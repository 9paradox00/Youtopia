package io.github.smarttubemobile.ui.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.Video

@Composable
fun VideoCard(video: Video, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Thumbnail(video, Modifier.fillMaxWidth().aspectRatio(16f / 9))
        Text(
            text = video.title,
            modifier = Modifier.padding(top = 8.dp),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (video.subtitle != null) {
            Text(
                text = video.subtitle,
                modifier = Modifier.padding(top = 2.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun ShortsCard(video: Video, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .width(140.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        Thumbnail(video, Modifier.fillMaxWidth().aspectRatio(9f / 16))
        Text(
            text = video.title,
            modifier = Modifier.padding(4.dp),
            style = MaterialTheme.typography.bodyMedium,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Thumbnail(video: Video, modifier: Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        AsyncImage(
            model = video.thumbnailUrl,
            contentDescription = null, // the title is right below
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.Crop,
        )
        when {
            video.isLive -> Badge(stringResource(R.string.live), Color(0xFFCC0000))
            video.badge != null -> Badge(video.badge, Color.Black.copy(alpha = 0.75f))
        }
        if (video.progress != null) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(Color.White.copy(alpha = 0.4f)),
            ) {
                Box(Modifier.fillMaxWidth(video.progress).height(4.dp).background(Color(0xFFFF0000)))
            }
        }
    }
}

@Composable
private fun BoxScope.Badge(text: String, color: Color) {
    Text(
        text = text,
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(8.dp)
            .background(color, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        color = Color.White,
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
    )
}
