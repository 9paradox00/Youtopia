package io.github.youtopia.ui.video

import android.content.res.Resources
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.input.then
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.youtopia.R
import io.github.youtopia.data.Comment
import io.github.youtopia.data.Refused
import io.github.youtopia.ui.common.Avatar
import io.github.youtopia.ui.common.SmallCassette
import io.github.youtopia.ui.glass.GlassSheet
import io.github.youtopia.ui.glass.onSheet
import io.github.youtopia.ui.glass.panelShape
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.touch.felt
import io.github.youtopia.ui.touch.play
import java.net.ConnectException
import java.net.UnknownHostException

/** Looks like a field, over the comments: a tap opens the sheet with the real one. */
@Composable
fun CommentPrompt(hint: String, avatarUrl: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick.felt())
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(avatarUrl, contentDescription = null, size = 32.dp)
        Box(
            Modifier.weight(1f).onSheet(CircleShape, dark = colors.surfaceBright.copy(alpha = 0.35f)).heightIn(min = 40.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            Alignment.CenterStart,
        ) {
            Text(
                hint,
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * A field for a comment, over the keyboard. What's written stays while the sheet is closed, as long as the video is open.
 *
 * @param writing null while there's nothing to write
 * @param onOpen comes if the comment hasn't been sent and the sheet is closed already
 * @param onSent comes before the sheet is closed
 */
@Composable
fun BoxScope.WriteCommentSheet(
    visible: Boolean,
    videoId: String,
    viewModel: VideoViewModel,
    writing: Writing?,
    onOpen: () -> Unit,
    onSent: (Comment) -> Unit,
    onDismiss: () -> Unit,
) {
    val start = writing?.start.orEmpty()
    // The comment replied to may get more likes meanwhile, but it's still the same.
    val text = key(videoId, (writing as? Writing.Reply)?.to?.id ?: writing) { rememberTextFieldState(start) }
    val account by viewModel.account.collectAsStateWithLifecycle()
    val lastSending by viewModel.sending.collectAsStateWithLifecycle()
    val sending = lastSending?.takeIf { it.videoId == videoId && writing?.isAs(it.writing) == true }
    val haptic = LocalHapticFeedback.current
    val open by rememberUpdatedState(onOpen)
    val sent by rememberUpdatedState(onSent)
    val dismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(sending) {
        when (sending) {
            is Sending.Sent -> {
                haptic.play(Touch.Done)
                if (writing !is Writing.Change) text.setTextAndPlaceCursorAtEnd(start)
                sent(sending.comment)
                dismiss()
                viewModel.forgetSending()
            }
            is Sending.Failed -> {
                haptic.play(Touch.Refused)
                open()
            }
            else -> Unit
        }
    }
    GlassSheet(
        visible,
        onDismiss = {
            viewModel.forgetSending()
            onDismiss()
        },
        Modifier.imePadding(),
    ) {
        WriteComment(
            text = text,
            avatarUrl = account?.avatarUrl,
            isGoing = sending is Sending.Going,
            problem = (sending as? Sending.Failed)?.cause?.sendingProblem(LocalResources.current, isNew = writing !is Writing.Change),
            writing = writing,
            onSend = { if (writing != null) viewModel.sendComment(writing, text.text.toString().trim()) },
        )
    }
}

/** What's in the field at first. Nobody else has to be told of that. */
private val Writing.start: String
    get() = when (this) {
        Writing.New -> ""
        is Writing.Change -> comment.text
        is Writing.Reply -> start
    }

@Composable
private fun WriteComment(text: TextFieldState, avatarUrl: String?, isGoing: Boolean, problem: String?, writing: Writing?, onSend: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface)
    val hint = stringResource(if (writing is Writing.Reply) R.string.add_reply else R.string.add_comment)
    val before = writing?.start.orEmpty().trim()
    val focus = remember { FocusRequester() }
    val isSent by rememberUpdatedState(isGoing)
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(
        Modifier.padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val name = (writing as? Writing.Reply)?.to?.author
        if (name != null) Text(
            stringResource(R.string.reply_to, name),
            Modifier.padding(horizontal = 4.dp),
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelLarge,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
            Avatar(avatarUrl, contentDescription = null, Modifier.padding(bottom = 8.dp), size = 32.dp)
            BasicTextField(
                state = text,
                modifier = Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = hint },
                inputTransformation = remember {
                    // Rather than a disabled field, which the keyboard would leave.
                    InputTransformation.maxLength(MAX_LENGTH).then { if (isSent) revertAllChanges() }
                },
                textStyle = textStyle,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 6),
                cursorBrush = SolidColor(colors.primary),
                decorator = { field ->
                    Box(
                        Modifier
                            .onSheet(panelShape(24.dp), dark = colors.surfaceBright.copy(alpha = 0.35f))
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        Alignment.CenterStart,
                    ) {
                        if (text.text.isEmpty()) Text(hint, style = textStyle.copy(color = colors.onSurfaceVariant), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        field()
                    }
                },
            )
            FilledIconButton(onSend.felt(), Modifier.size(48.dp), enabled = text.text.isNotBlank() && text.text.trim() != before && !isGoing) {
                if (isGoing) {
                    SmallCassette()
                } else if (writing is Writing.Change) {
                    Icon(Icons.Default.Check, stringResource(R.string.save))
                } else {
                    Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.send), Modifier.size(20.dp))
                }
            }
        }
        if (problem != null) Text(
            problem,
            Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
            color = colors.error,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** Why there's no comment, or why it isn't known whether there is. One that's being changed may be sent again anyway. */
fun Exception.sendingProblem(resources: Resources, isNew: Boolean): String {
    if (this is Refused) {
        val problem = resources.getString(R.string.comment_refused)
        return if (reason == null) problem else "$problem\n$reason"
    }
    val isSent = generateSequence<Throwable>(this) { it.cause }.none { it is UnknownHostException || it is ConnectException }
    return resources.getString(if (isSent && isNew) R.string.comment_unknown else R.string.network_error)
}

/** As on YouTube. */
private const val MAX_LENGTH = 10_000
