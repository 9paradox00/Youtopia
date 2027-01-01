package io.github.youtopia.ui.video

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.youtopia.R
import io.github.youtopia.data.Comment
import io.github.youtopia.data.Mark
import io.github.youtopia.data.UserAccount
import io.github.youtopia.data.countWithMark
import io.github.youtopia.ui.common.Avatar
import io.github.youtopia.ui.common.Cassette
import io.github.youtopia.ui.common.RetryButton
import io.github.youtopia.ui.common.message
import io.github.youtopia.ui.common.rememberDeviceFling
import io.github.youtopia.ui.feed.FeedStatus
import io.github.youtopia.ui.glass.GlassSurface
import io.github.youtopia.ui.glass.SheetHandle
import io.github.youtopia.ui.glass.sheetGlass
import io.github.youtopia.ui.glass.dragDown
import io.github.youtopia.ui.glass.rememberRise
import io.github.youtopia.ui.glass.rememberSheetDrag
import io.github.youtopia.ui.theme.reading
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.touch.felt
import io.github.youtopia.ui.touch.play
import kotlinx.coroutines.flow.first

/** The first comment, and the way to the others. @param count how many there are, like "1.5K" */
@Composable
fun CommentsCard(pager: CommentsPager, count: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val state by pager.state.collectAsStateWithLifecycle()
    LaunchedEffect(pager) { if (state.status == FeedStatus.Idle) pager.loadMore() }
    GlassSurface(modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick.felt()).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(withCount(stringResource(R.string.comments), count), style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                val first = state.comments.firstOrNull()
                if (first != null) Avatar(first.authorPhotoUrl, contentDescription = null, size = 28.dp)
                Text(
                    text = when {
                        first != null -> first.text
                        state.status == FeedStatus.End -> stringResource(R.string.no_comments)
                        else -> (state.status as? FeedStatus.Failed)?.error?.message() ?: "…"
                    },
                    color = if (first != null) Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.reading,
                    // As many lines before it's loaded, or else what's under it would move.
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * The comments, or the replies to one of them, over what's under the player: the video goes on above.
 *
 * @param count how many there are, like "1.5K", null if it isn't known
 * @param thread null for the comments themselves
 * @param listState of the comments themselves, which stays while the replies are open
 * @param handlesBack whether Back goes back in here
 * @param account the one that may write a comment, null for none
 * @param onWrite opens the field for a new comment
 * @param onReply opens the one for a reply
 * @param onOwn opens what can be done with a comment of the account's own
 */
@Composable
fun CommentsPanel(
    visible: Boolean,
    comments: CommentsPager?,
    count: String?,
    thread: CommentThread?,
    marks: Map<Mark, Boolean>,
    listState: LazyListState,
    handlesBack: Boolean,
    account: UserAccount?,
    onWrite: () -> Unit,
    onReply: (Writing.Reply) -> Unit,
    onOwn: (Comment) -> Unit,
    onReplies: (Comment?) -> Unit,
    onLike: (Comment, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(enabled = visible && handlesBack) { if (thread != null) onReplies(null) else onDismiss() }
    InfoPanel(
        visible = visible && comments != null,
        title = stringResource(if (thread != null) R.string.replies else R.string.comments),
        count = count.takeIf { thread == null },
        onBack = if (thread != null) ({ onReplies(null) }) else null,
        onDismiss = onDismiss,
    ) {
        when {
            thread != null -> CommentsList(
                thread.replies, rememberLazyListState(), marks, account, onLike, onReply, onOwn, onReplies = {}, parent = thread.comment,
            )
            comments != null -> {
                CommentPrompt(stringResource(R.string.add_comment), account?.avatarUrl, onWrite, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp))
                CommentsList(comments, listState, marks, account, onLike, onReply, onOwn, onReplies)
            }
        }
    }
}

/** The count is beside the title, and quieter. */
@Composable
private fun withCount(title: String, count: String?): AnnotatedString = buildAnnotatedString {
    append(title)
    if (count != null) withStyle(SpanStyle(MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Normal)) { append("  $count") }
}

/** Glass over what's under the player: the video goes on above. @param onBack null if there's nowhere to */
@Composable
fun InfoPanel(
    visible: Boolean,
    title: String,
    onBack: (() -> Unit)?,
    onDismiss: () -> Unit,
    count: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val drag = rememberSheetDrag(onDismiss)
    LaunchedEffect(visible) { if (visible) drag.offset = 0f }
    AnimatedVisibility(
        visible = visible,
        // It rises by itself, see rememberRise.
        enter = EnterTransition.None,
        exit = slideOutVertically(MaterialTheme.motionScheme.fastSpatialSpec()) { it },
    ) {
        GlassSurface(
            Modifier.padding(horizontal = 8.dp).fillMaxSize().dragDown(drag, rememberRise()).semantics { paneTitle = title },
            style = sheetGlass(),
        ) {
            Column {
                SheetHandle(Modifier.align(Alignment.CenterHorizontally))
                Row(Modifier.padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (onBack != null) IconButton(onBack.felt()) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                    Text(
                        withCount(title, count),
                        Modifier.weight(1f).padding(horizontal = 12.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    IconButton(onDismiss.felt()) { Icon(Icons.Default.Close, stringResource(R.string.close)) }
                }
                content()
            }
        }
    }
}

/** @param parent the comment these reply to, on top of them */
@Composable
private fun CommentsList(
    pager: CommentsPager,
    listState: LazyListState,
    marks: Map<Mark, Boolean>,
    account: UserAccount?,
    onLike: (Comment, Boolean) -> Unit,
    onReply: (Writing.Reply) -> Unit,
    onOwn: (Comment) -> Unit,
    onReplies: (Comment) -> Unit,
    parent: Comment? = null,
) {
    val state by pager.state.collectAsStateWithLifecycle()
    fun onMore(comment: Comment): (() -> Unit)? = if (account?.hasWritten(comment) == true) ({ onOwn(comment) }) else null
    fun onReplyTo(comment: Comment): (() -> Unit)? = if (comment.isKnown) ({ onReply(Writing.Reply(parent ?: comment, comment)) }) else null
    if (parent != null) ShowNewReply(state.comments.firstOrNull()?.id, listState)
    LaunchedEffect(pager) { if (state.status == FeedStatus.Idle) pager.loadMore() }
    // The status changes with every page, so a page too short to scroll is followed by the next one.
    LaunchedEffect(pager, listState, state.status) {
        if (state.status != FeedStatus.HasMore) return@LaunchedEffect
        snapshotFlow {
            val layout = listState.layoutInfo
            layout.totalItemsCount > 0 && (layout.visibleItemsInfo.lastOrNull()?.index ?: 0) >= layout.totalItemsCount - LOAD_MORE_AHEAD
        }.first { it }
        pager.loadMore()
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        listState,
        contentPadding = PaddingValues(bottom = 16.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
        flingBehavior = rememberDeviceFling(),
    ) {
        if (parent != null) item(key = "parent") {
            CommentRow(parent, marks.isLiked(parent), onLike, onReplyTo(parent), onReplies = null, onMore(parent))
            HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            onReplyTo(parent)?.let {
                CommentPrompt(stringResource(R.string.add_reply), account?.avatarUrl, it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
        }
        itemsIndexed(state.comments, key = { _, it -> it.id }, contentType = { _, _ -> "comment" }) { index, comment ->
            CommentRow(
                comment,
                marks.isLiked(comment),
                onLike,
                onReplyTo(comment),
                onReplies = { onReplies(comment) }.takeIf { comment.repliesKey != null },
                onMore(comment),
                Modifier.padding(start = if (parent != null) 28.dp else 0.dp).then(if (index > 0) Modifier.fadingLine() else Modifier),
            )
        }
        // The list stays at the item it's at: not at this one, or the first comments would come out of sight, over it.
        item(key = if (state.comments.isEmpty()) "first status" else "status") {
            val status = state.status
            Column(
                Modifier.fillMaxWidth().padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (status) {
                    is FeedStatus.Failed -> {
                        Text(status.error.message(), textAlign = TextAlign.Center)
                        RetryButton(status.error, pager::loadMore)
                    }
                    FeedStatus.End -> if (state.comments.isEmpty() && parent == null) Text(stringResource(R.string.no_comments))
                    else -> Cassette()
                }
            }
        }
    }
}

/** The user's own one comes before the others: up there, wherever in the list it was written from. */
@Composable
private fun ShowNewReply(firstId: String?, listState: LazyListState) {
    var knownId by remember { mutableStateOf(firstId) }
    LaunchedEffect(firstId) {
        if (knownId != null && firstId != null && firstId != knownId) listState.requestScrollToItem(0)
        knownId = firstId
    }
}

/** @param onReply null if it can't be replied to @param onReplies null if there are none to open @param onMore null for someone else's */
@Composable
private fun CommentRow(
    comment: Comment,
    isLiked: Boolean,
    onLike: (Comment, Boolean) -> Unit,
    onReply: (() -> Unit)?,
    onReplies: (() -> Unit)?,
    onMore: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    var isExpanded by rememberSaveable(comment.id) { mutableStateOf(false) }
    var isLong by remember { mutableStateOf(false) }
    Row(modifier.fillMaxWidth().padding(horizontal = RowPadding, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(AvatarGap)) {
        Avatar(comment.authorPhotoUrl, contentDescription = null, size = AvatarSize)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                listOfNotNull(comment.author, comment.date).joinToString(" • "),
                color = secondary,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Column(
                // The text itself answers the tap: a flash over it would only disturb the reading.
                if (!isLong && !isExpanded) Modifier else Modifier.clickable(
                    interactionSource = null,
                    indication = null,
                    onClick = { isExpanded = !isExpanded }.felt(),
                ),
            ) {
                Text(
                    linkedText(comment.text),
                    style = MaterialTheme.typography.reading,
                    maxLines = if (isExpanded) Int.MAX_VALUE else 5,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { if (!isExpanded) isLong = it.hasVisualOverflow },
                )
                if (isLong || isExpanded) MoreLabel(isExpanded, Modifier.padding(top = 4.dp))
            }
            if (comment.likes != null || comment.likeKey != null || onReply != null || onReplies != null) {
                // With large letters it may take two lines.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    val count = countWithMark(comment.likes, comment.isLiked, isLiked)
                    val description = count?.let { stringResource(R.string.likes, it) } ?: stringResource(R.string.like)
                    val haptic = LocalHapticFeedback.current
                    CompositionLocalProvider(LocalContentColor provides secondary) {
                        Row(
                            Modifier
                                .offset(x = (-8).dp)
                                .clip(CircleShape)
                                .toggleable(
                                    isLiked,
                                    enabled = comment.likeKey != null,
                                    role = Role.Checkbox,
                                    onValueChange = {
                                        haptic.play(if (it) Touch.Done else Touch.Off)
                                        onLike(comment, it)
                                    },
                                )
                                .heightIn(min = 36.dp)
                                .padding(horizontal = 8.dp)
                                .clearAndSetSemantics { contentDescription = description },
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            LikeIcon(isLiked, 20.dp)
                            if (count != null) Text(count, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    if (onReply != null) TextAction(stringResource(R.string.reply), secondary, onReply)
                    if (onReplies != null) TextAction(comment.replies ?: stringResource(R.string.replies), MaterialTheme.colorScheme.primary, onReplies)
                }
            }
        }
        // In the corner, where it takes no height of its own.
        if (onMore != null) IconButton(onMore.felt(), Modifier.offset(x = 8.dp, y = (-6).dp).size(40.dp)) {
            Icon(Icons.Default.MoreVert, stringResource(R.string.more_actions), Modifier.size(20.dp), tint = secondary)
        }
    }
}

@Composable
private fun TextAction(text: String, color: Color, onClick: () -> Unit) = Text(
    text,
    Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onClick.felt()).padding(horizontal = 10.dp, vertical = 8.dp),
    color = color,
    style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp),
)

private fun Map<Mark, Boolean>.isLiked(comment: Comment) = this[Mark.CommentLike(comment.id)] ?: comment.isLiked

/** Over a comment, to tell it from the one before: begins where the text does, and is gone before the other edge. */
@Composable
private fun Modifier.fadingLine(): Modifier {
    val color = MaterialTheme.colorScheme.outline
    return drawBehind {
        val from = (RowPadding + AvatarSize + AvatarGap).toPx()
        val isRtl = layoutDirection == LayoutDirection.Rtl
        val start = if (isRtl) size.width - from else from
        val end = if (isRtl) 0f else size.width
        drawLine(
            Brush.horizontalGradient(listOf(color, color.copy(alpha = 0f)), startX = start, endX = end),
            Offset(start, 0f), Offset(end, 0f), strokeWidth = 1.dp.toPx(),
        )
    }
}

private val RowPadding = 16.dp
private val AvatarSize = 36.dp
private val AvatarGap = 12.dp
private const val LOAD_MORE_AHEAD = 6
