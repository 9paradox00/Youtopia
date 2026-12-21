package io.github.smarttubemobile.ui.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.Video
import io.github.smarttubemobile.ui.glass.GlassButtonSurface
import io.github.smarttubemobile.ui.glass.smoothShape

private val CardShape = smoothShape(28.dp)
private val ThumbnailShape = smoothShape(20.dp)

/**
 * The video on glass: its picture inset in the glass, the title and the channel under it.
 *
 * @param isInRow whether there are cards beside this one, which then all get the same height
 */
@Composable
fun VideoCard(video: Video, onClick: () -> Unit, modifier: Modifier = Modifier, isInRow: Boolean = false) {
    GlassButtonSurface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().padding(horizontal = if (isInRow) 6.dp else 12.dp, vertical = 6.dp),
        shape = CardShape,
        contentAlignment = Alignment.TopStart,
    ) {
        Column(Modifier.padding(8.dp)) {
            Thumbnail(video, Modifier.fillMaxWidth().aspectRatio(16f / 9))
            Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 10.dp, bottom = 6.dp)) {
                Text(
                    text = video.title,
                    style = MaterialTheme.typography.titleMedium,
                    minLines = if (isInRow) 2 else 1,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (video.subtitle != null || isInRow) {
                    Text(
                        text = video.subtitle.orEmpty(),
                        modifier = Modifier.padding(top = 4.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = if (isInRow) 1 else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun ShortsCard(video: Video, onClick: () -> Unit, modifier: Modifier = Modifier) {
    GlassButtonSurface(
        onClick = onClick,
        modifier = modifier.width(148.dp),
        shape = smoothShape(24.dp),
        contentAlignment = Alignment.TopStart,
    ) {
        Column(Modifier.padding(6.dp)) {
            Thumbnail(video, Modifier.fillMaxWidth().aspectRatio(9f / 16), shape = smoothShape(18.dp))
            Text(
                text = video.title,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                style = MaterialTheme.typography.bodyMedium,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Thumbnail(video: Video, modifier: Modifier, shape: Shape = ThumbnailShape) {
    Box(
        modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        AsyncImage(
            model = video.thumbnailUrl,
            contentDescription = null, // the title is right below
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.Crop,
        )
        when {
            video.isLive -> Badge(stringResource(R.string.live), LiveColor)
            video.badge != null -> Badge(video.badge, Color.Black.copy(alpha = 0.6f))
        }
        if (video.progress != null) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.4f)),
            ) {
                Box(Modifier.fillMaxWidth(video.progress).height(4.dp).background(ProgressColor, CircleShape))
            }
        }
    }
}

/** On a photo the glass would be lost: a dark capsule keeps the text readable on any picture. */
@Composable
private fun BoxScope.Badge(text: String, color: Color) {
    Text(
        text = text,
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(8.dp)
            .background(color, CircleShape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        color = Color.White,
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
    )
}

private val LiveColor = Color(0xFFD9262B)
private val ProgressColor = Color(0xFFFF3B30)
