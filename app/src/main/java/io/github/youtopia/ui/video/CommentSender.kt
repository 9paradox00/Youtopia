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

/** What has become of a comment to a video. @property changed the one that's being changed, null for a new one */
sealed interface Sending {
    val videoId: String
    val changed: Comment?

    class Going(override val videoId: String, override val changed: Comment?) : Sending
    class Sent(override val videoId: String, override val changed: Comment?) : Sending
    class Failed(override val videoId: String, override val changed: Comment?, val cause: Exception) : Sending
}

/**
 * Sends comments one at a time. To be used on the main thread, [scope] included.
 *
 * @param send takes what to put the text in place of, null for a new comment
 */
class CommentSender(
    private val scope: CoroutineScope,
    private val send: suspend (videoId: String, changed: Comment?, text: String) -> Comment,
) {
    private val _state = MutableStateFlow<Sending?>(null)

    /** Null if there's nothing to tell. */
    val state: StateFlow<Sending?> = _state.asStateFlow()

    /** @param onSent isn't called unless YouTube has taken it */
    fun send(videoId: String, text: String, changed: Comment? = null, onSent: (Comment) -> Unit) {
        if (_state.value is Sending.Going) return
        _state.value = Sending.Going(videoId, changed)
        scope.launch {
            _state.value = try {
                onSent(send(videoId, changed, text))
                Sending.Sent(videoId, changed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "No comment sent: ${e.safeDescription}")
                Sending.Failed(videoId, changed, e)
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
