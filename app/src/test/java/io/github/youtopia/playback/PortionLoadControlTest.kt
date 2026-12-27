package io.github.youtopia.playback

import android.app.Application
import androidx.media3.common.C
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.media3.test.utils.FakeTimeline
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PortionLoadControlTest {
    private val control = PortionLoadControl().apply { onPrepared(PlayerId.UNSET) }

    private val timeline = FakeTimeline()

    private fun goesOnWith(bufferedS: Int, speed: Float = 1f, atS: Int = 0, isStuck: Boolean = false) = control.shouldContinueLoading(
        LoadControl.Parameters(
            PlayerId.UNSET, timeline, MediaPeriodId(timeline.getUidOfPeriod(0)), atS * C.MICROS_PER_SECOND, bufferedS * C.MICROS_PER_SECOND, speed, true, isStuck, C.TIME_UNSET, C.TIME_UNSET,
        ),
    )

    @Test
    fun shortIsLoadedByPortions() {
        control.onOpened(isShort = true)
        assertEquals(listOf(true, true, false, false, true, true), listOf(0, 20, 26, 14, 11, 20).map { goesOnWith(it) })
    }

    @Test
    fun otherVideosAreLoadedByBiggerOnes() {
        watch()
        assertEquals(listOf(true, true, true, false, false, true, true), listOf(0, 20, 65, 70, 31, 29, 60).map { goesOnWith(it) })
    }

    @Test
    fun fastVideoIsLoadedSooner() {
        watch()
        assertEquals(listOf(true, false, false, true), listOf(50, 71, 61, 59).map { goesOnWith(it, speed = 2f) })
    }

    @Test
    fun onlyLittleIsLoadedOfWhatHasJustBeenOpened() {
        control.onOpened(isShort = false)
        assertEquals(listOf(true, true, false, false, true), listOf(0, 19, 21, 13, 11).map { goesOnWith(it) })
        // Leaps don't count as watching.
        listOf(100, 200, 300).forEach { goesOnWith(21, atS = it) }
        assertEquals(false, goesOnWith(21, atS = 301))
        watch(from = 301)
        assertEquals(true, goesOnWith(21, atS = 316))
        control.onOpened(isShort = false)
        assertEquals("it begins anew with the next one", false, goesOnWith(21))
    }

    @Test
    fun moreIsLoadedOnceThereWasNotEnough() {
        control.onOpened(isShort = false)
        assertEquals(false, goesOnWith(21))
        goesOnWith(0, isStuck = true)
        assertEquals(true, goesOnWith(21))
    }

    private fun watch(from: Int = 0) = (from..from + 15).forEach { goesOnWith(21, atS = it) }
}
