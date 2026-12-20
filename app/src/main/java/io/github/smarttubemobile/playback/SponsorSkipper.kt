package io.github.smarttubemobile.playback

import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import io.github.smarttubemobile.data.SkipSegment

/**
 * Skips segments as playback comes to their beginning, each once: one who seeks into a segment, or back to it after it
 * was skipped, wants to see it. The player itself tells when it gets there, so nothing is polled.
 *
 * To be used on the main thread.
 */
@OptIn(UnstableApi::class)
class SponsorSkipper(private val player: ExoPlayer, private val onSkipped: (SkipSegment) -> Unit) {
    private var segments = emptyList<SkipSegment>()
    private val skipped = HashSet<SkipSegment>()
    private val messages = mutableListOf<PlayerMessage>()

    /** For the current video, which starts anew. */
    fun setSegments(segments: List<SkipSegment>) {
        this.segments = segments
        skipped.clear()
        arm()
    }

    fun clear() = setSegments(emptyList())

    /**
     * To be called whenever the current video is set to the player again, as after an error: the player drops the
     * messages along with the old item.
     */
    fun arm() {
        messages.forEach { it.cancel() }
        messages.clear()
        segments.filterNot(skipped::contains).mapTo(messages) { segment ->
            player.createMessage { _, _ -> skip(segment) }
                .setLooper(Looper.getMainLooper())
                .setPosition(0, segment.startMs)
                .send()
        }
    }

    private fun skip(segment: SkipSegment) {
        if (!skipped.add(segment)) return
        val duration = player.duration
        player.seekTo(if (duration > 0) segment.endMs.coerceAtMost(duration) else segment.endMs)
        onSkipped(segment)
    }
}
