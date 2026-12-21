package io.github.smarttubemobile.playback

import android.app.Application
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import io.github.smarttubemobile.data.Video
import java.lang.reflect.Proxy
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WatchTrackerTest {
    private var item: MediaItem? = VideoItems.create(Video("a", "A"))
    private var positionMs = 0L
    private val kept = mutableMapOf<String, Long>()
    private val told = mutableListOf<Pair<String, Long>>()

    private val player = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
        when (method.name) {
            "getCurrentMediaItem" -> item
            "getPlaybackState" -> Player.STATE_READY
            "getCurrentPosition" -> positionMs
            "getDuration" -> 1_200_000L
            "isCurrentMediaItemLive" -> false
            else -> error(method.name)
        }
    } as Player

    private fun test(block: suspend TestScope.(WatchTracker) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        block(
            WatchTracker(
                player, backgroundScope,
                keep = { id, position, duration ->
                    assertEquals(1_200_000L, duration)
                    kept[id] = position
                },
                tell = { id, position -> told += id to position },
            ),
        )
    }

    private fun place(item: MediaItem?, positionMs: Long) =
        Player.PositionInfo(null, 0, item, null, 0, positionMs, positionMs, -1, -1)

    @Test
    fun tellsSoonThenNowAndThenAndOnPause() = test { tracker ->
        tracker.onIsPlayingChanged(true)
        repeat(10) { positionMs += 5_000; advanceTimeBy(5_001) }
        assertEquals(listOf("a" to 5_000L, "a" to 45_000L), told)
        tracker.onIsPlayingChanged(false)
        positionMs = 51_000
        tracker.onPlayWhenReadyChanged(false, 0)
        assertEquals("a" to 51_000L, told.last())
        advanceTimeBy(100_000)
        assertEquals(3, told.size)
        assertEquals(51_000L, kept["a"])
    }

    @Test
    fun keepsWhereLeftForAnotherOne() = test { tracker ->
        tracker.onIsPlayingChanged(true)
        advanceTimeBy(5_001)
        val left = item
        item = VideoItems.create(Video("b", "B"))
        tracker.onPositionDiscontinuity(place(left, 700_000), place(item, 0), Player.DISCONTINUITY_REASON_REMOVE)
        assertEquals("a" to 700_000L, told.last())
        assertEquals(700_000L, kept["a"])
        // Seeking isn't leaving, and what has only been opened hasn't been watched.
        tracker.onPositionDiscontinuity(place(item, 0), place(item, 9_000), Player.DISCONTINUITY_REASON_SEEK)
        tracker.stopped()
        assertEquals(2, told.size)
    }

    @Test
    fun shortsAreToldOfButNotKept() = test { tracker ->
        item = VideoItems.create(Video("s", "S", isShorts = true))
        tracker.onIsPlayingChanged(true)
        positionMs = 5_000
        advanceTimeBy(5_001)
        assertEquals(listOf("s" to 5_000L), told)
        item = VideoItems.create(Video("a", "A"))
        advanceTimeBy(5_001)
        assertEquals(setOf("a"), kept.keys)
    }
}
