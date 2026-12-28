package io.github.youtopia.playback

import android.app.Application
import io.github.youtopia.data.AppError
import io.github.youtopia.data.SkipCategory
import io.github.youtopia.data.SkipSegment
import io.github.youtopia.data.Video
import io.github.youtopia.data.WatchPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlaybackStatusTest {
    private val segments = listOf(
        SkipSegment(1_000, 5_000, SkipCategory.Intro),
        SkipSegment(60_000, 90_000, SkipCategory.Sponsor),
    )

    @Test
    fun statusGoesThroughBundle() {
        listOf(
            PlaybackStatus(),
            PlaybackStatus(AppError.Network, segments = segments),
            PlaybackStatus(AppError.VideoUnavailable("Private video")),
            PlaybackStatus(AppError.VideoUnavailable(null)),
            PlaybackStatus(AppError.VideoUnavailable("Sign in", needsAccount = true)),
            PlaybackStatus(AppError.Unknown, "DECODING_FAILED"),
            PlaybackStatus(next = Video("a", "A", author = "B", badge = "3:07", watched = WatchPosition(1, 2, 3)), nextAtMs = 5_000),
            PlaybackStatus(sleep = Sleep.After(15, 900_123)),
            PlaybackStatus(segments = segments, sleep = Sleep.AtEnd),
            PlaybackStatus(queued = listOf(Video("a", "A", subtitle = "B"), Video("c", "C"))),
        ).forEach { assertEquals(it, PlaybackStatus.from(it.toBundle())) }
    }

    @Test
    fun queueChangeGoesThroughBundle() {
        val change = QueueChange(QueueChange.Action.PlayNext, Video("a", "A", thumbnailUrl = "https://a"))
        assertEquals(change, PlaybackCommands.queueChange(PlaybackCommands.queueArgs(change)))
        assertNull(PlaybackCommands.queueChange(PlaybackCommands.queueArgs(null)))
    }

    @Test
    fun skippedSegmentGoesThroughBundle() {
        assertEquals(segments[1], PlaybackCommands.skippedSegment(PlaybackCommands.skippedArgs(segments[1])))
    }

    @Test
    fun videoItemKeepsIdAndMetadata() {
        val item = VideoItems.create(Video(id = "abc", title = "Title", author = "Author"))
        assertTrue(VideoItems.isVideo(item))
        assertEquals("abc", item.mediaId)
        assertEquals("Author", item.mediaMetadata.artist)

        // What a controller may send: no address.
        val stripped = item.buildUpon().setUri(null as String?).build()
        assertFalse(VideoItems.isVideo(stripped))
        assertEquals(item, VideoItems.playable(stripped))
    }
}
