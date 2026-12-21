package io.github.smarttubemobile.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.github.smarttubemobile.data.Video

/**
 * What the screens, the notification and headphones control: [player] that can also go to the next and the previous
 * video. The player itself only ever has the current one. The others aren't in its playlist, or it'd go on to the next
 * by itself and ask YouTube for its streams in advance.
 */
@OptIn(UnstableApi::class)
class QueuePlayer(player: Player) : ForwardingSimpleBasePlayer(player) {
    private val queue = WatchQueue()

    /** See [WatchQueue.suggest]. */
    fun suggest(videoId: String, videos: List<Video>) {
        queue.suggest(videoId, videos)
        invalidateState()
    }

    override fun getState(): State {
        val state = super.getState()
        val commands = state.availableCommands.buildUpon()
            .removeAll(*NEXT, *PREVIOUS)
            .apply { if (queue.next != null) addAll(*NEXT) }
            .apply { if (queue.previous != null) addAll(*PREVIOUS) }
            .build()
        return state.buildUpon().setAvailableCommands(commands).build()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> =
        when (seekCommand) {
            in NEXT -> play(queue.goToNext())
            in PREVIOUS -> play(queue.goToPrevious())
            else -> super.handleSeek(mediaItemIndex, positionMs, seekCommand)
        }

    override fun handleSetMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        mediaItems.firstOrNull()?.let { queue.open(VideoItems.video(it)) } ?: queue.clear()
        return super.handleSetMediaItems(mediaItems, startIndex, startPositionMs)
    }

    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int): ListenableFuture<*> {
        queue.clear()
        return super.handleRemoveMediaItems(fromIndex, toIndex)
    }

    private fun play(video: Video?): ListenableFuture<*> {
        if (video != null) {
            player.setMediaItem(VideoItems.create(video), C.TIME_UNSET)
            player.prepare()
            player.play()
        }
        return Futures.immediateVoidFuture()
    }

    private companion object {
        val NEXT = intArrayOf(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
        val PREVIOUS = intArrayOf(Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
    }
}
