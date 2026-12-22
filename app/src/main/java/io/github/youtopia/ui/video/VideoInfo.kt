package io.github.youtopia.ui.video

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.youtopia.MainActivity
import io.github.youtopia.R
import io.github.youtopia.data.Channel
import io.github.youtopia.data.Mark
import io.github.youtopia.data.Video
import io.github.youtopia.data.VideoDetails
import io.github.youtopia.data.countWithMark
import io.github.youtopia.downloads.DownloadState
import io.github.youtopia.downloads.VideoDownload
import io.github.youtopia.ui.common.Avatar
import io.github.youtopia.ui.common.FilledRows
import io.github.youtopia.ui.common.SubscribeButton
import io.github.youtopia.ui.common.rememberDeviceFling
import io.github.youtopia.ui.downloads.percentText
import io.github.youtopia.ui.feed.VideoCard
import io.github.youtopia.ui.glass.GlassPill
import io.github.youtopia.ui.glass.glassContent
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.touch.felt

/** The title, the channel, and what can be done about the video. All of it begins and ends where the panels below do. */
@Composable
fun VideoHeading(
    video: Video,
    details: VideoDetails?,
    marks: Map<Mark, Boolean>,
    onChannelClick: (Channel) -> Unit,
    onSubscribe: (Boolean) -> Unit,
    onLike: (Boolean) -> Unit,
    download: VideoDownload?,
    onDownload: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val channel = details?.channel
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        SelectionContainer(Modifier.padding(vertical = 4.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    video.title,
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium),
                )
                // The channel is named below.
                val subtitle = if (channel == null) video.subtitle else video.subtitle?.removePrefix(channel.name)?.trimStart(' ', '•')
                subtitle?.takeIf { it.isNotEmpty() }?.let {
                    Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        // Its place is kept until it's loaded.
        if (details == null) Spacer(Modifier.height(ChannelRowHeight))
        if (channel != null) {
            ChannelRow(channel, marks[Mark.Subscription(channel.id)] ?: channel.isSubscribed, { onChannelClick(channel) }, onSubscribe)
        }
        FilledRows(
            gap = 8.dp,
            Modifier.padding(top = 4.dp, bottom = 6.dp),
            // The like.
            whole = 1,
            short = {
                if (!video.isLive) DownloadButton(download, onDownload, isShort = true)
                GlassPill(onSave, sidePadding = ActionPadding) {
                    Icon(ImageVector.vectorResource(R.drawable.ic_playlist_add), stringResource(R.string.save), Modifier.size(18.dp))
                }
            },
        ) {
            ShareButton(video)
            if (!video.isLive) DownloadButton(download, onDownload)
            GlassPill(onSave, sidePadding = ActionPadding) {
                Icon(ImageVector.vectorResource(R.drawable.ic_playlist_add), contentDescription = null, Modifier.size(18.dp))
                Text(stringResource(R.string.save), style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
            LikeButton(details, marks[Mark.VideoLike(video.id)] ?: (details?.isLiked == true), onLike)
        }
    }
}

@Composable
fun ChannelRow(channel: Channel, isSubscribed: Boolean, onClick: () -> Unit, onSubscribe: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = ChannelRowHeight),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                // Round on the side of the avatar, which begins where the title does.
                .clip(CircleShape)
                .clickable(onClickLabel = stringResource(R.string.open_channel), role = Role.Button, onClick = onClick.felt())
                .padding(top = 6.dp, end = 12.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatar(channel.avatarUrl, contentDescription = null, size = 40.dp)
            Column {
                Text(channel.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                channel.subscribers?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        SubscribeButton(channel.name, isSubscribed, onSubscribe)
    }
}

@Composable
fun ShareButton(video: Video) {
    val context = LocalContext.current
    GlassPill({ context.share(video) }, sidePadding = 14.dp) {
        Icon(Icons.Default.Share, stringResource(R.string.share), Modifier.size(20.dp))
    }
}

/**
 * Larger than the buttons beside it, and in colour once it's pressed.
 *
 * @param details null until it's known whether it's liked: until then there's nothing to change
 */
@Composable
fun LikeButton(details: VideoDetails?, isLiked: Boolean, onLike: (Boolean) -> Unit) {
    val count = countWithMark(details?.likes, wasMarked = details?.isLiked == true, isMarked = isLiked)
    val description = stringResource(R.string.like)
    val colors = MaterialTheme.colorScheme
    GlassPill(
        onClick = { if (details != null) onLike(!isLiked) },
        Modifier.semantics {
            contentDescription = description
            toggleableState = ToggleableState(isLiked)
        },
        color = if (isLiked) colors.primaryContainer else null,
        sidePadding = 14.dp,
        touch = if (isLiked) Touch.Off else Touch.Done,
    ) {
        val color = if (isLiked) colors.onPrimaryContainer else LocalContentColor.current
        LikeIcon(isLiked, 23.dp, color, isKnown = details != null)
        // As wide before it's loaded as with a usual count.
        Text(
            count ?: if (details == null) "      " else stringResource(R.string.like),
            color = color,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
        )
    }
}

@Composable
fun DownloadButton(download: VideoDownload?, onClick: () -> Unit, isShort: Boolean = false) {
    val text = downloadText(download?.state)
    GlassPill(onClick, Modifier.semantics { if (isShort) contentDescription = text }, sidePadding = ActionPadding) {
        DownloadIcon(download?.state, 18.dp)
        if (!isShort) Text(text, maxLines = 1, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun downloadText(state: DownloadState?) = when (state) {
    null -> stringResource(R.string.download)
    DownloadState.Done -> stringResource(R.string.downloaded)
    is DownloadState.Failed -> stringResource(R.string.download_failed_short)
    is DownloadState.Running -> percentText(state.progress)
    is DownloadState.Waiting -> stringResource(R.string.download_waits)
}

@Composable
fun DownloadIcon(state: DownloadState?, size: Dp) {
    val modifier = Modifier.size(size)
    when (state) {
        null -> Icon(ImageVector.vectorResource(R.drawable.ic_download), contentDescription = null, modifier)
        DownloadState.Done -> Icon(Icons.Default.Check, contentDescription = null, modifier, MaterialTheme.colorScheme.primary)
        is DownloadState.Failed -> Icon(Icons.Default.Warning, contentDescription = null, modifier, MaterialTheme.colorScheme.error)
        is DownloadState.Running -> CircularProgressIndicator({ state.progress }, modifier, strokeWidth = 2.dp)
        is DownloadState.Waiting -> CircularProgressIndicator(modifier, strokeWidth = 2.dp)
    }
}

@Composable
fun LikeIcon(
    isLiked: Boolean,
    size: Dp,
    tint: Color = if (isLiked) MaterialTheme.colorScheme.primary else LocalContentColor.current,
    isKnown: Boolean = true,
) {
    val pop = rememberLikePop(isLiked, isKnown)
    Icon(
        if (isLiked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
        contentDescription = null,
        Modifier.size(size).graphicsLayer {
            scaleX = 1 + 0.3f * pop.value
            scaleY = scaleX
            rotationZ = -12 * pop.value
        },
        tint = tint,
    )
}

/**
 * From 0 up to 1 and back as it's liked, to see at once that the tap has got there.
 *
 * @param isKnown whether it's known by now if it was liked before: learning that isn't a tap
 */
@Composable
fun rememberLikePop(isLiked: Boolean, isKnown: Boolean = true): State<Float> {
    val pop = remember { Animatable(0f) }
    var last by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(isLiked, isKnown) {
        if (!isKnown) {
            // Another video.
            last = null
            return@LaunchedEffect
        }
        val isNew = last == false && isLiked
        last = isLiked
        if (isNew) {
            pop.animateTo(1f, tween(110))
            pop.animateTo(0f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow))
        } else pop.snapTo(0f)
    }
    return pop.asState()
}

fun Context.share(video: Video) {
    val link = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, "https://youtu.be/${video.id}")
        .putExtra(Intent.EXTRA_TITLE, video.title)
    // To the app it's shared from there's no point in sending it.
    val chooser = Intent.createChooser(link, null)
        .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(this, MainActivity::class.java)))
    startActivity(chooser)
}

/**
 * All there is under the player, or beside it: what the video is about, the comments, and what to watch next.
 *
 * @param details null until loaded
 * @param heading null if it's elsewhere
 * @param playlist what the video is played from, null if from nothing
 * @param queue what the user has put after it, null if nothing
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
    playlist: (@Composable (Modifier) -> Unit)? = null,
    queue: (@Composable (Modifier) -> Unit)? = null,
    chat: (@Composable (Modifier) -> Unit)? = null,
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
            playlist?.let { item(key = "playlist", span = fullWidth) { it(Modifier.padding(horizontal = 12.dp - side, vertical = 6.dp)) } }
            queue?.let { item(key = "queue", span = fullWidth) { it(Modifier.padding(horizontal = 12.dp - side, vertical = 6.dp)) } }
            chat?.let { item(key = "chat", span = fullWidth) { it(Modifier.padding(horizontal = 12.dp - side, vertical = 6.dp)) } }
            if (details == null) {
                item(key = "loading", span = fullWidth) {
                    Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularWavyProgressIndicator() }
                }
                return@LazyVerticalGrid
            }
            details.description?.let { text ->
                item(key = "description", span = fullWidth) { Description(text, Modifier.padding(horizontal = 12.dp - side)) }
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

/** A line that opens it. Neither its beginning nor a card: it'd be taken for the comments, which are next. */
@Composable
private fun Description(text: String, modifier: Modifier) {
    var isExpanded by rememberSaveable { mutableStateOf(false) }
    val turn by animateFloatAsState(if (isExpanded) 180f else 0f)
    val label = stringResource(if (isExpanded) R.string.show_less else R.string.show_more)
    Column(modifier.fillMaxWidth().animateContentSize()) {
        Row(
            Modifier.clip(CircleShape)
                .clickable(onClickLabel = label, role = Role.Button, onClick = { isExpanded = !isExpanded }.felt())
                .heightIn(min = 44.dp)
                .padding(end = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.description), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleSmall)
            Icon(
                Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                Modifier.size(20.dp).graphicsLayer { rotationZ = turn },
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (isExpanded) SelectionContainer(Modifier.padding(bottom = 10.dp)) {
            Text(linkedText(text), style = MaterialTheme.typography.bodyMedium)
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

val ChannelRowHeight = 56.dp

/** Small enough for all the buttons to fit into a row on a usual phone. */
val ActionPadding = 10.dp
private val MinCardWidth = 320.dp
