package io.github.youtopia.playback

import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.github.youtopia.data.Video
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What the screens, the notification and headphones control: [player] that can also go to the next and the previous
 * video. The player itself only ever has the current one. The others aren't in its playlist, or it'd go on to the next
 * by itself and ask YouTube for its streams in advance.
 *
 * @param resumeMs where to go on with a video, null to start from the beginning
 * @param open gives the player a video, from this position or [C.TIME_UNSET]
 */
@OptIn(UnstableApi::class)
class QueuePlayer(
    player: Player,
    private val resumeMs: (Video) -> Long?,
    private val open: (MediaItem, positionMs: Long) -> Unit = player::setMediaItem,
) : ForwardingSimpleBasePlayer(player) {
    private val queue = WatchQueue()
    private val _next = MutableStateFlow<Next?>(null)

    /** What comes after the current video, null if there's nothing or it isn't known yet. */
    val next: StateFlow<Next?> = _next.asStateFlow()
    private val _queued = MutableStateFlow(emptyList<Video>())

    /** See [WatchQueue.queued]. */
    val queued: StateFlow<List<Video>> = _queued.asStateFlow()

    private val _around = MutableStateFlow(Around())
    val around: StateFlow<Around> = _around.asStateFlow()

    /** Whether it's up to a TV what comes next. */
    var isAlong = false

    init {
        val handler = Handler(player.applicationLooper)
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                // Only once the others have learned that this one is over.
                if (playbackState == STATE_ENDED) handler.post(::goOnWithChosen)
            }
        })
    }

    /** What the user has chosen is played in a row. Before what's only suggested it's up to [UpNext]. */
    private fun goOnWithChosen() {
        if (player.playbackState == STATE_ENDED && player.playWhenReady && queue.isNextChosen && !isAlong) goOn()
    }

    /** Plays the next video, if there's any. */
    fun goOn() {
        play(queue.goToNext() ?: return)
        invalidateState()
    }

    /** See [WatchQueue.suggest]. */
    fun suggest(videoId: String, videos: List<Video>) {
        queue.suggest(videoId, videos)
        invalidateState()
    }

    /** What the current [video] is, if nothing but its id has been known. */
    fun learn(video: Video) {
        val item = player.currentMediaItem?.takeIf { it.mediaId == video.id && it.mediaMetadata.title.isNullOrBlank() } ?: return
        val known = VideoItems.video(item)
        val learned = video.copy(isShorts = known.isShorts, isSoundOnly = known.isSoundOnly)
        queue.open(learned)
        // It goes on playing.
        player.replaceMediaItem(player.currentMediaItemIndex, VideoItems.create(learned))
    }

    fun change(change: QueueChange) {
        when (change.action) {
            QueueChange.Action.PlayNext -> queue.enqueue(change.video, isFirst = true)
            QueueChange.Action.Add -> queue.enqueue(change.video, isFirst = false)
            QueueChange.Action.Remove -> queue.remove(change.video.id)
            QueueChange.Action.Play -> play(queue.goToQueued(change.video.id))
        }
        // Perhaps it's just what the player was waiting for.
        goOnWithChosen()
        invalidateState()
    }

    fun clearQueued() {
        queue.clearQueued()
        invalidateState()
    }

    override fun getState(): State {
        val state = super.getState()
        // Asked for whenever anything has changed.
        _next.value = queue.next?.let { Next(it, isChosen = queue.isNextChosen) }
        _queued.value = queue.queued
        _around.value = Around(queue.current, queue.ahead(AHEAD), queue.previous)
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
        val index = startIndex.coerceIn(0, maxOf(0, mediaItems.lastIndex))
        when (mediaItems.size) {
            0 -> queue.clear()
            1 -> queue.open(VideoItems.video(mediaItems[0]))
            else -> queue.open(mediaItems.map(VideoItems::video), index)
        }
        val item = mediaItems.getOrNull(index)
        // Only what's around it has changed.
        if (item != null && isPlayingAt(item, startPositionMs)) return Futures.immediateVoidFuture()
        val position = if (startPositionMs == C.TIME_UNSET && item != null) positionOf(VideoItems.video(item)) else startPositionMs
        if (item == null) return super.handleSetMediaItems(emptyList(), 0, position)
        open(item, position)
        return Futures.immediateVoidFuture()
    }

    /** The rest of a list may come once it's known. */
    override fun handleAddMediaItems(index: Int, mediaItems: List<MediaItem>): ListenableFuture<*> {
        queue.append(mediaItems.map(VideoItems::video))
        return Futures.immediateVoidFuture()
    }

    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int): ListenableFuture<*> {
        queue.clear()
        return super.handleRemoveMediaItems(fromIndex, toIndex)
    }

    private fun isPlayingAt(item: MediaItem, positionMs: Long): Boolean =
        player.currentMediaItem?.let { VideoItems.areSame(it, item) } == true && positionMs != C.TIME_UNSET &&
            player.playbackState.let { it == STATE_BUFFERING || it == STATE_READY } &&
            abs(player.currentPosition - positionMs) < SAME_PLACE_MS

    private fun play(video: Video?): ListenableFuture<*> {
        if (video != null) {
            open(VideoItems.create(video), positionOf(video))
            player.prepare()
            player.play()
        }
        return Futures.immediateVoidFuture()
    }

    private fun positionOf(video: Video): Long = resumeMs(video) ?: C.TIME_UNSET

    /** @property isChosen see [WatchQueue.isNextChosen] */
    data class Next(val video: Video, val isChosen: Boolean)

    companion object {
        /** How many of the next ones [around] tells. */
        const val AHEAD = 4

        /** A position is a little late by the time it gets here. */
        private const val SAME_PLACE_MS = 2_000L
        private val NEXT = intArrayOf(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
        private val PREVIOUS = intArrayOf(Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
    }
}
