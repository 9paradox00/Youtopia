package io.github.youtopia.tv

import io.github.youtopia.data.Video
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Has the phone play what a TV plays, at the same moment. The TV leads: whatever is done there is done here. Here the video
 * can only be paused, and then catches up once it goes on.
 *
 * To be used on the main thread.
 *
 * @param now see [TvControl]
 */
class TvAlong(private val control: TvControl, private val phone: Phone, private val now: () -> Long) {
    /** What plays on the phone. */
    interface Phone {
        val videoId: String?

        /** Whether it's meant to play, even if it's still loading. */
        val isPlaying: Boolean

        /** Whether it's loaded enough for [positionMs] to tell how far behind it is. */
        val isReady: Boolean
        val positionMs: Long

        /** Plays it from there. */
        fun open(video: Video, positionMs: Long)
        fun play()
        fun pause()
        fun seekTo(positionMs: Long)
    }

    private var openedId: String? = null

    /** What the phone has been told the last time. If it does otherwise, it's the user's wish. */
    private var isToPlay = false

    /** How long it takes the phone to go on from another place. */
    private var delayMs = 0L
    private var soughtAtMs = Long.MIN_VALUE / 2

    /** Until the remote control is left, or another video is opened on the phone. */
    suspend fun follow() {
        var last: TvControl.State? = null
        while (control.job.isActive) {
            val state = control.state.value
            if (!step(state, isNews = state != last)) return
            last = state
            withTimeoutOrNull(CHECKED_EVERY_MS.milliseconds) { control.state.first { it != state } }
        }
        phone.pause()
    }

    /** @return false once another video is open on the phone */
    private fun step(state: TvControl.State, isNews: Boolean): Boolean {
        if (openedId != null && phone.videoId != openedId) return false
        val playing = state.playing?.takeIf { state.isOn }
        if (playing == null) {
            setPlaying(false)
            return true
        }
        val positionMs = playing.positionMs(now())
        if (playing.video.id != openedId) {
            openedId = playing.video.id
            isToPlay = true
            phone.open(playing.video, positionMs)
            return true
        }
        val isGoingThere = state.isAppSeen && !state.isAdOn && playing.progress.state == TvProgress.State.Playing
        // Paused here by the user.
        if (isGoingThere && isToPlay && !phone.isPlaying) return true
        setPlaying(isGoingThere)
        // A stream has no place to be at, and an ad has none of the video's.
        if (!phone.isReady || state.isAdOn || playing.video.isLive || playing.progress.durationMs <= 0) return true
        val behindMs = positionMs - phone.positionMs
        if (abs(behindMs) <= if (isGoingThere) CLOSE_MS else STILL_CLOSE_MS) return true
        val sinceMs = now() - soughtAtMs
        // It'd never come to play if it was sought all the time.
        if (!isNews && sinceMs < SOUGHT_EVERY_MS) return true
        if (!isNews && isGoingThere && sinceMs < SAME_SEEK_MS) delayMs = (delayMs + behindMs).coerceIn(0, MAX_DELAY_MS)
        soughtAtMs = now()
        phone.seekTo(positionMs + if (isGoingThere) delayMs else 0)
        return true
    }

    private fun setPlaying(isToPlay: Boolean) {
        if (isToPlay == this.isToPlay && phone.isPlaying == isToPlay) return
        this.isToPlay = isToPlay
        if (isToPlay) phone.play() else phone.pause()
    }

    private companion object {
        const val CHECKED_EVERY_MS = 1_000L

        /** The sound of both at once would echo anyway, and the eye doesn't see this much. */
        const val CLOSE_MS = 700L
        const val STILL_CLOSE_MS = 300L
        const val SOUGHT_EVERY_MS = 5_000L

        /** Later than this it's behind for another reason than having been sought. */
        const val SAME_SEEK_MS = 8_000L
        const val MAX_DELAY_MS = 4_000L
    }
}
