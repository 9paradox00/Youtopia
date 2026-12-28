package io.github.youtopia.ui.video

import android.util.Log
import io.github.youtopia.data.Comment
import io.github.youtopia.data.safeDescription
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What a text is for. */
sealed interface Writing {
    data object New : Writing

    /** Is put in place of what the comment says. */
    data class Change(val comment: Comment) : Writing

    /** @property to the [parent] itself, or one of the replies to it: YouTube keeps them all in one list */
    data class Reply(val parent: Comment, val to: Comment) : Writing {
        /** Tells the others in the list who it's for. */
        val start: String get() = to.author?.takeIf { to.id != parent.id && it.startsWith("@") }?.let { "$it " }.orEmpty()
    }

    /** Whether it's for the same, though a comment may have got more likes by now. */
    fun isAs(other: Writing): Boolean = when (this) {
        New -> other == New
        is Change -> other is Change && comment.id == other.comment.id
        is Reply -> other is Reply && to.id == other.to.id
    }
}

/** What has become of a comment to a video. */
sealed interface Sending {
    val videoId: String
    val writing: Writing

    class Going(override val videoId: String, override val writing: Writing) : Sending

    /** @property comment as YouTube has taken it */
    class Sent(override val videoId: String, override val writing: Writing, val comment: Comment) : Sending
    class Failed(override val videoId: String, override val writing: Writing, val cause: Exception) : Sending
}

/**
 * Sends comments one at a time. To be used on the main thread, [scope] included.
 */
class CommentSender(
    private val scope: CoroutineScope,
    private val send: suspend (videoId: String, writing: Writing, text: String) -> Comment,
) {
    private val _state = MutableStateFlow<Sending?>(null)

    /** Null if there's nothing to tell. */
    val state: StateFlow<Sending?> = _state.asStateFlow()

    /** @param onSent isn't called unless YouTube has taken it */
    fun send(videoId: String, text: String, writing: Writing = Writing.New, onSent: (Comment) -> Unit) {
        if (_state.value is Sending.Going) return
        _state.value = Sending.Going(videoId, writing)
        scope.launch {
            _state.value = try {
                val comment = send(videoId, writing, text)
                onSent(comment)
                Sending.Sent(videoId, writing, comment)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "No comment sent: ${e.safeDescription}")
                Sending.Failed(videoId, writing, e)
            }
        }
    }

    /** Once the user has seen how it ended. */
    fun forget() {
        if (_state.value !is Sending.Going) _state.value = null
    }

    private companion object {
        const val TAG = "Comments"
    }
}
