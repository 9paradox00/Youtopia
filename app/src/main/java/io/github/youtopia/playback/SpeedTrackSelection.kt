package io.github.youtopia.playback

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.TrackGroup
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.chunk.Chunk
import androidx.media3.exoplayer.source.chunk.MediaChunk
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.upstream.BandwidthMeter
import com.google.common.collect.ImmutableList

/**
 * Chooses the best quality that the network keeps up with. In addition to what Media3 does, it gives up a piece that
 * would come too late, so that a worse one comes in time.
 */
@OptIn(UnstableApi::class)
class SpeedTrackSelection private constructor(
    group: TrackGroup,
    tracks: IntArray,
    type: Int,
    private val meter: BandwidthMeter,
    checkpoints: List<AdaptationCheckpoint>,
) : AdaptiveTrackSelection(
    group, tracks, type, meter,
    MIN_FOR_INCREASE_MS,
    DEFAULT_MAX_DURATION_FOR_QUALITY_DECREASE_MS.toLong(),
    DEFAULT_MIN_DURATION_TO_RETAIN_AFTER_DISCARD_MS.toLong(),
    DEFAULT_MAX_WIDTH_TO_DISCARD,
    DEFAULT_MAX_HEIGHT_TO_DISCARD,
    /* bandwidthFraction= */ 1f,
    DEFAULT_BUFFERED_FRACTION_TO_LIVE_EDGE_FOR_QUALITY_INCREASE,
    checkpoints,
    Clock.DEFAULT,
) {
    private var watched: Chunk? = null
    private var watchedSinceMs = 0L

    /**
     * YouTube tells the highest bitrate a stream reaches, and most of it takes less. So the quality there is already is
     * kept a little longer, or else it'd change back and forth.
     */
    override fun canSelectFormat(format: Format, trackBitrate: Int, effectiveBitrate: Long): Boolean =
        trackBitrate <= if (indexOf(format) < selectedIndex) effectiveBitrate else effectiveBitrate * 115 / 100

    override fun shouldCancelChunkLoad(playbackPositionUs: Long, loadingChunk: Chunk, queue: List<MediaChunk>): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (loadingChunk !== watched) {
            watched = loadingChunk
            watchedSinceMs = now
        }
        val spentMs = now - watchedSinceMs
        if (loadingChunk !is MediaChunk || spentMs < SOON_MS) return false

        val bufferedMs = (loadingChunk.startTimeUs - playbackPositionUs) / 1000
        // With this much, the next one would be of the same quality.
        if (bufferedMs >= DEFAULT_MAX_DURATION_FOR_QUALITY_DECREASE_MS) return false

        val speed = meter.bitrateEstimate.coerceAtLeast(1)
        val current = indexOf(loadingChunk.trackFormat)
        // The best first.
        val suitable = (0 until length).firstOrNull { canSelectFormat(getFormat(it), getFormat(it).bitrate, speed) } ?: (length - 1)
        if (current == C.INDEX_UNSET || suitable <= current) return false

        val bits = loadingChunk.dataSpec.length.takeIf { it > 0 }?.times(8)
            ?: (loadingChunk.trackFormat.bitrate * loadingChunk.durationUs / 1_000_000)
        return isTooSlow(
            leftMs = bits * 1000 / speed - spentMs,
            insteadMs = getFormat(suitable).bitrate * (loadingChunk.durationUs / 1000) / speed,
            bufferedMs = bufferedMs,
        )
    }

    override fun disable() {
        watched = null
        super.disable()
    }

    class Factory : AdaptiveTrackSelection.Factory() {
        override fun createAdaptiveTrackSelection(
            group: TrackGroup,
            tracks: IntArray,
            type: Int,
            bandwidthMeter: BandwidthMeter,
            adaptationCheckpoints: ImmutableList<AdaptationCheckpoint>,
        ): AdaptiveTrackSelection = SpeedTrackSelection(group, tracks, type, bandwidthMeter, adaptationCheckpoints)
    }

    companion object {
        /** The better quality may come after a single piece of a worse one. */
        private const val MIN_FOR_INCREASE_MS = 5_000L
        private const val SOON_MS = 1_500L

        /**
         * Whether to load a piece again in a worse quality.
         *
         * @param leftMs what's left to load of it
         * @param insteadMs how long the worse one would take
         * @param bufferedMs what there is to play meanwhile
         */
        fun isTooSlow(leftMs: Long, insteadMs: Long, bufferedMs: Long): Boolean =
            leftMs > bufferedMs && insteadMs * 2 < leftMs
    }
}
