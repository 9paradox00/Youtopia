package io.github.youtopia.data

import android.app.Application
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ShortStreamsTest {
    private val asked = mutableListOf<String>()
    private var answer: suspend (String) -> FoundShort? = { FoundShort("T", "A", streams("quick")) }
    private var now = 0L
    private val shorts = ShortStreams(
        CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        ask = {
            asked += it
            answer(it)
        },
        usual = { streams("usual") },
        now = { now },
    )

    private fun streams(from: String) = VideoStreams(StreamSource.Hls(from), isLive = false, volume = 1f)

    private suspend fun way(id: String) = (shorts.streams(id).source as StreamSource.Hls).url

    @Test
    fun oneThatIsLookedUpAheadIsAskedForOnce() = runTest {
        shorts.lookUpAhead(listOf("a", "b"))
        assertEquals("quick", way("a"))
        shorts.lookUpAhead(listOf("a", "b"))
        assertEquals(listOf("a", "b"), asked)
        now = 6 * 60 * 60 * 1000L
        way("a")
        assertEquals("it's no good for long", listOf("a", "b", "a"), asked)
    }

    @Test
    fun severalAreAskedForAtATime() = runTest {
        val wait = CompletableDeferred<Unit>()
        answer = { wait.await().let { FoundShort("T", null, streams("quick")) } }
        shorts.lookUpAhead(listOf("a", "b", "c"))
        assertEquals(listOf("a", "b", "c"), asked)
        val first = async { way("a") }
        wait.complete(Unit)
        assertEquals("quick", first.await())
        assertEquals(3, asked.size)
    }

    @Test
    fun coreIsForWhatTheQuickWayDoesntGive() = runTest {
        answer = { null }
        assertEquals("usual", way("a"))
        answer = { error("YouTube has changed something") }
        assertEquals("usual", way("b"))
    }

    @Test
    fun withoutTheNetworkTheCoreIsntAskedInVain() {
        answer = { throw IOException() }
        val e = assertThrows(AppException::class.java) { runTest { way("a") } }
        assertEquals(AppError.Network, e.error)
        answer = { FoundShort("T", null, streams("quick")) }
        runTest { assertEquals("quick", way("a")) }
    }

    @Test
    fun refusedIsAskedForAnewAndThenLeftToTheCore() = runTest {
        way("a")
        assertTrue(shorts.refuse("a"))
        assertEquals("quick", way("a"))
        assertEquals(2, asked.size)
        assertTrue(shorts.refuse("a"))
        assertEquals("usual", way("a"))
        assertFalse(shorts.refuse("a"))
        assertEquals("quick", way("b"))
    }

    private fun player(url: String = "https://r1.googlevideo.com/videoplayback?itag=248", status: String = "OK", isLive: Boolean = false, sound: String = "") = JSONObject(
        """
        {"playabilityStatus": {"status": "$status"}, "videoDetails": {"videoId": "a", "title": "Title", "author": "Channel", "lengthSeconds": "10", "isLive": $isLive},
        "playerConfig": {"audioConfig": {$sound}},
        "streamingData": {"adaptiveFormats": [
        {"itag": 248, "url": "$url", "mimeType": "video/webm; codecs=\"vp9\"", "bitrate": 1000, "width": 1080, "height": 1920, "fps": 30, "qualityLabel": "1080p",
         "initRange": {"start": "0", "end": "219"}, "indexRange": {"start": "220", "end": "300"}, "contentLength": "1000", "approxDurationMs": "10000"},
        {"itag": 251, "url": "https://r1.googlevideo.com/videoplayback?itag=251", "mimeType": "audio/webm; codecs=\"opus\"", "bitrate": 1000, "audioSampleRate": "48000",
         "audioChannels": 2, "initRange": {"start": "0", "end": "219"}, "indexRange": {"start": "220", "end": "300"}, "contentLength": "1000", "approxDurationMs": "10000"}
        ]}}
        """.trimIndent(),
    )

    @Test
    fun manifestIsMadeOfWhatYouTubeTells() {
        GlobalPreferences.instance(RuntimeEnvironment.getApplication())
        val found = ShortStreams.read(player(sound = "\"trackAbsoluteLoudnessLkfs\": -8, \"loudnessTargetLkfs\": -14"))!!
        assertEquals("Title", found.title)
        assertEquals("Channel", found.author)
        val xml = (found.streams.source as StreamSource.DashManifest).xml.decodeToString()
        assertTrue(xml, "itag=248" in xml && "itag=251" in xml)
        // 6 dB louder than it should be.
        assertEquals(0.5f, found.streams.volume, 0.01f)
    }

    @Test
    fun whatNeedsTheCoreIsLeftToIt() {
        assertNull(ShortStreams.read(player(url = "https://r1.googlevideo.com/videoplayback?itag=248&n=abc")))
        assertNull(ShortStreams.read(player(status = "LOGIN_REQUIRED")))
        assertNull(ShortStreams.read(player(isLive = true)))
        assertNull(ShortStreams.read(JSONObject()))
    }
}
