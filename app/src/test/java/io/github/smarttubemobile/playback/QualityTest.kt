package io.github.smarttubemobile.playback

import org.junit.Assert.assertEquals
import org.junit.Test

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
}
