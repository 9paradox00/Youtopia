package io.github.youtopia.data

import android.app.Application
import com.liskovsoft.mediaserviceinterfaces.data.MediaFormat
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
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

    /** One of the core's, which are internal there. */
    private fun client(name: String): Any {
        GlobalPreferences.instance(RuntimeEnvironment.getApplication())
        return Class.forName("com.liskovsoft.youtubeapi.common.helpers.AppClient").enumConstants.first { "$it" == name }
    }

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
        assertEquals(6, core.switched)
    }

    private fun of(name: String): MediaItemFormatInfo =
        info("https://a.example/$name", "getClientInfo" to { client(name) }, "createMpdStream" to { name.byteInputStream() })

    private suspend fun FakeCore.found() = (streams.streams("id").source as StreamSource.DashManifest).xml.decodeToString()

    @Test
    fun streamsThatAreRefusedAreTheLastResort() = runTest {
        val clients = ArrayDeque(listOf("TV", "TV_SAMSUNG", "TV_DOWNGRADED").map(::of))
        val core = FakeCore { clients.removeFirst() }
        core.isRefused = { !it.endsWith("TV_DOWNGRADED") }
        assertEquals("TV_DOWNGRADED", core.found())
        assertEquals(2, core.switched)
        // There's no other: a minute is better than nothing. The same one isn't asked for ever.
        val alone = FakeCore { of("TV_SAMSUNG") }
        alone.isRefused = { true }
        assertEquals("TV_SAMSUNG", alone.found())
        assertEquals(1, alone.switched)
    }

    /** The core that would need a WebView. */
    private fun spare(info: () -> MediaItemFormatInfo = { error("asked") }) = FakeCore(info).apply { tv = { of("TV_DOWNGRADED") } }

    @Test
    fun theCoreIsNotAskedWhenThereIsNoNeedForAProof() = runTest {
        assertEquals("TV_DOWNGRADED", spare().found())
    }

    @Test
    fun theCoreIsAskedForWhatIsRefusedWithoutAProof() = runTest {
        val core = spare { of("TV_SAMSUNG") }
        core.isRefused = { it.endsWith("TV_DOWNGRADED") }
        assertEquals("TV_SAMSUNG", core.found())
    }

    @Test
    fun whatIsOnNowIsPlayedWithoutAProofToo() = runTest {
        val core = spare()
        core.tv = { info("https://a.example/v?live=1", "isLive" to { true }, "containsHlsUrl" to { false }) }
        core.headset = { info("https://a.example/v?live=1", "isLive" to { true }) }
        assertTrue(core.streams.streams("id").source is StreamSource.Hls)
    }

    @Test
    // Its wait for the core is a real one.
    fun theCoreTakesOverWhenNewStreamsAreRefusedToo() = runBlocking {
        val core = spare { of("TV_SAMSUNG") }
        core.found()
        core.streams.switchClient(renewOnly = true)
        assertEquals(1, core.forgotten)
        assertEquals("they may have grown old", "TV_DOWNGRADED", core.found())
        core.now += 10_000
        core.streams.switchClient(renewOnly = true)
        assertEquals("TV_SAMSUNG", core.found())
        // Now it's the core's clients that are switched.
        core.streams.switchClient(renewOnly = false)
        assertEquals(1, core.switched)
        core.now += 60 * 60_000
        assertEquals("TV_DOWNGRADED", core.found())
    }

    @Test
    fun streamsThatHaveGrownOldAreOnlyRenewed() = runTest {
        val core = spare()
        repeat(3) {
            assertEquals("TV_DOWNGRADED", core.found())
            core.streams.switchClient(renewOnly = true)
            core.now += 6 * 60 * 60_000
        }
    }

    @Test
    fun aRefusalIsNotWaitedForLong() = runTest {
        val gate = CountDownLatch(1)
        val core = FakeCore {
            gate.await()
            error("too late")
        }
        core.tv = { FakeCore.refusal("Private video") }
        val e = runCatching { core.streams.streams("id") }.exceptionOrNull() as AppException
        assertEquals(AppError.VideoUnavailable("Private video"), e.error)
        gate.countDown()
    }

    @Test
    fun refusalIsToldInYouTubesWords() {
        val core = FakeCore { FakeCore.refusal("Private video") }
        val e = assertThrows(AppException::class.java) { runTest { core.streams.streams("id") } }
        assertEquals(AppError.VideoUnavailable("Private video"), e.error)
        assertEquals(0, core.switched)
    }

    @Test
    // Its wait for the core is a real one.
    fun aRequestToSignInIsToldWhicheverWayComesFirst() = runBlocking {
        val core = spare { FakeCore.refusal("Sign in") }
        core.found()
        core.tv = { FakeCore.refusal("Sign in") }
        core.needsAccount = true
        suspend fun error() = (runCatching { core.streams.streams("id") }.exceptionOrNull() as AppException).error
        assertEquals(AppError.VideoUnavailable("Sign in", needsAccount = true), error())
        // From now on the core's own way comes first.
        repeat(2) { core.streams.switchClient(renewOnly = true) }
        assertEquals(AppError.VideoUnavailable("Sign in", needsAccount = true), error())
        core.needsAccount = false
        assertEquals(AppError.VideoUnavailable("Sign in"), error())
    }

    @Test
    fun streamThatIsOnCannotBeKept() {
        assertThrows(AppException::class.java) { runTest { source(info("https://a.example/v?live=1", "isLive" to { true }), toKeep = true) } }
    }
}
