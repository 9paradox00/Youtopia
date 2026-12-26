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

/** What's being done with one of the user's own comments. */
@Stable
class OwnCommentState {
    enum class Sheet { Actions, Change, Delete }

    /** Stays while the sheet goes away. */
    var comment by mutableStateOf<Comment?>(null)
        private set
    var sheet by mutableStateOf<Sheet?>(null)
        private set
    val isOpen: Boolean get() = sheet != null

    fun open(comment: Comment, sheet: Sheet = Sheet.Actions) {
        this.comment = comment
        this.sheet = sheet
    }

    fun close() {
        sheet = null
    }
}

/** The ways to change a comment of the user's own or to delete it. */
@Composable
fun BoxScope.OwnCommentSheets(state: OwnCommentState, videoId: String, viewModel: VideoViewModel) {
    val comment = state.comment
    GlassSheet(visible = state.sheet == OwnCommentState.Sheet.Actions, onDismiss = state::close) {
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
                    state.open(comment, OwnCommentState.Sheet.Change)
                }
                ActionRow(Icons.Default.Delete, stringResource(R.string.delete)) { state.open(comment, OwnCommentState.Sheet.Delete) }
            }
        }
    }
    WriteCommentSheet(
        visible = state.sheet == OwnCommentState.Sheet.Change,
        videoId = videoId,
        viewModel = viewModel,
        onOpen = { if (comment != null) state.open(comment, OwnCommentState.Sheet.Change) },
        onSent = {},
        onDismiss = state::close,
        changed = comment,
    )
    QuestionSheet(
        visible = state.sheet == OwnCommentState.Sheet.Delete,
        question = stringResource(R.string.delete_comment_title),
        text = stringResource(R.string.delete_comment_text),
        confirm = stringResource(R.string.delete),
        onConfirm = { if (comment != null) viewModel.deleteComment(comment) },
        onDismiss = state::close,
    )
}
