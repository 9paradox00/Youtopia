package io.github.youtopia.ui.glass

import android.app.ActivityManager
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class GlassSettingsTest {
    @get:Rule
    val rule = createComposeRule()

    private fun isPlain(isLowRam: Boolean, reduceTransparency: Boolean = false): Boolean {
        shadowOf(RuntimeEnvironment.getApplication().getSystemService(ActivityManager::class.java)).setIsLowRamDevice(isLowRam)
        var isPlain = false
        rule.setContent { GlassSettings(reduceTransparency) { isPlain = LocalPlainPanels.current } }
        rule.waitForIdle()
        return isPlain
    }

    @Test
    fun `glass on usual devices`() = assertEquals(false, isPlain(isLowRam = false))

    @Test
    fun `plain panels on the weakest ones`() = assertEquals(true, isPlain(isLowRam = true))

    @Test
    fun `plain panels when asked for`() = assertEquals(true, isPlain(isLowRam = false, reduceTransparency = true))
}
