package io.github.smarttubemobile.ui.video

import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenCornersTest {
    /** How much is left between the circle and the curve of the screen. */
    private fun room(screenRadius: Float, radius: Float, gap: Float): Float {
        val center = cornerInset(screenRadius, radius, gap) + gap + radius
        return screenRadius - hypot(screenRadius - center, screenRadius - center) - radius
    }

    @Test
    fun buttonKeepsItsGapToAnyCurve() {
        for (screenRadius in listOf(80f, 154f, 164f, 300f)) {
            val room = room(screenRadius, radius = 54f, gap = 20f)
            assertTrue("$room at $screenRadius", room in 19.9f..22f)
        }
    }

    @Test
    fun squareAndSlightlyRoundScreensChangeNothing() {
        assertEquals(0, cornerInset(0f, 54f, 20f))
        assertEquals(0, cornerInset(74f, 54f, 20f))
    }
}
