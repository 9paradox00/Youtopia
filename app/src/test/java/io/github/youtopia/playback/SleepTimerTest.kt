package io.github.youtopia.playback

import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import java.lang.reflect.Proxy
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SleepTimerTest {
    private var volume = 1f
    private var stopsAtEnd = false
    private var isPlaying = true
    private var state = Player.STATE_READY
    private var stops = 0

    /** How long the phone was fast asleep: coroutines don't count it. */
    private var asleepMs = 0L

    private val player = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(ExoPlayer::class.java)) { _, method, args ->
        when (method.name) {
            "setVolume" -> volume = args[0] as Float
            "setPauseAtEndOfMediaItems" -> stopsAtEnd = args[0] as Boolean
            "getPlayWhenReady" -> isPlaying
            "getPlaybackState" -> state
            "pause" -> isPlaying = false
            else -> error(method.name)
        }
    } as ExoPlayer

    private fun test(block: suspend TestScope.(SleepTimer) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        block(SleepTimer(player, Volume(player), backgroundScope, onStopped = { stops++ }, now = { currentTime + asleepMs }))
    }

    private fun TestScope.after(minutes: Int) = Sleep.After(minutes, currentTime + minutes * 60_000L)

    @Test
    fun getsQuieterThenStops() = test { timer ->
        timer.set(after(10))
        advanceTimeBy(589_900)
        assertEquals(1f, volume)
        advanceTimeBy(5_100)
        assertEquals(0.5f, volume, 0.02f)
        assertTrue(isPlaying)
        advanceTimeBy(5_100)
        assertFalse(isPlaying)
        assertEquals(1, stops)
        assertNull(timer.sleep.value)
        assertEquals(1f, volume)
    }

    @Test
    fun canBePutOffAtTheLastMoment() = test { timer ->
        timer.set(after(10))
        advanceTimeBy(598_000)
        assertTrue(volume < 0.3f)
        timer.set(after(15))
        assertEquals(1f, volume)
        advanceTimeBy(100_000)
        assertTrue(isPlaying)
        timer.set(null)
        advanceTimeBy(10_000_000)
        assertTrue(isPlaying)
        assertEquals(0, stops)
    }

    @Test
    fun saysNothingIfNothingPlays() = test { timer ->
        state = Player.STATE_ENDED
        timer.set(after(10))
        advanceTimeBy(700_000)
        assertNull(timer.sleep.value)
        assertEquals(0, stops)
    }

    @Test
    fun doesNotStopWhatIsBegunLater() = test { timer ->
        isPlaying = false
        timer.set(after(10))
        advanceTimeBy(60_000)
        asleepMs = 3_600_000
        isPlaying = true
        timer.onPlayWhenReadyChanged(true, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        assertNull(timer.sleep.value)
        advanceTimeBy(1_000_000)
        assertTrue(isPlaying)
    }

    @Test
    fun stopsAtEndOnce() = test { timer ->
        timer.set(Sleep.AtEnd)
        assertTrue(stopsAtEnd)
        timer.onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        assertEquals(Sleep.AtEnd, timer.sleep.value)
        timer.onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM)
        assertNull(timer.sleep.value)
        assertFalse(stopsAtEnd)
    }
}
