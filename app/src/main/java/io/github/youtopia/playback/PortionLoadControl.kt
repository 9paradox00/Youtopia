package io.github.youtopia.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.upstream.DefaultAllocator

/**
 * Loads a lot at once and then nothing for a while. Media3 itself loads a little all the time, and the network, mobile
 * above all, never gets to rest: https://developer.android.com/develop/connectivity/network-ops/network-access-optimization
 *
 * Of the open Short less is loaded in advance than of other videos. Most of it would be thrown away with the next swipe,
 * while it'd hold up the beginnings of the next ones.
 */
@OptIn(UnstableApi::class)
class PortionLoadControl : DefaultLoadControl(
    DefaultAllocator(/* trimOnReset= */ true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
    /* minBufferMs= */ HIGH_MS,
    /* minBufferForLocalPlaybackMs= */ HIGH_MS,
    /* maxBufferMs= */ HIGH_MS,
    /* maxBufferForLocalPlaybackMs= */ HIGH_MS,
    DEFAULT_BUFFER_FOR_PLAYBACK_MS,
    DEFAULT_BUFFER_FOR_PLAYBACK_FOR_LOCAL_PLAYBACK_MS,
    DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
    DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_FOR_LOCAL_PLAYBACK_MS,
    DEFAULT_TARGET_BUFFER_BYTES,
    DEFAULT_PRIORITIZE_TIME_OVER_SIZE_THRESHOLDS,
    DEFAULT_PRIORITIZE_TIME_OVER_SIZE_THRESHOLDS_FOR_LOCAL_PLAYBACK,
    BACK_MS,
    /* retainBackBufferFromKeyframe= */ true,
) {
    /** Whether what's open is a Short. It's asked for on the playback thread. */
    @Volatile
    var isForShort = false

    /** What's ahead has just been seen, and the next place is before it. */
    @Volatile
    var isRewinding = false
    private var isLoading = true

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        val should = super.shouldContinueLoading(parameters)
        if (parameters.playerId == PlayerId.PRELOAD) return should
        if (isRewinding) return should && parameters.bufferedDurationUs < REWINDING_US
        val low = if (isForShort) SHORT_LOW_US else LOW_US
        val high = if (isForShort) SHORT_HIGH_US else HIGH_MS * 1_000L
        // What's loaded lasts less at a higher speed.
        val bufferedUs = (parameters.bufferedDurationUs / parameters.playbackSpeed.coerceAtLeast(1f)).toLong()
        // In between it goes on as it was. It may also be told to stop because there's no more room.
        if (bufferedUs < low) isLoading = true
        else if (!should || bufferedUs >= high) isLoading = false
        return should && isLoading
    }

    private companion object {
        // Above the 25 s with which the player no longer lowers the quality when the network gets slower.
        const val LOW_US = 30 * C.MICROS_PER_SECOND
        const val HIGH_MS = 70_000
        const val REWINDING_US = 200_000L

        /** What has been played stays for a while, to go back without loading it again. It counts towards the same limit of memory. */
        const val BACK_MS = 15_000
        const val SHORT_LOW_US = 12 * C.MICROS_PER_SECOND
        const val SHORT_HIGH_US = 25 * C.MICROS_PER_SECOND
    }
}
