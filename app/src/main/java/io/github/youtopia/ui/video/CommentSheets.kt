package io.github.youtopia.ui.video

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.youtopia.R
import io.github.youtopia.data.Comment
import io.github.youtopia.ui.glass.GlassGroup
import io.github.youtopia.ui.glass.GlassSheet
import io.github.youtopia.ui.glass.QuestionSheet
import io.github.youtopia.ui.playlists.ActionRow

/** What's being done with one of the comments: replying to it, or if it's the user's own, changing it. */
@Stable
class CommentSheetsState {
    enum class Sheet { Reply, Actions, Change, Delete }

    /** The user's own one. Stays while the sheet goes away. */
    var comment by mutableStateOf<Comment?>(null)
        private set

    /** Stays too, and what's been written with it, until another comment is replied to. */
    var reply by mutableStateOf<Writing.Reply?>(null)
        private set
    var sheet by mutableStateOf<Sheet?>(null)
        private set
    val isOpen: Boolean get() = sheet != null

    fun open(comment: Comment, sheet: Sheet = Sheet.Actions) {
        this.comment = comment
        this.sheet = sheet
    }

    fun open(reply: Writing.Reply) {
        this.reply = reply
        sheet = Sheet.Reply
    }

    fun close() {
        sheet = null
    }
}

/** A field to reply in, and the ways to change a comment of the user's own or to delete it. */
@Composable
fun BoxScope.CommentSheets(state: CommentSheetsState, videoId: String, viewModel: VideoViewModel) {
    val comment = state.comment
    val reply = state.reply
    WriteCommentSheet(
        visible = state.sheet == CommentSheetsState.Sheet.Reply,
        videoId = videoId,
        viewModel = viewModel,
        writing = reply,
        onOpen = { if (reply != null) state.open(reply) },
        // Whoever has closed the field meanwhile is reading something else.
        onSent = { if (reply != null && state.sheet == CommentSheetsState.Sheet.Reply) viewModel.showReply(reply.parent, it) },
        onDismiss = { if (state.sheet == CommentSheetsState.Sheet.Reply) state.close() },
    )
    GlassSheet(visible = state.sheet == CommentSheetsState.Sheet.Actions, onDismiss = state::close) {
        if (comment != null) Column(
            Modifier.padding(start = 12.dp, end = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                comment.text,
                Modifier.padding(horizontal = 12.dp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
            )
            GlassGroup {
                if (comment.isChangeable) ActionRow(Icons.Default.Edit, stringResource(R.string.change_comment)) {
                    state.open(comment, CommentSheetsState.Sheet.Change)
                }
                ActionRow(Icons.Default.Delete, stringResource(R.string.delete)) { state.open(comment, CommentSheetsState.Sheet.Delete) }
            }
        }
    }
    WriteCommentSheet(
        visible = state.sheet == CommentSheetsState.Sheet.Change,
        videoId = videoId,
        viewModel = viewModel,
        writing = comment?.let(Writing::Change),
        onOpen = { if (comment != null) state.open(comment, CommentSheetsState.Sheet.Change) },
        onSent = {},
        onDismiss = { if (state.sheet == CommentSheetsState.Sheet.Change) state.close() },
    )
    QuestionSheet(
        visible = state.sheet == CommentSheetsState.Sheet.Delete,
        question = stringResource(R.string.delete_comment_title),
        text = stringResource(R.string.delete_comment_text),
        confirm = stringResource(R.string.delete),
        onConfirm = { if (comment != null) viewModel.deleteComment(comment) },
        onDismiss = state::close,
    )
}
