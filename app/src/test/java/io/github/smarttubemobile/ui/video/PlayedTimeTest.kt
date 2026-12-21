package io.github.smarttubemobile.ui.video

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayedTimeTest {
    @Test
    fun whatIsLeftAddsUpWithWhatIsPlayed() {
        assertEquals("−19:00", formatTimeLeft(18 * 60_000 + 18_000, 37 * 60_000 + 18_000))
        // 0:01 played and 0:18 left of 0:19, though the milliseconds say 0:17.
        assertEquals("−0:18", formatTimeLeft(1_900, 19_060))
        assertEquals("−1:00:01", formatTimeLeft(0, 3_601_000))
    }

    @Test
    fun nothingIsLeftAtTheEnd() {
        assertEquals("−0:00", formatTimeLeft(19_060, 19_060))
        assertEquals("−0:00", formatTimeLeft(20_000, 19_060))
    }
}
