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
 * @param size how small it is: 1 is the usual one, 2 and 3 are for as many in a phone's width
 */
@Composable
fun VideoCard(video: Video, onClick: () -> Unit, modifier: Modifier = Modifier, isInRow: Boolean = false, size: Int = 1) {
    val type = MaterialTheme.typography
    val gap = if (size == 3) 3.dp else 6.dp
    GlassCardSurface(
        onClick = onClick,
        onLongClick = rememberVideoMenu(video),
        longClickLabel = stringResource(R.string.video_actions),
        modifier = modifier.fillMaxWidth().padding(horizontal = if (isInRow) gap else 12.dp, vertical = gap),
        shape = when (size) {
            1 -> CardShape
            2 -> smoothShape(22.dp)
            else -> smoothShape(18.dp)
        },
    ) {
        Column(Modifier.padding(if (size == 1) 8.dp else 5.dp)) {
            Thumbnail(
                video,
                Modifier.fillMaxWidth().aspectRatio(16f / 9),
                when (size) {
                    1 -> ThumbnailShape
                    2 -> smoothShape(17.dp)
                    else -> smoothShape(13.dp)
                },
                isSmall = size == 3,
            )
            val side = if (size == 1) 8.dp else 5.dp
            Column(Modifier.padding(start = side, end = side, top = if (size == 1) 10.dp else 6.dp, bottom = if (size == 1) 6.dp else 3.dp)) {
                Text(
                    text = video.title,
                    style = when (size) {
                        1 -> type.titleMedium
                        2 -> type.titleSmall
                        else -> type.labelMedium
                    },
                    minLines = if (isInRow) 2 else 1,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                // There's only room for whose it is.
                val subtitle = if (size == 3) video.author ?: video.subtitle?.substringBefore(" • ") else video.subtitle
                if (subtitle != null || isInRow) {
                    Text(
                        text = subtitle.orEmpty(),
                        modifier = Modifier.padding(top = if (size == 1) 4.dp else 2.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = when (size) {
                            1 -> type.bodyMedium
                            2 -> type.bodySmall
                            else -> type.labelSmall
                        },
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
fun Thumbnail(video: Video, modifier: Modifier, shape: Shape = ThumbnailShape, isSmall: Boolean = false) {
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
        // Of all the cards only the one whose video goes on is drawn anew.
        val positions = LocalWatchPositions.current
        val watched by remember(video, positions) {
            derivedStateOf { laterPosition(positions.value[video.id], video.watched)?.share?.takeIf { it > 0 } }
        }
        when {
            video.isLive -> Badge(stringResource(R.string.live), LiveColor, isSmall, isOverLine = watched != null)
            video.badge != null -> Badge(video.badge, Color.Black.copy(alpha = 0.6f), isSmall, isOverLine = watched != null)
        }
        watched?.let { share ->
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = LineTop - LineHeight)
                    .height(LineHeight)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.4f)),
            ) {
                Box(Modifier.fillMaxWidth(share).height(LineHeight).background(ProgressColor, CircleShape))
            }
        }
    }
}

/** On a photo the glass would be lost: a dark capsule keeps the text readable on any picture. */
@Composable
private fun BoxScope.Badge(text: String, color: Color, isSmall: Boolean, isOverLine: Boolean) {
    Text(
        text = text,
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(if (isSmall) 4.dp else 8.dp)
            .padding(bottom = if (!isOverLine) 0.dp else if (isSmall) LineTop - 1.dp else LineTop - 4.dp)
            .background(color, CircleShape)
            .padding(horizontal = if (isSmall) 5.dp else 8.dp, vertical = if (isSmall) 1.dp else 3.dp),
        color = Color.White,
        style = if (isSmall) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
        maxLines = 1,
    )
}

private val LiveColor = Color(0xFFD9262B)
private val ProgressColor = Color(0xFFFF3B30)
private val LineHeight = 4.dp
/** How far over the picture's edge the line of what's been watched reaches. */
private val LineTop = 12.dp

private const val FIRST_FRAME = "/frame0.jpg"
private const val CHOSEN_FRAME = "/oar2.webp"
