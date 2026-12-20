package io.github.smarttubemobile.player

import io.github.smarttubemobile.data.SkipCategory
import io.github.smarttubemobile.data.SkipSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SponsorSkipperTest {
    private val first = SkipSegment(0, 5_000, SkipCategory.Intro)
    private val second = SkipSegment(60_000, 90_000, SkipCategory.Sponsor)
    private val skipper = SponsorSkipper(listOf(first, second))

    @Test
    fun skipsAtTheBeginningOnce() {
        assertEquals(first, skipper.segmentToSkip(0, 1f))
        assertNull(skipper.segmentToSkip(59_999, 1f))
        assertEquals(second, skipper.segmentToSkip(60_200, 1f))
        assertNull("seeked back to see it", skipper.segmentToSkip(60_000, 1f))
    }

    @Test
    fun doesNotSkipFromTheMiddle() {
        assertNull(skipper.segmentToSkip(70_000, 1f))
    }

    @Test
    fun highSpeedDoesNotJumpOverTheBeginning() {
        assertEquals(second, skipper.segmentToSkip(63_000, 3f))
    }
}
