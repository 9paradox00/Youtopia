package io.github.youtopia.playback

import android.app.Application
import android.os.Looper
import androidx.media3.common.Player
import androidx.media3.test.utils.robolectric.RobolectricUtil.runMainLooperUntil
import io.github.youtopia.data.Video
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class QueuePlayerTest {
    private val a = Video("a", "A")
    private val b = Video("b", "B")
    private val c = Video("c", "C")
    private val d = Video("d", "D")

    private val videos = FakeVideos()
    private val player = videos.player()
    private val left = mutableMapOf<String, Long>()
    private val queue = QueuePlayer(player, { left[it.id] })

    @After
    fun tearDown() = player.release()

    private fun open(vararg list: Video, at: Int = 0) {
        queue.setMediaItems(list.map(VideoItems::create), at, 0)
        queue.prepare()
        queue.play()
    }

    /** Until the player stops, having gone through whatever it goes through by itself. */
    private fun playToTheEnd() {
        fun isOver() = player.playbackState == Player.STATE_ENDED
        runMainLooperUntil {
            if (isOver()) shadowOf(Looper.getMainLooper()).idle()
            isOver()
        }
    }

    @Test
    fun listIsPlayedInARow() {
        open(a, b, c, at = 1)
        playToTheEnd()
        assertEquals(listOf("b", "c"), videos.opened)
        assertFalse(queue.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
        assertTrue(queue.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS))
    }

    @Test
    fun suggestedVideoWaitsToBeAskedFor() {
        open(a)
        queue.suggest("a", listOf(b))
        playToTheEnd()
        assertEquals(listOf("a"), videos.opened)
        assertEquals(QueuePlayer.Next(b, isChosen = false), queue.next.value)
        queue.seekToNext()
        assertEquals("b", queue.currentMediaItem?.mediaId)
        assertNull(queue.next.value)
    }

    @Test
    fun queuedVideosArePlayedInARowAndThenTheRestOfTheList() {
        open(a, d)
        queue.change(QueueChange(QueueChange.Action.Add, b))
        queue.change(QueueChange(QueueChange.Action.PlayNext, c))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(c, b), queue.queued.value)
        assertEquals(QueuePlayer.Next(c, isChosen = true), queue.next.value)
        playToTheEnd()
        assertEquals(listOf("a", "c", "b", "d"), videos.opened)
        assertEquals(emptyList<Video>(), queue.queued.value)
    }

    @Test
    fun videoQueuedAfterTheEndBeginsAtOnce() {
        open(a)
        playToTheEnd()
        queue.change(QueueChange(QueueChange.Action.Add, b))
        assertEquals("b", queue.currentMediaItem?.mediaId)
        playToTheEnd()
        assertEquals(listOf("a", "b"), videos.opened)
    }

    @Test
    fun queuedVideoWaitsWhilePaused() {
        open(a)
        playToTheEnd()
        queue.pause()
        queue.change(QueueChange(QueueChange.Action.Add, b))
        assertEquals("a", queue.currentMediaItem?.mediaId)
    }

    @Test
    fun anyOfTheQueuedCanBePlayedOrTakenOut() {
        open(a)
        listOf(b, c, d).forEach { queue.change(QueueChange(QueueChange.Action.Add, it)) }
        queue.change(QueueChange(QueueChange.Action.Remove, b))
        queue.change(QueueChange(QueueChange.Action.Play, d))
        assertEquals("d", queue.currentMediaItem?.mediaId)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(c), queue.queued.value)
        queue.clearQueued()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(emptyList<Video>(), queue.queued.value)
    }

    @Test
    fun videoGoesOnFromWhereItWasLeft() {
        left["b"] = 4_000
        open(a, b)
        queue.seekToNext()
        assertEquals("b", queue.currentMediaItem?.mediaId)
        assertEquals(4_000L, queue.currentPosition)
    }

    @Test
    fun listAroundTheVideoThatIsPlayingDoesNotInterruptIt() {
        open(a)
        runMainLooperUntil { player.isPlaying }
        queue.setMediaItems(listOf(b, a, c).map(VideoItems::create), 1, player.currentPosition)
        assertTrue(player.isPlaying)
        assertEquals(listOf("a"), videos.opened)
        queue.seekToPrevious()
        assertEquals("b", queue.currentMediaItem?.mediaId)
    }

    @Test
    fun pictureCanBeAskedForWhileTheSoundIsPlaying() {
        open(a.copy(isSoundOnly = true))
        runMainLooperUntil { player.playbackState == Player.STATE_READY }
        queue.setMediaItem(VideoItems.create(a), player.currentPosition)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(VideoItems.video(queue.currentMediaItem!!).isSoundOnly)
    }

    @Test
    fun whatIsAroundTheOpenOneIsTold() {
        open(a, b, c, d, at = 1)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(Around(b, listOf(c, d), a), queue.around.value)
        queue.seekToNext()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(Around(c, listOf(d), b), queue.around.value)
    }

    @Test
    fun whatTheVideoIsMayBeLearnedWhileItsPlaying() {
        open(Video("a", ""))
        runMainLooperUntil { player.playbackState == Player.STATE_READY }
        queue.learn(b)
        assertEquals("not about another one", "", queue.mediaMetadata.title.toString())
        queue.learn(Video("a", "A", author = "Channel"))
        runMainLooperUntil { queue.mediaMetadata.title == "A" }
        assertEquals("A", queue.mediaMetadata.title)
        assertEquals("Channel", queue.mediaMetadata.artist)
        assertEquals("it goes on", listOf("a"), videos.opened)
        assertEquals("A", queue.around.value.current?.title)
        queue.learn(Video("a", "Other"))
        assertEquals("only if nothing is known", "A", queue.mediaMetadata.title)
    }
}
