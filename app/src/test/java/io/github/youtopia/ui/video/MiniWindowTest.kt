package io.github.youtopia.ui.video

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Velocity
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MiniWindowTest {
    private val screen = Size(1000f, 2000f)
    private val free = Rect(20f, 100f, 980f, 1800f)
    private var closed = 0

    private fun test(block: TestScope.(MiniWindow) -> Unit) = runTest {
        val clock = object : MonotonicFrameClock {
            override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
                delay(16.milliseconds)
                return onFrame(testScheduler.currentTime * 1_000_000)
            }
        }
        val window = MiniWindow(CoroutineScope(coroutineContext + clock))
        window.fit(screen, free, lowestNow = free.bottom, smallWidth = 480f, largeWidth = 960f, edge = 40f)
        block(window)
    }

    private fun TestScope.drag(window: MiniWindow, by: Offset, speed: Velocity = Velocity.Zero) {
        window.move(by, 1f)
        window.settle(speed) { closed++ }
        advanceUntilIdle()
    }

    @Test
    fun beginsInTheCorner() = test { assertEquals(Rect(500f, 1530f, 980f, 1800f), it.rect) }

    @Test
    fun staysWhereItWasLetGo() = test { window ->
        drag(window, Offset(-250f, -700f), Velocity(100f, -100f))
        assertEquals(Rect(250f, 830f, 730f, 1100f), window.rect)
        assertFalse(window.isMoving)
    }

    @Test
    fun comesBackToTheFreeRoom() = test { window ->
        drag(window, Offset(-600f, -1500f))
        assertEquals(free.topLeft, window.rect.topLeft)
        assertFalse(window.isHidden)
    }

    @Test
    fun goesOnWhenThrown() = test { window ->
        drag(window, Offset(-100f, -300f), Velocity(0f, -2000f))
        assertEquals(Offset(400f, 830f), window.rect.topLeft)
    }

    @Test
    fun hidesBehindASideAtTheSameHeight() = test { window ->
        drag(window, Offset(300f, -700f))
        assertTrue(window.isHiddenAtRight)
        assertEquals(Offset(960f, 830f), window.rect.topLeft)
        window.show()
        advanceUntilIdle()
        assertEquals(Offset(500f, 830f), window.rect.topLeft)
    }

    @Test
    fun givesWayToTheKeyboardAndComesBack() = test { window ->
        drag(window, Offset(0f, -500f))
        window.fit(screen, free, lowestNow = 1000f, smallWidth = 480f, largeWidth = 960f, edge = 40f)
        assertEquals(1000f, window.rect.bottom, 0.01f)
        window.fit(screen, free, lowestNow = 1500f, smallWidth = 480f, largeWidth = 960f, edge = 40f)
        assertEquals(1300f, window.rect.bottom, 0.01f)
    }

    @Test
    fun aLargeOneMovesUpAndDownAndKeepsItsSide() = test { window ->
        window.toggleSize()
        advanceUntilIdle()
        drag(window, Offset(-10f, -400f))
        assertEquals(20f, window.rect.left, 0.01f)
        window.toggleSize()
        advanceUntilIdle()
        assertEquals(980f, window.rect.right, 0.01f)
    }

    @Test
    fun closesWhenThrownDown() = test { window ->
        drag(window, Offset(0f, 100f), Velocity(0f, 3000f))
        assertEquals(1, closed)
    }
}
