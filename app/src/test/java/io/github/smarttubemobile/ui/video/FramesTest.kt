package io.github.smarttubemobile.ui.video

import io.github.smarttubemobile.data.Storyboard
import org.junit.Assert.assertEquals
import org.junit.Test

class FramesTest {
    private val storyboard = Storyboard(5_000, columns = 5, rows = 5, frameWidth = 160, frameHeight = 90) { "sheet $it" }

    @Test
    fun findsTheFrame() {
        val frames = Frames(storyboard, durationMs = 60_000)
        assertEquals(0, frames.frameAt(-10_000))
        assertEquals(0, frames.frameAt(4_999))
        assertEquals(1, frames.frameAt(5_000))
        assertEquals("the end belongs to the last one", 11, frames.frameAt(60_000))
        assertEquals(12, Frames(storyboard, durationMs = 61_000).frameAt(99_000))
    }
}
