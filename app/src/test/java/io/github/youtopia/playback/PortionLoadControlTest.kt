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

    private fun goesOnWith(bufferedS: Int, speed: Float = 1f) = control.shouldContinueLoading(
        LoadControl.Parameters(
            PlayerId.UNSET, timeline, MediaPeriodId(timeline.getUidOfPeriod(0)), 0, bufferedS * C.MICROS_PER_SECOND, speed, true, false, C.TIME_UNSET, C.TIME_UNSET,
        ),
    )

    @Test
    fun shortIsLoadedByPortions() {
        control.isForShort = true
        assertEquals(listOf(true, true, false, false, true, true), listOf(0, 20, 26, 14, 11, 20).map { goesOnWith(it) })
    }

    @Test
    fun otherVideosAreLoadedByBiggerOnes() =
        assertEquals(listOf(true, true, true, false, false, true, true), listOf(0, 20, 65, 70, 31, 29, 60).map { goesOnWith(it) })

    @Test
    fun fastVideoIsLoadedSooner() = assertEquals(listOf(true, false, false, true), listOf(50, 71, 61, 59).map { goesOnWith(it, speed = 2f) })

    @Test
    fun onTheWayBackOnlyTheNextFramesAreLoaded() {
        control.isRewinding = true
        assertEquals(listOf(true, false, false), listOf(0, 1, 20).map { goesOnWith(it) })
        control.isRewinding = false
        assertEquals(true, goesOnWith(20))
    }
}
