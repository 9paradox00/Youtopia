package io.github.youtopia.ui.shorts

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.youtopia.R
import io.github.youtopia.data.Mark
import io.github.youtopia.data.VideoDetails
import io.github.youtopia.data.countWithMark
import io.github.youtopia.downloads.DownloadState
import io.github.youtopia.downloads.VideoDownload
import io.github.youtopia.ui.common.Avatar
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.touch.felt
import io.github.youtopia.ui.video.DownloadIcon
import io.github.youtopia.ui.video.OverPicture
import io.github.youtopia.ui.video.downloadText

/** What can be done about a Short. */
class ShortActions(
    val like: (Boolean) -> Unit,
    val subscribe: (Boolean) -> Unit,
    val openChannel: () -> Unit,
    val openComments: () -> Unit,
    val save: () -> Unit,
    val download: () -> Unit,
    val share: () -> Unit,
    val openMenu: () -> Unit,
)

/**
 * The author and what can be done, one under another at the right, where the thumb is.
 *
 * @param details null until loaded
 * @param room how high they may be: what doesn't fit is in the menu as well
 */
@Composable
fun ShortButtons(
    details: VideoDetails?,
    marks: Map<Mark, Boolean>,
    isLiked: Boolean,
    download: VideoDownload?,
    actions: ShortActions,
    room: Dp,
    modifier: Modifier,
) = Column(
    modifier.widthIn(min = ShortButtonsWidth),
    verticalArrangement = Arrangement.spacedBy(6.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    val places = ((room - AuthorHeight) / ButtonHeight).toInt()
    Author(details, marks, actions)
    Like(details, isLiked, actions.like)
    if (details == null || details.commentsKey != null) PlainButton(stringResource(R.string.comments), null, actions.openComments) {
        ShadedIcon(ImageVector.vectorResource(R.drawable.ic_comment_filled))
    }
    if (places >= 4) PlainButton(stringResource(R.string.save_to_playlist), null, actions.save) {
        ShadedIcon(ImageVector.vectorResource(R.drawable.ic_bookmark))
    }
    if (places >= 5) {
        val state = download?.state
        PlainButton(downloadText(state), downloadText(state).takeIf { state is DownloadState.Running }, actions.download) {
            if (state == null) ShadedIcon(ImageVector.vectorResource(R.drawable.ic_download)) else DownloadIcon(state, IconSize)
        }
    }
    PlainButton(stringResource(R.string.share), null, actions.share) {
        // As on other phones' share buttons, it points forward.
        ShadedIcon(ImageVector.vectorResource(R.drawable.ic_reply), Modifier.graphicsLayer { scaleX = -1f })
    }
}

/** The author's picture, with a plus to subscribe until one is. */
@Composable
private fun Author(details: VideoDetails?, marks: Map<Mark, Boolean>, actions: ShortActions) {
    val channel = details?.channel
    // Its place is kept until it's loaded.
    Box(Modifier.size(ShortButtonsWidth, AuthorHeight), Alignment.TopCenter) {
        if (channel == null) return@Box
        Avatar(
            channel.avatarUrl,
            contentDescription = "${channel.name}. ${stringResource(R.string.open_channel)}",
            Modifier.border(1.5.dp, Color.White, CircleShape).padding(1.dp).clip(CircleShape)
                .clickable(role = Role.Button, onClick = actions.openChannel.felt()),
            size = 48.dp,
        )
        val isSubscribed = marks[Mark.Subscription(channel.id)] ?: channel.isSubscribed
        AnimatedVisibility(
            !isSubscribed,
            Modifier.align(Alignment.BottomCenter),
            exit = if (details.channel.isSubscribed) ExitTransition.None else scaleOut() + fadeOut(),
        ) {
            val subscribe = { actions.subscribe(true) }
            Box(
                // Larger to the touch than it looks.
                Modifier.size(44.dp, 30.dp).clip(CircleShape).clickable(role = Role.Button, onClick = subscribe.felt(Touch.Done)),
                Alignment.Center,
            ) {
                Icon(
                    Icons.Default.Add,
                    stringResource(R.string.subscribe),
                    Modifier.size(22.dp).background(LikedColor, CircleShape).padding(3.dp),
                    tint = Color.White,
                )
            }
        }
    }
}

@Composable
private fun Like(details: VideoDetails?, isLiked: Boolean, onLike: (Boolean) -> Unit) {
    val scale = remember { Animatable(1f) }
    var wasLiked by remember { mutableStateOf(isLiked) }
    LaunchedEffect(isLiked) {
        if (isLiked && !wasLiked) {
            scale.snapTo(0.5f)
            scale.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium))
        }
        wasLiked = isLiked
    }
    PlainButton(
        stringResource(R.string.like),
        countWithMark(details?.likes, wasMarked = details?.isLiked == true, isMarked = isLiked),
        // Until it's known whether it's liked there's nothing to change.
        onClick = { if (details != null) onLike(!isLiked) },
        Modifier.semantics { toggleableState = ToggleableState(isLiked) },
        touch = if (isLiked) Touch.Off else Touch.Done,
    ) {
        ShadedIcon(
            Icons.Default.Favorite,
            Modifier.graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            },
            if (isLiked) LikedColor else Color.White,
        )
    }
}

/** No glass under it: real glass, always over the picture, would have the app draw every frame of it. */
@Composable
private fun PlainButton(
    description: String,
    label: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    touch: Touch = Touch.Press,
    icon: @Composable () -> Unit,
) = Column(
    modifier.widthIn(min = ShortButtonsWidth).heightIn(min = ButtonHeight - 6.dp).clip(MaterialTheme.shapes.large)
        .clickable(role = Role.Button, onClick = onClick.felt(touch))
        .semantics(mergeDescendants = true) { contentDescription = description },
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    icon()
    if (label != null) Text(label, style = MaterialTheme.typography.labelMedium.merge(OverPicture), maxLines = 1, softWrap = false)
}

/** With a soft edge, to be seen over anything. */
@Composable
internal fun ShadedIcon(icon: ImageVector, modifier: Modifier = Modifier, tint: Color = Color.White, size: Dp = IconSize) =
    Box(modifier.size(size), Alignment.Center) {
        Icon(icon, contentDescription = null, Modifier.offset(y = 1.dp).size(size + 2.dp), tint = Color.Black.copy(alpha = 0.4f))
        Icon(icon, contentDescription = null, Modifier.size(size), tint = tint)
    }

val ShortButtonsWidth = 60.dp
private val IconSize = 34.dp
private val ButtonHeight = 62.dp
private val AuthorHeight = 66.dp
