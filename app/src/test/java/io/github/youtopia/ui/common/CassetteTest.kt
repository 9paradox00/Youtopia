package io.github.youtopia.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CassetteTest {
    @Test
    fun tapeRunsFromLeftToRight() {
        assertEquals(1f, leftTape(0f), 0.001f)
        assertTrue(leftTape(0.5f) < leftTape(0.2f))
        assertTrue(rightTape(0.5f) > rightTape(0.2f))
        assertEquals("it's all there", 1f, rightTape(0.85f), 0.001f)
        assertEquals(1f, facing(0.8f), 0f)
    }

    @Test
    fun nothingJumpsWhenItIsTurnedOver() {
        val before = 0.9199f
        val after = 0.9201f
        assertEquals("it can't be seen from the side", 0f, facing(before), 0.01f)
        assertEquals(0f, facing(after), 0.01f)
        assertEquals("the full reel is on the other side", rightTape(before), leftTape(after), 0.001f)
        assertEquals(leftTape(before), rightTape(after), 0.001f)
        assertEquals(leftTape(0f), leftTape(1f), 0f)
        assertEquals(facing(0f), facing(1f), 0.001f)
    }
}
