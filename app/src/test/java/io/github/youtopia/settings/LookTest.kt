package io.github.youtopia.settings

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LookTest {
    private val context = RuntimeEnvironment.getApplication()

    @Test
    @Config(qualifiers = "notnight")
    fun `dark even on a light phone`() = assertEquals(false, Look(context).isLight.value)

    @Test
    fun `the light one is kept`() {
        val look = Look(context)
        look.setLight(true)
        assertEquals(true, look.isLight.value)
        assertEquals(true, Look(context).isLight.value)
        look.setLight(false)
        assertEquals(false, Look(context).isLight.value)
    }
}
