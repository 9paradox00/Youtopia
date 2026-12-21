package io.github.smarttubemobile.ui.common

import android.content.Context
import android.view.ViewConfiguration
import android.widget.OverScroller
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.animation.splineBasedDecay
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class DeviceFlingTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val density get() = Density(context.resources.displayMetrics.density)

    @Test
    fun usualDevicesKeepTheDefaultGlide() = onScreens {
        assertEquals(it, 1f, frictionOfDevice(density) { v -> deviceDistance(context, v) }, 0f)
    }

    @Test
    fun glidesAsFarAsTheDevice() = onScreens {
        for (factor in listOf(0.5f, 0.7f, 0.9f, 1.2f, 2f)) {
            val distance = { velocity: Int ->
                val scroller = OverScroller(context).apply { setFriction(ViewConfiguration.getScrollFriction() * factor) }
                deviceDistance(context, velocity, scroller)
            }
            val friction = frictionOfDevice(density, distance)
            assertEquals("$it, friction x$factor", factor, friction, factor * 0.02f)

            val glide = splineBasedDecay<Float>(Density(density.density * friction))
            for (swipe in listOf(1500, 5000)) {
                val velocity = (swipe * density.density).toInt()
                val expected = distance(velocity)
                val actual = glide.calculateTargetValue(0f, velocity.toFloat())
                assert(abs(actual - expected) < expected * 0.03f) { "$it, x$factor, $swipe dp/s: $actual, not $expected" }
            }
        }
    }

    @Test
    fun senselessDistancesAreIgnored() {
        assertEquals(1f, frictionOfDevice(density) { 0 }, 0f)
        assertEquals(1f, frictionOfDevice(density) { -it }, 0f)
        assertEquals(1f, frictionOfDevice(density) { Int.MAX_VALUE }, 0f)
    }

    private fun onScreens(check: (String) -> Unit) {
        for (screen in listOf("w320dp-h569dp-mdpi", "w411dp-h891dp-xxhdpi", "w852dp-h883dp-420dpi", "w1280dp-h800dp-xhdpi")) {
            RuntimeEnvironment.setQualifiers(screen)
            check(screen)
        }
    }
}
