package io.github.youtopia.playback

import android.app.Application
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class QualityTest {
    @Test
    fun linesFollowYouTube() {
        assertEquals(1080, qualityLines(1920, 1080))
        assertEquals("wide film", 1080, qualityLines(1920, 804))
        assertEquals("vertical", 1080, qualityLines(1080, 1920))
        assertEquals("4:3", 1080, qualityLines(1440, 1080))
        assertEquals(480, qualityLines(854, 480))
        assertEquals(240, qualityLines(426, 178))
        assertEquals(2160, qualityLines(3840, 2160))
    }

    @Test
    fun bestOfEachIsSorted() {
        val qualities = listOf(
            Quality(360, 640, 360, 30), Quality(1080, 1920, 1080, 30),
            Quality(1080, 1920, 1080, 60), Quality(720, 1280, 720, 30),
        ).bestOfEach()
        assertEquals(listOf("1080p60", "720p", "360p"), qualities.map { it.label })
        assertEquals(1080, qualities.closestTo(2160)?.lines)
        assertEquals(360, qualities.closestTo(480)?.lines)
        assertEquals(360, qualities.closestTo(144)?.lines)
        assertEquals(null, emptyList<Quality>().closestTo(720))
    }

    private fun video(mimeType: String, codecs: String, lines: Int, frameRate: Float = 30f) = Tracks.Group(
        TrackGroup(
            Format.Builder().setSampleMimeType(mimeType).setCodecs(codecs).setWidth(lines * 16 / 9).setHeight(lines).setFrameRate(frameRate).build(),
        ),
        false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(false),
    )

    private fun inVp9(vararg groups: Tracks.Group) = Tracks(groups.toList()).qualities().filter { it.isInVp9 }.map { it.lines }

    @Test
    fun vp9IsNoWorse() {
        val av1 = video(MimeTypes.VIDEO_AV1, "av01.0.08M.08", 1080)
        assertEquals(listOf(1080), inVp9(av1, video(MimeTypes.VIDEO_VP9, "vp9", 1080)))
        assertEquals("only smaller", listOf(720), inVp9(av1, video(MimeTypes.VIDEO_VP9, "vp9", 720)))
        assertEquals("fewer frames", emptyList<Int>(), inVp9(video(MimeTypes.VIDEO_AV1, "av01.0.09M.08", 1080, 60f), video(MimeTypes.VIDEO_VP9, "vp9", 1080)))
        val hdr = video(MimeTypes.VIDEO_AV1, "av01.0.09M.10.0.110.09.16.09.0", 1080)
        assertEquals("HDR", emptyList<Int>(), inVp9(hdr, video(MimeTypes.VIDEO_VP9, "vp9", 1080)))
    }
}
