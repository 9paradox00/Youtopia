package io.github.youtopia.playback

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Goes back through the video at twice its speed. No player for Android plays backwards: a frame can only be decoded
 * after those before it. So it's one seek after another, as many as the decoder has time for.
 *
 * @param now in milliseconds
 */
@OptIn(UnstableApi::class)
class Rewinder(
    private val player: ExoPlayer,
    private val loading: PortionLoadControl,
    private val scope: CoroutineScope,
    private val now: () -> Long = SystemClock::elapsedRealtime,
) {
    private var going: Job? = null

    /** The place of the last frame shown on the way, told on the playback thread. */
    @Volatile
    private var shownMs: Long? = null
    private val onFrame = VideoFrameMetadataListener { presentationTimeUs, _, _, _ -> shownMs = presentationTimeUs / 1_000 }

    fun start() {
        if (going != null || !player.isPlaying || player.isCurrentMediaItemLive) return
        val videoId = player.currentMediaItem?.mediaId
        val from = player.currentPosition
        val startedAt = now()
        shownMs = null
        loading.isRewinding = true
        // The sound is off meanwhile. The player itself passes over the places it has no time for.
        player.setScrubbingModeEnabled(true)
        player.setVideoFrameMetadataListener(onFrame)
        going = scope.launch {
            var last = from
            while (player.currentMediaItem?.mediaId == videoId) {
                val to = (from - (now() - startedAt) * SPEED).coerceAtLeast(0)
                if (to != last) player.seekTo(to)
                last = to
                delay(STEP_MS)
            }
            // It's another video already.
            shownMs = null
            stop()
        }
    }

    /** It plays on from what's seen, which may be a little behind the place it was on the way to. */
    fun stop() {
        val job = going ?: return
        going = null
        job.cancel()
        player.clearVideoFrameMetadataListener(onFrame)
        shownMs?.let { if (it > player.currentPosition) player.seekTo(it) }
        loading.isRewinding = false
        player.setScrubbingModeEnabled(false)
    }

    private companion object {
        const val SPEED = 2
        const val STEP_MS = 33L
    }
}
