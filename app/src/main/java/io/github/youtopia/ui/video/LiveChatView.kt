package io.github.youtopia.ui.video

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.flowWithLifecycle
import io.github.youtopia.R
import io.github.youtopia.data.ChatMessage
import io.github.youtopia.ui.common.Avatar
import io.github.youtopia.ui.common.rememberDeviceFling
import io.github.youtopia.ui.glass.GlassPill
import io.github.youtopia.ui.glass.backdropColor
import io.github.youtopia.ui.glass.GlassSurface
import io.github.youtopia.ui.glass.sideInsets
import io.github.youtopia.ui.touch.felt
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch

/** One message after another, each long enough to read, and the way to all of them. */
@Composable
fun LiveChatCard(chat: LiveChat, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var message by remember(chat) { mutableStateOf(chat.messages.value.lastOrNull()) }
    LaunchedEffect(chat, lifecycle) {
        chat.messages.flowWithLifecycle(lifecycle).mapNotNull { it.lastOrNull() }.distinctUntilChanged().conflate().collect {
            message = it
            delay(CARD_MESSAGE_MS.milliseconds)
        }
    }
    GlassSurface(modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick.felt()).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.live_chat), style = MaterialTheme.typography.titleSmall)
            AnimatedContent(message, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "chat message") { shown ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (shown != null) Avatar(shown.authorPhotoUrl, contentDescription = null, size = 24.dp)
                    Text(
                        shown?.text ?: stringResource(R.string.chat_empty),
                        Modifier.padding(top = 2.dp),
                        color = if (shown != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                        // Always as many lines, or else what's under it would keep moving.
                        minLines = 2,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** The chat over what's under the player, or beside it if there are two panes. */
@Composable
fun LiveChatPanel(visible: Boolean, chat: LiveChat?, handlesBack: Boolean, onDismiss: () -> Unit) {
    BackHandler(enabled = visible && chat != null && handlesBack, onBack = onDismiss)
    InfoPanel(visible && chat != null, title = stringResource(R.string.live_chat), onBack = null, onDismiss) {
        if (chat != null) LiveChatMessages(chat, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())
    }
}

/** The chat beside the picture that fills the rest of the window. */
@Composable
fun LiveChatBeside(chat: LiveChat, onDismiss: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = backdropColor) {
        Column(Modifier.windowInsetsPadding(sideInsets.only(WindowInsetsSides.End))) {
            Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.live_chat), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                IconButton(onDismiss.felt()) { Icon(Icons.Default.Close, stringResource(R.string.close)) }
            }
            LiveChatMessages(chat)
        }
    }
}

/** The newest at the bottom, where the list stays unless it's scrolled away to read. */
@Composable
private fun LiveChatMessages(chat: LiveChat, bottom: Dp = 0.dp) {
    val messages by chat.messages.collectAsStateWithLifecycle()
    val newestFirst = remember(messages) { messages.asReversed() }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var isFollowing by remember(chat) { mutableStateOf(true) }
    LaunchedEffect(listState, chat) {
        snapshotFlow { listState.isScrollInProgress }.collect { isScrolling -> if (!isScrolling) isFollowing = !listState.canScrollBackward }
    }
    // Otherwise it'd stay at the message it's at, and the new ones would come out of sight, under it.
    val shown = remember { arrayOf(newestFirst) }
    if (shown[0] !== newestFirst) {
        shown[0] = newestFirst
        if (isFollowing && !listState.isScrollInProgress) listState.requestScrollToItem(0)
    }

    Box(Modifier.fillMaxSize()) {
        if (messages.isEmpty()) {
            Text(
                stringResource(R.string.chat_empty),
                Modifier.align(Alignment.Center).padding(24.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            listState,
            contentPadding = PaddingValues(top = 8.dp, bottom = 12.dp + bottom),
            reverseLayout = true,
            flingBehavior = rememberDeviceFling(),
        ) {
            items(newestFirst, key = { it.id }) { MessageRow(it, Modifier.animateItem()) }
        }
        AnimatedVisibility(
            visible = !isFollowing,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp + bottom),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            GlassPill(
                onClick = {
                    isFollowing = true
                    scope.launch { listState.scrollToItem(0) }
                },
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Text(
                    stringResource(R.string.to_new_messages),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun MessageRow(message: ChatMessage, modifier: Modifier) {
    val author = SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Medium)
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Avatar(message.authorPhotoUrl, contentDescription = null, size = 24.dp)
        Text(
            buildAnnotatedString {
                message.author?.let { withStyle(author) { append(it) } }
                append("  ")
                append(message.text)
            },
            Modifier.weight(1f).padding(top = 2.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

private const val CARD_MESSAGE_MS = 2_500L
