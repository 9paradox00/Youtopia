package io.github.smarttubemobile.playback

import android.os.SystemClock
import androidx.media3.common.Player
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Goes on with the suggested video some time after the current one is over, so that there's time to refuse. With nobody
 * looking there's nothing to wait for, and it goes on at once. A list has its own way, see [QueuePlayer].
 *
 * To be used on the main thread, [scope] included. It listens to the player.
 *
 * @param hasNext whether there's a suggestion
 * @param isEnabled whether the user wants it at all
 * @param isSeen whether any of the app is on the screen, a small window included
 * @param now what [startsAtMs] is counted by
 */
class UpNext(
    hasNext: Flow<Boolean>,
    isEnabled: Flow<Boolean>,
    isSeen: Flow<Boolean>,
    scope: CoroutineScope,
    private val goOn: () -> Unit,
    private val now: () -> Long = SystemClock::elapsedRealtime,
) : Player.Listener {
    private val _startsAtMs = MutableStateFlow<Long?>(null)

    /** When the next video begins, null unless it's about to. */
    val startsAtMs: StateFlow<Long?> = _startsAtMs.asStateFlow()

    private val isOver = MutableStateFlow(false)
    private var playbackState = Player.STATE_IDLE
    private var playWhenReady = false

    init {
        scope.launch {
            combine(isOver, hasNext, isEnabled, isSeen) { isOver, hasNext, isEnabled, isSeen ->
                if (isOver && hasNext && isEnabled) isSeen else null
            }.distinctUntilChanged().collectLatest(::offer)
        }
    }

    /** Not to go on by itself after the video that's just over. */
    fun stay() {
        isOver.value = false
    }

    /** @param isSeen null if it isn't the time */
    private suspend fun offer(isSeen: Boolean?) {
        val wasOffered = _startsAtMs.value != null
        _startsAtMs.value = null
        when {
            isSeen == null -> Unit
            isSeen -> {
                _startsAtMs.value = now() + COUNTDOWN_MS
                delay(COUNTDOWN_MS.milliseconds)
                _startsAtMs.value = null
                goOn()
            }
            // Who leaves the app now has had enough.
            wasOffered -> stay()
            else -> {
                // The sleep timer may be about to stop it here.
                delay(1.milliseconds)
                goOn()
            }
        }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        this.playbackState = playbackState
        update()
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        this.playWhenReady = playWhenReady
        update()
    }

    private fun update() {
        isOver.value = playbackState == Player.STATE_ENDED && playWhenReady
    }

    companion object {
        const val COUNTDOWN_MS = 8_000L
    }
}
