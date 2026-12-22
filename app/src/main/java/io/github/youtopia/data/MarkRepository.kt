package io.github.youtopia.data

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Something the user may mark as theirs. */
sealed interface Mark {
    data class VideoLike(val videoId: String) : Mark
    data class CommentLike(val commentId: String) : Mark
    data class Subscription(val channelId: String) : Mark
    data class InPlaylist(val playlistId: String, val videoId: String) : Mark
}

/** Why a mark hasn't been left. */
sealed interface MarkProblem {
    /** @property hasAccounts whether it's enough to select one */
    data class SignInNeeded(val hasAccounts: Boolean) : MarkProblem
    data object NotSaved : MarkProblem
}

/** Leaves marks on YouTube. It doesn't tell whether it has taken one. */
interface MarkService {
    suspend fun setLiked(videoId: String, isLiked: Boolean)
    suspend fun setSubscribed(channelId: String, isSubscribed: Boolean)

    /** @param key from [Comment.likeKey] */
    suspend fun toggleCommentLike(key: String)

    suspend fun setInPlaylist(playlistId: String, video: Video, isIn: Boolean)

    /** @param video the first one in it, null to leave it empty */
    suspend fun createPlaylist(title: String, video: Video?)

    /** The account's own playlists, null if they're not known. */
    suspend fun playlistsFor(videoId: String): List<PlaylistMark>?

    /** How the video and its channel are marked, null if it's not known. */
    suspend fun marks(videoId: String): VideoMarks?
}

class VideoMarks(val isLiked: Boolean, val isSubscribed: Boolean)

/**
 * Likes, subscriptions and what's in the playlists, as the user changes them. A change is shown at once, and taken back if it turns out that
 * YouTube hasn't saved it.
 *
 * To be used on the main thread, [scope] included.
 */
class MarkRepository(
    private val service: MarkService,
    private val accounts: StateFlow<AccountState?>,
    private val scope: CoroutineScope,
) {
    private val _marks = MutableStateFlow<Map<Mark, Boolean>>(emptyMap())

    /** Only those that have been changed: they go before what was loaded earlier. */
    val marks: StateFlow<Map<Mark, Boolean>> = _marks.asStateFlow()

    private val _problems = MutableSharedFlow<MarkProblem>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val problems: SharedFlow<MarkProblem> = _problems.asSharedFlow()

    /** Marks being saved. */
    private val saving = HashSet<Mark>()

    init {
        // Marks belong to an account.
        scope.launch {
            accounts.map { it?.selected?.id }.distinctUntilChanged().collect { _marks.value = emptyMap() }
        }
    }

    fun setLiked(videoId: String, isLiked: Boolean) = set(
        mark = Mark.VideoLike(videoId),
        value = isLiked,
        send = { service.setLiked(videoId, it) },
        check = { service.marks(videoId)?.isLiked },
    )

    /** @param videoId any video of the channel, to check with */
    fun setSubscribed(channelId: String, videoId: String, isSubscribed: Boolean) = set(
        mark = Mark.Subscription(channelId),
        value = isSubscribed,
        send = { service.setSubscribed(channelId, it) },
        check = { service.marks(videoId)?.isSubscribed },
    )

    fun setInPlaylist(playlistId: String, video: Video, isIn: Boolean) = set(
        mark = Mark.InPlaylist(playlistId, video.id),
        value = isIn,
        send = { service.setInPlaylist(playlistId, video, it) },
        // If it's not among them there's no telling, which first() makes known by failing.
        check = { service.playlistsFor(video.id)?.first { it.id == playlistId }?.hasVideo },
    )

    fun setLiked(comment: Comment, isLiked: Boolean) {
        val key = comment.likeKey ?: return
        // The core looks at whether it's liked itself, and there's no way to ask it.
        set(Mark.CommentLike(comment.id), isLiked, send = { service.toggleCommentLike(key) }, check = null)
    }

    /** For what's saved without a mark. */
    fun tellNotSaved() {
        _problems.tryEmit(MarkProblem.NotSaved)
    }

    /** False without an account, and then the user is told of it. */
    fun checkAccount(): Boolean {
        val state = accounts.value
        if (state?.selected != null) return true
        _problems.tryEmit(MarkProblem.SignInNeeded(hasAccounts = !state?.accounts.isNullOrEmpty()))
        return false
    }

    /** @param value the opposite of what it was */
    private fun set(mark: Mark, value: Boolean, send: suspend (Boolean) -> Unit, check: (suspend () -> Boolean?)?) {
        if (!checkAccount()) return
        _marks.update { it + (mark to value) }
        // One that's being saved already goes on until it's as the user wants it.
        if (!saving.add(mark)) return
        scope.launch {
            try {
                save(mark, wasSaved = !value, send, check)
            } finally {
                saving -= mark
            }
        }
    }

    private suspend fun save(mark: Mark, wasSaved: Boolean, send: suspend (Boolean) -> Unit, check: (suspend () -> Boolean?)?) {
        var saved = wasSaved
        while (true) {
            // None after another account has been selected.
            val wanted = _marks.value[mark] ?: return
            if (wanted != saved) {
                try {
                    send(wanted)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Couldn't save a mark: ${e.safeDescription}")
                    return takeBack(mark, saved)
                }
                saved = wanted
            }
            val isTaken = check == null || isTaken(mark, wanted, check)
            if (_marks.value[mark] != wanted) continue
            return if (isTaken) Unit else takeBack(mark, !wanted)
        }
    }

    /** True as well if the user has changed their mind, or if it can't be found out. */
    private suspend fun isTaken(mark: Mark, wanted: Boolean, check: suspend () -> Boolean?): Boolean {
        for (pause in CHECK_AFTER_MS) {
            delay(pause)
            if (_marks.value[mark] != wanted) return true
            try {
                if (check() == wanted) return true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't check a mark: ${e.safeDescription}")
                return true
            }
        }
        return false
    }

    private fun takeBack(mark: Mark, saved: Boolean) {
        _marks.update { if (mark in it) it + (mark to saved) else it }
        _problems.tryEmit(MarkProblem.NotSaved)
    }

    private companion object {
        const val TAG = "Marks"

        /** YouTube may take a while to show a change. */
        val CHECK_AFTER_MS = listOf(1_500L, 4_000L)
    }
}

/** [count] along with a mark that has been changed since. One like "1.5K" is too rough to change. */
fun countWithMark(count: String?, wasMarked: Boolean, isMarked: Boolean): String? = when {
    wasMarked == isMarked -> count
    count == null -> "1".takeIf { isMarked }
    else -> count.toIntOrNull()?.let { it + if (isMarked) 1 else -1 }?.let { if (it > 0) "$it" else null } ?: count.takeIf { it.toIntOrNull() == null }
}
