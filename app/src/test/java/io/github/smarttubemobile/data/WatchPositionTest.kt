package io.github.smarttubemobile.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WatchPositionTest {
    private fun at(minutes: Double, of: Int = 20, known: Int = 0) =
        WatchPosition((minutes * 60_000).toLong(), of * 60_000L, known * 60_000L)

    @Test
    fun startsAnewWhenHardlyBegunOrWatched() {
        assertEquals(300_000L, at(5.0).resumeMs)
        assertNull(at(0.1).resumeMs)
        assertNull(at(19.5).resumeMs)
        assertNull(at(20.0).resumeMs)
        // A song.
        assertNull(at(2.0, of = 4).resumeMs)
    }

    @Test
    fun shareIsFullForWatched() {
        assertEquals(0.25f, at(5.0).share)
        assertEquals(1f, at(19.5).share)
        assertEquals(0f, WatchPosition(5, 0, 0).share)
    }

    @Test
    fun laterOneIsTaken() {
        assertNull(laterPosition(null, null))
        assertEquals(at(5.0), laterPosition(at(5.0), null))
        assertEquals(at(5.0), laterPosition(null, at(5.0)))
        // Went on with it on the TV.
        assertEquals(at(12.0, known = 60), laterPosition(at(5.0), at(12.0, known = 60)))
        // Went on with it here since the feed was loaded.
        assertEquals(at(12.0, known = 60), laterPosition(at(12.0, known = 60), at(5.0)))
        // YouTube hasn't caught up yet.
        assertEquals(at(12.0), laterPosition(at(12.0), at(5.0, known = 1)))
        // The same place, only rounded.
        assertEquals(at(12.3), laterPosition(at(12.3), at(12.0, known = 60)))
    }
}
