package io.github.youtopia.playback

import android.app.Application
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.test.utils.robolectric.TestPlayerRunHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RewinderTest {
    private val time = TestCoroutineScheduler()
    private val loading = PortionLoadControl()
    private val player = FakeVideos().player()
    private val rewinder = Rewinder(player, loading, CoroutineScope(StandardTestDispatcher(time)), now = time::currentTime)

    private fun playFrom(positionMs: Long) {
        player.setMediaItems(listOf("a", "b").map { MediaItem.Builder().setMediaId(it).build() }, 0, positionMs)
        player.prepare()
        TestPlayerRunHelper.runUntilPlaybackState(player, Player.STATE_READY)
        player.play()
    }

    private fun hold(ms: Long) = time.advanceTimeBy(ms)

    @After
    fun release() = player.release()

    @Test
    fun goesBackTwiceAsFastAndPlaysOn() {
        playFrom(8_000)
        rewinder.start()
        hold(1_000)
        assertEquals(6_000f, player.currentPosition.toFloat(), 100f)
        assertTrue(player.isScrubbingModeEnabled && loading.isRewinding)
        rewinder.stop()
        val at = player.currentPosition
        hold(1_000)
        assertEquals(at, player.currentPosition)
        assertTrue(player.playWhenReady)
        assertFalse(player.isScrubbingModeEnabled || loading.isRewinding)
    }

    @Test
    fun staysAtTheBeginning() {
        playFrom(1_000)
        rewinder.start()
        hold(3_000)
        assertEquals(0, player.currentPosition)
    }

    @Test
    fun anotherVideoIsLeftAlone() {
        playFrom(8_000)
        rewinder.start()
        hold(500)
        player.seekToNextMediaItem()
        hold(1_000)
        assertEquals("b", player.currentMediaItem?.mediaId)
        assertEquals(0, player.currentPosition)
        assertFalse(player.isScrubbingModeEnabled || loading.isRewinding)
    }

    @Test
    fun pausedVideoStaysWhereItIs() {
        playFrom(8_000)
        player.pause()
        rewinder.start()
        hold(1_000)
        assertEquals(8_000, player.currentPosition)
        assertFalse(player.isScrubbingModeEnabled)
    }
}
