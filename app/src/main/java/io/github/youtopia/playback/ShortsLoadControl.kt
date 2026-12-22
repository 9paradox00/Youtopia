package io.github.youtopia.playback

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId

/**
 * Loads less of the open Short in advance than of other videos. Most of it would be thrown away with the next swipe, while
 * it'd hold up the beginnings of the next ones.
 */
@OptIn(UnstableApi::class)
class ShortsLoadControl : DefaultLoadControl() {
    /** Whether what's open is a Short. It's asked for on the playback thread. */
    @Volatile
    var isForShort = false
    private var isLoading = true

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        val should = super.shouldContinueLoading(parameters)
        if (!isForShort || parameters.playerId == PlayerId.PRELOAD) return should
        // In between it goes on as it was: the network rests longer than if it loaded a little all the time.
        if (parameters.bufferedDurationUs < LOW_US) isLoading = true
        else if (parameters.bufferedDurationUs >= HIGH_US) isLoading = false
        return should && isLoading
    }

    private companion object {
        const val LOW_US = 12_000_000L
        const val HIGH_US = 25_000_000L
    }
}
