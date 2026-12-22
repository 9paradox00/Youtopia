package io.github.youtopia.ui.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.youtopia.R
import io.github.youtopia.data.Video
import io.github.youtopia.data.laterPosition
import io.github.youtopia.ui.glass.GlassCardSurface
import io.github.youtopia.ui.glass.smoothShape
import io.github.youtopia.ui.playlists.rememberVideoMenu

private val CardShape = smoothShape(28.dp)
private val ThumbnailShape = smoothShape(20.dp)

/**
 * The video on glass: its picture inset in the glass, the title and the channel under it.
 *
 * @param isInRow whether there are cards beside this one, which then all get the same height
 */
@Composable
fun VideoCard(video: Video, onClick: () -> Unit, modifier: Modifier = Modifier, isInRow: Boolean = false) {
    GlassCardSurface(
        onClick = onClick,
        onLongClick = rememberVideoMenu(video),
        longClickLabel = stringResource(R.string.video_actions),
        modifier = modifier.fillMaxWidth().padding(horizontal = if (isInRow) 6.dp else 12.dp, vertical = 6.dp),
        shape = CardShape,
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

/**
 * In one line, for lists where the order matters more than the pictures.
 *
 * @param isOpen whether it's the one being played
 * @param button at the end of the line
 */
@Composable
fun VideoRow(
    video: Video,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isOpen: Boolean = false,
    button: (@Composable () -> Unit)? = null,
) {
    GlassCardSurface(
        onClick = onClick,
        onLongClick = rememberVideoMenu(video),
        longClickLabel = stringResource(R.string.video_actions),
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp).semantics { selected = isOpen },
        shape = smoothShape(24.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (isOpen) Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)) else Modifier)
                .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Thumbnail(video, Modifier.width(136.dp).aspectRatio(16f / 9), smoothShape(16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(video.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                video.subtitle?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            button?.invoke()
        }
    }
}

@Composable
fun ShortsCard(video: Video, onClick: () -> Unit, modifier: Modifier = Modifier) {
    GlassCardSurface(
        onClick = onClick,
        onLongClick = rememberVideoMenu(video),
        longClickLabel = stringResource(R.string.video_actions),
        modifier = modifier.width(148.dp),
        shape = smoothShape(24.dp),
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
fun Thumbnail(video: Video, modifier: Modifier, shape: Shape = ThumbnailShape) {
    Box(
        modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        // Shorts come with their first frame, which is often black. Most have a picture chosen for them as well.
        val cover = remember(video.thumbnailUrl) {
            video.thumbnailUrl?.takeIf { it.endsWith(FIRST_FRAME) }?.replace(FIRST_FRAME, CHOSEN_FRAME)?.replace("/vi/", "/vi_webp/")
        }
        var hasCover by remember(cover) { mutableStateOf(cover != null) }
        AsyncImage(
            model = if (hasCover) cover else video.thumbnailUrl,
            onError = { hasCover = false },
            contentDescription = null, // the title is right below
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.Crop,
        )
        when {
            video.isLive -> Badge(stringResource(R.string.live), LiveColor)
            video.badge != null -> Badge(video.badge, Color.Black.copy(alpha = 0.6f))
        }
        // Of all the cards only the one whose video goes on is drawn anew.
        val positions = LocalWatchPositions.current
        val watched by remember(video, positions) {
            derivedStateOf { laterPosition(positions.value[video.id], video.watched)?.share?.takeIf { it > 0 } }
        }
        watched?.let { share ->
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.4f)),
            ) {
                Box(Modifier.fillMaxWidth(share).height(4.dp).background(ProgressColor, CircleShape))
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

private const val FIRST_FRAME = "/frame0.jpg"
private const val CHOSEN_FRAME = "/oar2.webp"
