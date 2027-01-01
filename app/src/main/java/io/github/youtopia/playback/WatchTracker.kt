package io.github.youtopia.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import io.github.youtopia.data.Video
import io.github.youtopia.data.WatchPosition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Follows how far each video has been watched: now and then while it plays, and whenever it's paused, over or
 * left for another one.
 *
 * To be used on the main thread, [scope] included.
 *
 * @param keep where it was left, for videos one may go on with: not for Shorts and streams
 * @param tell the same for YouTube, not as often
 */
class WatchTracker(
    private val player: Player,
    private val scope: CoroutineScope,
    private val keep: (video: Video, positionMs: Long, durationMs: Long) -> Unit,
    private val tell: (videoId: String, positionMs: Long) -> Unit,
) : Player.Listener {
    /** @property video its title may only be learned later */
    private class Watched(var video: Video, val isLive: Boolean) {
        val id get() = video.id
        val isShorts get() = video.isShorts
        var durationMs = 0L
        var ticks = 0

        /** Whether it has played since the user went to another place in it. */
        var isFollowed = false

        /** The farthest place once it has been watched to the end, otherwise 0. */
        private var endMs = 0L

        /** Where it is to be taken to have been left: who goes back to some place after the end has still watched it. */
        fun reached(positionMs: Long): Long {
            if (!isLive && !isShorts && WatchPosition(positionMs, durationMs, atMs = 0).isWatched) endMs = maxOf(endMs, positionMs)
            return if (endMs > 0) endMs else positionMs
        }
    }

    private var watched: Watched? = null
    private var ticking: Job? = null

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        ticking?.cancel()
        if (isPlaying) ticking = scope.launch {
            while (true) {
                delay(TICK_MS)
                tick()
            }
        }
    }

    private fun tick() {
        val video = current() ?: return
        video.ticks++
        video.isFollowed = true
        note(video, player.currentPosition, isTold = video.ticks % TELLING_TICKS == 1)
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (!playWhenReady) stopped()
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED) stopped()
    }

    /** By now the player has the next one already. */
    @OptIn(UnstableApi::class)
    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        val video = watched ?: return
        if (oldPosition.mediaItem?.mediaId != video.id) return
        if (newPosition.mediaItem?.mediaId == video.id) {
            // A place only looked at on the way to another one hasn't been watched.
            if (video.isFollowed) video.reached(oldPosition.positionMs)
            video.isFollowed = false
            return
        }
        watched = null
        note(video, oldPosition.positionMs, isTold = true)
    }

    /** To be called before the player is released as well. */
    fun stopped() {
        note(current() ?: return, player.currentPosition, isTold = true)
    }

    private fun current(): Watched? {
        val item = player.currentMediaItem ?: return null
        // Until then it isn't known how long it is, nor where it is.
        if (player.playbackState != Player.STATE_READY && player.playbackState != Player.STATE_ENDED) return null
        val video = watched?.takeIf { it.id == item.mediaId }
            ?: Watched(VideoItems.video(item), player.isCurrentMediaItemLive).also { watched = it }
        video.video = VideoItems.video(item)
        video.durationMs = player.duration.takeIf { it != C.TIME_UNSET } ?: 0
        return video
    }

    private fun note(video: Watched, positionMs: Long, isTold: Boolean) {
        // One that was opened and closed at once hasn't been watched.
        if (video.ticks == 0) return
        val reachedMs = video.reached(positionMs)
        if (video.durationMs > 0 && !video.isLive && !video.isShorts) keep(video.video, reachedMs, video.durationMs)
        if (isTold) tell(video.id, reachedMs)
    }

    private companion object {
        const val TICK_MS = 5_000L
        /** The first one, then every 40 seconds. */
        const val TELLING_TICKS = 8
    }
}
