package io.github.youtopia.ui.video

import org.junit.Assert.assertEquals
import org.junit.Test

class SpokenPositionTest {
    private val spoken = SpokenPosition()

    @Test
    fun playingIsNotReadOutEachSecond() {
        assertEquals(60_000, spoken.at(60_000, isPlaying = true))
        assertEquals(setOf(60_000L, 90_000L), (61_000L..95_000L step 1_000).map { spoken.at(it, isPlaying = true) }.toSet())
    }

    @Test
    fun jumpsAndPausesAreToldAtOnce() {
        spoken.at(60_000, isPlaying = true)
        assertEquals(65_000, spoken.at(65_000, isPlaying = true))
        assertEquals(64_000, spoken.at(64_000, isPlaying = true))
        spoken.at(65_000, isPlaying = true)
        assertEquals(65_500, spoken.at(65_500, isPlaying = false))
    }
}
