package io.github.youtopia.playback

import android.app.Application
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SpeedMeterTest {
    private var time = 0L
    private val measured = mutableListOf<Pair<Int, Long>>()
    private val meter = SpeedMeter(
        expected = { if (it == C.NETWORK_TYPE_WIFI) 7_000_000 else 1_000_000 },
        onMeasured = { type, speed -> measured += type to speed },
        now = { time },
    )
    private val source = ByteArrayDataSource(ByteArray(1))
    private val spec = DataSpec(Uri.EMPTY)

    private fun start(isNetwork: Boolean = true) = meter.onTransferStart(source, spec, isNetwork)
    private fun end(isNetwork: Boolean = true) = meter.onTransferEnd(source, spec, isNetwork)

    /** At so many Mbit/s for so long. */
    private fun load(megabits: Int, ms: Int, isNetwork: Boolean = true) = repeat(ms / 10) {
        time += 10
        meter.onBytesTransferred(source, spec, isNetwork, megabits * 1250)
    }

    @Test
    fun beginsWithWhatIsExpectedOfTheNetwork() {
        assertEquals(1_000_000, meter.bitrateEstimate)
        meter.setNetworkType(C.NETWORK_TYPE_WIFI)
        assertEquals(7_000_000, meter.bitrateEstimate)
        start()
        load(1, ms = 500)
        assertEquals("too early to tell", 7_000_000, meter.bitrateEstimate)
    }

    @Test
    fun countsOnlyWhileLoading() {
        start()
        load(5, ms = 2000)
        end()
        time += 60_000
        assertEquals(5_000_000, meter.bitrateEstimate)
        start()
        load(5, ms = 1000)
        assertEquals(5_000_000, meter.bitrateEstimate)
    }

    @Test
    fun learnsAtOnceOfASlowNetwork() {
        start()
        load(50, ms = 3000)
        load(1, ms = 1500)
        assertEquals("before the piece has come", 1_000_000.0, meter.bitrateEstimate.toDouble(), 400_000.0)
        time += 3000
        assertTrue("nothing comes at all", meter.bitrateEstimate < 100_000)
    }

    @Test
    fun learnsOfAFastNetworkByLittle() {
        start()
        load(1, ms = 20_000)
        load(50, ms = 1000)
        assertTrue(meter.bitrateEstimate > 10_000_000)
    }

    @Test
    fun forgetsOnAnotherNetworkButNotOnTheSame() {
        meter.setNetworkType(C.NETWORK_TYPE_WIFI)
        start()
        load(2, ms = 3000)
        end()
        assertEquals(listOf(C.NETWORK_TYPE_WIFI to 2_000_000L), measured)
        meter.setNetworkType(C.NETWORK_TYPE_OFFLINE)
        meter.setNetworkType(C.NETWORK_TYPE_WIFI)
        assertEquals(2_000_000, meter.bitrateEstimate)
        meter.setNetworkType(C.NETWORK_TYPE_4G)
        assertEquals(1_000_000, meter.bitrateEstimate)
    }

    @Test
    fun downloadedVideoTellsNothing() {
        start(isNetwork = false)
        load(100, ms = 5000, isNetwork = false)
        end(isNetwork = false)
        assertEquals(1_000_000, meter.bitrateEstimate)
    }

    @Test
    fun givesUpOnlyWhatWouldComeTooLate() {
        assertTrue(SpeedTrackSelection.isTooSlow(leftMs = 10_000, insteadMs = 2000, bufferedMs = 4000))
        assertFalse("in time", SpeedTrackSelection.isTooSlow(leftMs = 3000, insteadMs = 500, bufferedMs = 4000))
        assertEquals("the network has little to spare", 25_000, SpeedTrackSelection.keptMs(bitrate = 4_000_000, speed = 4_000_000))
        assertEquals(14_500, SpeedTrackSelection.keptMs(bitrate = 4_000_000, speed = 8_000_000))
        assertEquals(4_840, SpeedTrackSelection.keptMs(bitrate = 4_000_000, speed = 100_000_000))
        assertFalse("nearly here", SpeedTrackSelection.isTooSlow(leftMs = 3000, insteadMs = 2000, bufferedMs = 0))
    }
}
