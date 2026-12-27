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
class QuickStreamsTest {
    private val asked = mutableListOf<String>()
    private var answer: suspend (String) -> QuickVideo? = { QuickVideo("T", "A", streams("quick")) }
    private var now = 0L
    private val connected = mutableListOf<String>()
    private val shorts = QuickStreams(
        CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        ask = { id, isWhole, onAddress ->
            onAddress("https://$id")
            asked += if (isWhole) "$id whole" else id
            answer(id)
        },
        usual = { streams("usual") },
        now = { now },
        connect = { connected += it },
    )

    private fun streams(from: String) = VideoStreams(StreamSource.Hls(from), isLive = false, volume = 1f)

    private fun short(id: String) = Video(id, id, isShorts = true)

    private suspend fun way(id: String) = (shorts.streams(short(id)).source as StreamSource.Hls).url

    @Test
    fun oneThatIsLookedUpAheadIsAskedForOnce() = runTest {
        shorts.lookUpAhead(listOf(short("a"), short("b")))
        assertEquals("quick", way("a"))
        shorts.lookUpAhead(listOf(short("a"), short("b")))
        assertEquals(listOf("a", "b"), asked)
        now = 6 * 60 * 60 * 1000L
        way("a")
        assertEquals("it's no good for long", listOf("a", "b", "a"), asked)
    }

    @Test
    fun onlyTheOpenedOneIsConnectedToAndOnce() = runTest {
        shorts.lookUpAhead(listOf(short("a"), short("b")))
        assertEquals(emptyList<String>(), connected)
        shorts.getReadyToOpen(short("a"))
        way("a")
        assertEquals(listOf("https://a"), connected)
        assertEquals("it has been looked up already", listOf("a", "b"), asked)
        shorts.getReadyToOpen(Video("live", "L", isLive = true))
        assertEquals(listOf("a", "b"), asked)
    }

    @Test
    fun onlySoManyOfTheVisibleAreAskedForInAnHour() = runTest {
        val videos = List(200) { Video("v$it", "V") }
        shorts.lookUpVisible(listOf(Video("live", "L", isLive = true)))
        videos.chunked(5).forEach(shorts::lookUpVisible)
        assertEquals(150, asked.size)
        assertEquals("one that's opened isn't in question", "quick", way("a"))
        now = 60 * 60 * 1000L
        shorts.lookUpVisible(listOf(Video("b", "B")))
        assertEquals("b whole", asked.last())
    }

    @Test
    fun anotherNetworkNeedsItsOwn() = runTest {
        shorts.lookUpAhead(listOf(short("a")))
        shorts.forget()
        assertEquals("quick", way("a"))
        assertEquals(listOf("a", "a"), asked)
    }

    @Test
    fun severalAreAskedForAtATime() = runTest {
        val wait = CompletableDeferred<Unit>()
        answer = { wait.await().let { QuickVideo("T", null, streams("quick")) } }
        shorts.lookUpAhead(listOf(short("a"), short("b"), short("c")))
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
        answer = { QuickVideo("T", null, streams("quick")) }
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
        val found = QuickStreams.read(player(sound = "\"trackAbsoluteLoudnessLkfs\": -8, \"loudnessTargetLkfs\": -14"), isWhole = false)!!
        assertEquals("Title", found.title)
        assertEquals("Channel", found.author)
        val xml = (found.streams.source as StreamSource.DashManifest).xml.decodeToString()
        assertTrue(xml, "itag=248" in xml && "itag=251" in xml)
        // 6 dB louder than it should be.
        assertEquals(0.5f, found.streams.volume, 0.01f)
    }

    @Test
    fun subtitlesAndFramesComeWithTheWhole() {
        GlobalPreferences.instance(RuntimeEnvironment.getApplication())
        val player = player()
            .put("captions", JSONObject("""{"playerCaptionsTracklistRenderer": {"captionTracks": [
                {"baseUrl": "https://www.youtube.com/api/timedtext?v=a&lang=en", "languageCode": "en", "name": {"simpleText": "English"}, "isTranslatable": true},
                {"baseUrl": "https://www.youtube.com/api/timedtext?v=a&kind=asr&lang=en", "languageCode": "en", "kind": "asr", "name": {"simpleText": "English"}, "isTranslatable": true}],
                "translationLanguages": [{"languageCode": "en", "languageName": {"simpleText": "English"}}, {"languageCode": "ru", "languageName": {"simpleText": "Russian"}}]}}"""))
            .put("storyboards", JSONObject("""{"playerStoryboardSpecRenderer": {"spec": "https://i.ytimg.com/sb/a/storyboard3_L§L/§N.jpg?sqp=x|48#27#100#10#10#0#default#rs§1|160#90#60#5#5#2000#M§M#rs§2"}}""".replace('§', '$')))
        val whole = QuickStreams.read(player, isWhole = true)!!
        val subtitles = (whole.streams.source as StreamSource.DashManifest).subtitles
        assertEquals(
            listOf("en" to Subtitles.Kind.Author, "en" to Subtitles.Kind.Automatic, "ru" to Subtitles.Kind.Translated),
            subtitles.map { it.subtitles.language to it.subtitles.kind },
        )
        assertEquals(160, whole.storyboard?.frameWidth)
        val short = QuickStreams.read(player, isWhole = false)!!
        assertTrue((short.streams.source as StreamSource.DashManifest).subtitles.isEmpty())
        assertNull(short.storyboard)
    }

    @Test
    fun whatNeedsTheCoreIsLeftToIt() {
        assertNull(QuickStreams.read(player(url = "https://r1.googlevideo.com/videoplayback?itag=248&n=abc"), isWhole = false))
        assertNull(QuickStreams.read(player(status = "LOGIN_REQUIRED"), isWhole = false))
        assertNull(QuickStreams.read(player(isLive = true), isWhole = false))
        assertNull(QuickStreams.read(JSONObject(), isWhole = false))
    }

    @Test
    fun ordinaryOneIsAskedForAsAWhole() = runTest {
        val board = Storyboard(1_000, 5, 5, 160, 90) { "" }
        answer = { QuickVideo("T", null, streams("quick"), board) }
        way("a")
        assertNull("a Short has none", shorts.storyboard("a"))
        shorts.streams(Video("a", "A"))
        assertEquals("what's known of the Short isn't enough", listOf("a", "a whole"), asked)
        assertEquals(board, shorts.storyboard("a"))
        way("a")
        assertEquals("but not the other way round", 2, asked.size)
    }

    @Test
    fun whatIsOnNowIsLeftToTheCore() = runTest {
        val stream = Video("a", "A", isLive = true)
        shorts.lookUpAhead(listOf(stream))
        assertEquals("usual", (shorts.streams(stream).source as StreamSource.Hls).url)
        assertEquals(emptyList<String>(), asked)
        assertFalse("it isn't the quick way that has let it down", shorts.refuse("a"))
        assertNull(shorts.storyboard("a"))
    }
}
