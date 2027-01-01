package io.github.youtopia.ui.video

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlSizesTest {
    /** Of a 16:9 picture as wide as a phone: the app's dp are 0.8 of the system's. */
    private fun sizes(phoneWidth: Int) = ControlSizes((phoneWidth / 0.8f * 9 / 16).dp)

    @Test
    fun `a label only goes below the corners where it doesn't reach the button in the middle`() {
        val label = 36.dp
        assertTrue(sizes(320).roomBelowCorners < label)
        assertTrue(sizes(360).roomBelowCorners < label)
        assertTrue(sizes(411).roomBelowCorners >= label)
    }

    @Test
    fun `the buttons in the corners are from 48 to 52 dp`() {
        assertEquals(48.dp, sizes(320).corner)
        assertEquals(52.dp, ControlSizes(600.dp).corner)
    }
}
