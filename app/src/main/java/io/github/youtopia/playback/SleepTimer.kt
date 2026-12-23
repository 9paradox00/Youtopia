package io.github.youtopia.playback

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** When playback is to stop by itself. */
sealed interface Sleep {
    /** @property atMs by [SystemClock.elapsedRealtime], [minutes] after it was asked for */
    data class After(val minutes: Int, val atMs: Long) : Sleep {
        constructor(minutes: Int) : this(minutes, SystemClock.elapsedRealtime() + minutes * 60_000L)
    }

    /** At the end of whichever video is playing then: neither the next one of a list nor the same one again begins. */
    data object AtEnd : Sleep
}

/**
 * Stops playback when asked to, once. By the time it's quieter and quieter first: who's still awake can put it off.
 *
 * To be used on the main thread, [scope] included.
 *
 * @param onStopped the time has come and something was playing
 * @param now what [Sleep.After] is counted by
 */
@OptIn(UnstableApi::class)
class SleepTimer(
    private val player: ExoPlayer,
    private val volume: Volume,
    private val scope: CoroutineScope,
    private val onStopped: () -> Unit,
    private val now: () -> Long = SystemClock::elapsedRealtime,
) : Player.Listener {
    private val _sleep = MutableStateFlow<Sleep?>(null)

    /** Null if it isn't set. */
    val sleep: StateFlow<Sleep?> = _sleep.asStateFlow()
    private var job: Job? = null

    fun set(sleep: Sleep?) {
        job?.cancel()
        volume.fade = 1f
        player.pauseAtEndOfMediaItems = sleep == Sleep.AtEnd
        _sleep.value = sleep
        job = if (sleep is Sleep.After) scope.launch { stopAt(sleep.atMs) } else null
    }

    private suspend fun stopAt(atMs: Long) {
        delay((atMs - FADE_MS - now()).milliseconds)
        while (now() < atMs) {
            volume.fade = ((atMs - now()) / FADE_MS.toFloat()).coerceIn(0f, 1f)
            delay(FADE_STEP_MS.milliseconds)
        }
        val wasPlaying = player.playWhenReady &&
            (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
        // After the end as well, or the next video would begin.
        if (player.playWhenReady) player.pause()
        set(null)
        if (wasPlaying) onStopped()
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        val sleep = _sleep.value
        val isOver = when (sleep) {
            Sleep.AtEnd -> reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM
            // While nothing plays the phone may be fast asleep, and the coroutine with it. It mustn't stop what is begun later.
            is Sleep.After -> playWhenReady && now() >= sleep.atMs
            null -> false
        }
        if (isOver) set(null)
    }

    private companion object {
        const val FADE_MS = 10_000L
        const val FADE_STEP_MS = 100L
    }
}
