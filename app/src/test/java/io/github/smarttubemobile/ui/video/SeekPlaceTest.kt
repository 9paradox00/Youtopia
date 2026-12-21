package io.github.smarttubemobile.ui.video

import io.github.smarttubemobile.data.Chapter
import io.github.smarttubemobile.ui.touch.Touch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SeekPlaceTest {
    private val chapters = listOf(Chapter("a", 0), Chapter("b", 10_000), Chapter("c", 60_000))

    private fun place(ms: Long, frameMs: Long? = null) = seekPlace(ms, chapters, durationMs = 100_000, frameMs)

    @Test
    fun chaptersAndEndsAreFelt() {
        assertNull(place(9_000).touchAfter(place(5_000)))
        assertEquals(Touch.Choice, place(10_000).touchAfter(place(9_999)))
        assertEquals(Touch.Choice, place(9_999).touchAfter(place(10_000)))
        assertEquals(Touch.Choice, place(100_000).touchAfter(place(99_000)))
        assertEquals(Touch.Choice, place(0).touchAfter(place(1_000)))
        assertNull(place(1_000).touchAfter(place(0)))
    }

    @Test
    fun framesAreFeltOnlyInTheRow() {
        assertEquals(Touch.Threshold, place(20_000, 5_000).touchAfter(place(20_000)))
        assertEquals(Touch.Notch, place(25_000, 5_000).touchAfter(place(24_000, 5_000)))
        assertNull(place(24_000, 5_000).touchAfter(place(20_000, 5_000)))
        // A chapter is more than a frame.
        assertEquals(Touch.Choice, place(60_000, 5_000).touchAfter(place(59_000, 5_000)))
    }

    @Test
    fun videoOfUnknownLengthHasNoEnd() {
        assertNull(seekPlace(0, emptyList(), durationMs = 0, frameMs = null).touchAfter(seekPlace(5, emptyList(), 0, null)))
    }
}
