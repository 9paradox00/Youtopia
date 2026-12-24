package io.github.youtopia.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import io.github.youtopia.R
import io.github.youtopia.data.Mark
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * The like of the video being played, for the player in the notification shade and on the lock screen.
 *
 * @param marks what the user has changed since the videos were loaded
 * @param setLiked on YouTube
 */
class PlayingLike(
    private val videoId: Flow<String?>,
    private val marks: Flow<Map<Mark, Boolean>>,
    private val hasAccount: Flow<Boolean>,
    private val setLiked: (videoId: String, isLiked: Boolean) -> Unit,
) {
    /** The video that was liked before. */
    private val liked = MutableStateFlow<String?>(null)
    private var current: Pair<String, Boolean>? = null

    /** Null if there's nothing to like, or nobody to do it. Until it's known, a video isn't liked. */
    val isLiked: Flow<Boolean?> = combine(videoId, marks, hasAccount, liked) { id, marks, hasAccount, liked ->
        current = if (id.isNullOrEmpty() || !hasAccount) null else id to (marks[Mark.VideoLike(id)] ?: (id == liked))
        current?.second
    }.distinctUntilChanged()

    fun onLoaded(videoId: String, isLiked: Boolean) {
        if (isLiked) liked.value = videoId else if (liked.value == videoId) liked.value = null
    }

    fun toggle() {
        val (id, isLiked) = current ?: return
        setLiked(id, !isLiked)
    }
}

/** After the usual buttons, in no one's place. */
@OptIn(UnstableApi::class)
fun likeButton(context: Context, isLiked: Boolean): CommandButton =
    CommandButton.Builder(if (isLiked) CommandButton.ICON_THUMB_UP_FILLED else CommandButton.ICON_THUMB_UP_UNFILLED)
        .setCustomIconResId(if (isLiked) R.drawable.ic_notification_liked else R.drawable.ic_notification_like)
        .setSessionCommand(PlaybackCommands.LIKE)
        .setDisplayName(context.getString(if (isLiked) R.string.remove_like else R.string.like))
        .setSlots(CommandButton.SLOT_OVERFLOW)
        .build()
