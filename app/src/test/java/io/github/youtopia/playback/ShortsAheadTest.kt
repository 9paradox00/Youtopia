package io.github.youtopia.playback

import android.app.Application
import android.os.Looper
import androidx.media3.common.Player
import androidx.media3.exoplayer.source.preload.DefaultPreloadManager
import androidx.media3.exoplayer.source.preload.DefaultPreloadManager.PreloadStatus
import androidx.media3.test.utils.robolectric.RobolectricUtil.runMainLooperUntil
import io.github.youtopia.data.QuickStreams
import io.github.youtopia.data.Video
import io.github.youtopia.data.stub
import java.io.IOException
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ShortsAheadTest {
    private val shorts = listOf("a", "b", "c", "d", "e").map { Video(it, it, isShorts = true) }
    private val videos = FakeVideos()
    private var bufferedMs = 0L
    private val player = stub<Player>(
        "getPlaybackState" to { Player.STATE_READY },
        "getTotalBufferedDuration" to { bufferedMs },
        "getBufferedPosition" to { bufferedMs },
        "getDuration" to { 30_000L },
    )
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private val around = MutableStateFlow(Around())
    private val lookedUp = mutableListOf<String>()
    private val control = ShortsAheadControl()
    private val ahead = control.let {
        val manager = DefaultPreloadManager.Builder(RuntimeEnvironment.getApplication(), ShortsAheadOrder(), it).setMediaSourceFactory(videos).build()
        ShortsAhead(player, manager, it, PortionLoadControl(), QuickStreams(scope, { id, _, _ -> lookedUp += id; null }, { error("Not asked for") }, { 0 }), scope).apply { follow(around) }
    }

    @After
    fun tearDown() {
        scope.cancel()
        ahead.release()
    }

    private fun open(index: Int) = ahead.open(VideoItems.create(shorts[index])).also {
        around.value = Around(shorts[index], shorts.drop(index + 1).take(QueuePlayer.AHEAD), shorts.getOrNull(index - 1))
    }

    @Test
    fun nextOnesAreMadeOnceTheOpenOneHasEnough() {
        open(1)
        assertEquals(listOf("b"), videos.opened)
        assertEquals("where to load them from is asked at once", listOf("c", "d", "e"), lookedUp)
        bufferedMs = 6_000
        runMainLooperUntil { videos.opened.size == 5 }
        assertEquals(setOf("a", "b", "c", "d", "e"), videos.opened.toSet())
    }

    @Test
    fun whatWasLoadedAheadIsWhatIsPlayed() {
        bufferedMs = 6_000
        open(0)
        runMainLooperUntil { videos.opened.size == 5 }
        val next = open(1)
        assertNotNull(next)
        assertSame(next, ahead.open(VideoItems.create(shorts[1])))
        repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }
        assertEquals("each only once", listOf("a", "b", "c", "d", "e"), videos.opened)
    }

    @Test
    fun firstOneIsReadyBeforeItsOpened() {
        ahead.prepare(shorts.take(3))
        runMainLooperUntil { "a" in videos.opened }
        assertEquals(PreloadStatus.PRELOAD_STATUS_SOURCE_PREPARED, control.getTargetPreloadStatus(1))
        ahead.open(VideoItems.create(shorts[0]))
        assertEquals(1, videos.opened.count { it == "a" })
        assertEquals(PreloadStatus.specifiedRangeLoaded(1_500), control.getTargetPreloadStatus(1))
    }

    @Test
    fun preparedOnesGoOnFromWhereTheyWere() {
        ahead.prepare(shorts.take(3))
        runMainLooperUntil { videos.opened.size == 3 }
        ahead.prepare(shorts.drop(1).take(3))
        runMainLooperUntil { "d" in videos.opened }
        assertEquals("each only once", listOf("a", "b", "c", "d"), videos.opened)
    }

    @Test
    fun oneThatFailsIsLookedUpAnewWhenOpened() {
        bufferedMs = 6_000
        ahead.open(VideoItems.create(shorts[0]))
        repeat(2) { videos.errors += IOException("No route") }
        around.value = Around(shorts[0], listOf(shorts[1]), null)
        runMainLooperUntil { "b" in videos.opened }
        videos.errors.clear()
        ahead.forget("b")
        open(1)
        assertEquals(2, videos.opened.count { it == "b" })
    }

    @Test
    fun otherVideosAreLeftToThePlayer() {
        assertNull(ahead.open(VideoItems.create(Video("v", "V"))))
    }

    @Test
    fun peopleMostlyGoOn() {
        val order = ShortsAheadOrder().apply { setCurrentPlayingIndex(5) }
        assertEquals(listOf(5, 6, 7, 4, 3), listOf(3, 4, 5, 6, 7).sortedWith(order::compare))
    }
}
