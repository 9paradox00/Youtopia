package io.github.youtopia.ui.tv

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PadStepsTest {
    private val steps = PadSteps(step = 100f)

    @Test
    fun `a short swipe is one step, a long one several`() {
        assertNull(steps.move(Offset(49f, 0f)))
        assertFalse(steps.hasMoved)
        assertEquals(Way.Right, steps.move(Offset(1f, 0f)))
        assertTrue(steps.hasMoved)
        assertNull(steps.move(Offset(99f, 0f)))
        assertEquals(Way.Right, steps.move(Offset(1f, 0f)))
    }

    @Test
    fun `goes where the finger goes the most`() {
        assertEquals(Way.Up, steps.move(Offset(40f, -60f)))
        assertNull(steps.move(Offset(-90f, 80f)))
        assertEquals(Way.Left, steps.move(Offset(-20f, 0f)))
        assertEquals(Way.Down, steps.move(Offset(30f, 100f)))
    }

    @Test
    fun `knows the apps on the TV`() {
        assertEquals("SmartTube", appName("org.smarttube.stable"))
        assertEquals("Netflix", appName("com.netflix.ninja"))
        assertEquals("Megogo", appName("com.megogo.tv"))
        assertNull(appName("com.google.android.apps.tv.launcherx"))
    }
}
