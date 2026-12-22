package io.github.youtopia.data

import android.app.Application
import com.liskovsoft.mediaserviceinterfaces.data.MediaFormat
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class StreamRepositoryTest {
    private fun info(url: String, vararg more: Pair<String, () -> Any?>): MediaItemFormatInfo = stub(
        "containsMedia" to { true },
        "containsDashFormats" to { true },
        "createMpdStream" to { "<MPD/>".byteInputStream() },
        "getAdaptiveFormats" to { listOf(stub<MediaFormat>("getUrl" to { url })) },
        "containsHlsUrl" to { true },
        "getHlsManifestUrl" to { "https://a.example/hls" },
        *more,
    )

    private suspend fun source(info: MediaItemFormatInfo, toKeep: Boolean = false) = FakeCore { info }.streams.streams("id", toKeep).source

    @Test
    fun usualVideoIsPlayedFromItsSeparateStreams() = runTest {
        assertTrue(source(info("https://a.example/v?itag=137")) is StreamSource.DashManifest)
    }

    @Test
    fun streamThatIsOnOrHasJustEndedIsPlayedThroughHls() = runTest {
        assertTrue(source(info("https://a.example/v?itag=137&live=1", "isLive" to { true })) is StreamSource.Hls)
        // Not live any more, but still in segments.
        assertTrue(source(info("https://a.example/v?itag=137&source=yt_live_broadcast")) is StreamSource.Hls)
    }

    @Test
    fun otherClientsAreTriedForMoreThanASingleFile() = runTest {
        val core = FakeCore { FakeCore.file("https://a.example/v?itag=18") }
        assertTrue(core.streams.streams("id").source is StreamSource.Progressive)
        assertEquals(11, core.switched)
    }

    @Test
    fun refusalIsToldInYouTubesWords() {
        val core = FakeCore { FakeCore.refusal("Private video") }
        val e = assertThrows(AppException::class.java) { runTest { core.streams.streams("id") } }
        assertEquals(AppError.VideoUnavailable("Private video"), e.error)
        assertEquals(0, core.switched)
    }

    @Test
    fun streamThatIsOnCannotBeKept() {
        assertThrows(AppException::class.java) { runTest { source(info("https://a.example/v?live=1", "isLive" to { true }), toKeep = true) } }
    }
}
