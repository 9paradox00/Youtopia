package io.github.youtopia.ui.video

import android.util.Log
import io.github.youtopia.data.Comment
import io.github.youtopia.data.CommentPage
import io.github.youtopia.data.safeDescription
import io.github.youtopia.data.toAppError
import io.github.youtopia.ui.feed.FeedStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CommentsState(val comments: List<Comment> = emptyList(), val status: FeedStatus = FeedStatus.Idle)

/**
 * Comments page by page, none of them twice. To be used on the main thread, [scope] included.
 *
 * @param firstKey null if there are none to load
 */
class CommentsPager(
    private val scope: CoroutineScope,
    firstKey: String?,
    private val load: suspend (key: String) -> CommentPage,
) {
    private var nextKey: String? = firstKey
    private val removed = HashSet<String>()
    private val _state = MutableStateFlow(CommentsState(status = if (firstKey == null) FeedStatus.End else FeedStatus.Idle))
    val state: StateFlow<CommentsState> = _state.asStateFlow()

    /** Puts the user's own one before the others, as YouTube does. */
    fun add(comment: Comment) = _state.update { it.copy(comments = listOf(comment) + it.comments) }

    /** Puts it in place of the one with the same id, if that's here. */
    fun replace(comment: Comment) = _state.update { state -> state.copy(comments = state.comments.map { if (it.id == comment.id) comment else it }) }

    /** Also if it's still on a page to come. */
    fun remove(comment: Comment) {
        removed += comment.id
        _state.update { it.copy(comments = it.comments.withoutRemoved()) }
    }

    private fun List<Comment>.withoutRemoved() = filter { it.id !in removed }

    /** The first page as well, or again what has failed. */
    fun loadMore() {
        val key = nextKey ?: return
        val before = _state.value
        if (before.status == FeedStatus.Loading || before.status == FeedStatus.LoadingMore) return
        val isMore = before.comments.isNotEmpty()
        _state.value = before.copy(status = if (isMore) FeedStatus.LoadingMore else FeedStatus.Loading)
        scope.launch {
            _state.value = try {
                val page = load(key)
                nextKey = page.nextKey?.takeIf { page.comments.isNotEmpty() }
                CommentsState(
                    comments = (_state.value.comments + page.comments).distinctBy { it.id }.withoutRemoved(),
                    status = if (nextKey == null) FeedStatus.End else FeedStatus.HasMore,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "No comments: ${e.safeDescription}")
                _state.value.copy(status = FeedStatus.Failed(e.toAppError(), isMore))
            }
        }
    }

    private companion object {
        const val TAG = "Comments"
    }
}

/** The replies to a [comment]. */
class CommentThread(val comment: Comment, val replies: CommentsPager)
