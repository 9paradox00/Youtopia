package io.github.smarttubemobile.playback

import androidx.media3.common.Player
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UpNextTest {
    private val hasNext = MutableStateFlow(true)
    private val isEnabled = MutableStateFlow(true)
    private val isSeen = MutableStateFlow(true)
    private var started = 0

    private fun test(block: suspend TestScope.(UpNext) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val upNext = UpNext(hasNext, isEnabled, isSeen, backgroundScope, goOn = { started++ }, now = { currentTime })
        upNext.onPlayWhenReadyChanged(true, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        upNext.onPlaybackStateChanged(Player.STATE_READY)
        block(upNext)
    }

    private fun UpNext.end() = onPlaybackStateChanged(Player.STATE_ENDED)

    @Test
    fun goesOnAfterTheCountdown() = test { upNext ->
        advanceTimeBy(60_000)
        assertNull(upNext.startsAtMs.value)
        upNext.end()
        assertEquals(68_000L, upNext.startsAtMs.value)
        advanceTimeBy(7_900)
        assertEquals(0, started)
        advanceTimeBy(200)
        assertEquals(1, started)
        assertNull(upNext.startsAtMs.value)
    }

    @Test
    fun staysWhenAskedToButOnlyOnce() = test { upNext ->
        upNext.end()
        upNext.stay()
        assertNull(upNext.startsAtMs.value)
        advanceTimeBy(60_000)
        assertEquals(0, started)
        upNext.onPlaybackStateChanged(Player.STATE_READY)
        upNext.end()
        advanceTimeBy(8_100)
        assertEquals(1, started)
    }

    @Test
    fun playingAgainOrPausingEndsTheCountdown() = test { upNext ->
        upNext.end()
        upNext.onPlaybackStateChanged(Player.STATE_BUFFERING)
        assertNull(upNext.startsAtMs.value)
        upNext.end()
        // Like the sleep timer does.
        upNext.onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        assertNull(upNext.startsAtMs.value)
        advanceTimeBy(60_000)
        assertEquals(0, started)
    }

    @Test
    fun doesNothingWhenTurnedOffOrWithoutSuggestion() = test { upNext ->
        isEnabled.value = false
        upNext.end()
        advanceTimeBy(60_000)
        assertEquals(0, started)
        upNext.onPlaybackStateChanged(Player.STATE_READY)
        isEnabled.value = true
        hasNext.value = false
        upNext.end()
        assertNull(upNext.startsAtMs.value)
        // It may take a while to find one.
        hasNext.value = true
        advanceTimeBy(8_100)
        assertEquals(1, started)
    }

    @Test
    fun goesOnAtOnceWhenNobodyLooks() = test { upNext ->
        isSeen.value = false
        upNext.end()
        advanceTimeBy(10)
        assertEquals(1, started)
    }

    @Test
    fun leavingTheAppDuringTheCountdownRefuses() = test { upNext ->
        upNext.end()
        isSeen.value = false
        advanceTimeBy(60_000)
        assertEquals(0, started)
        isSeen.value = true
        advanceTimeBy(60_000)
        assertEquals(0, started)
    }
}
