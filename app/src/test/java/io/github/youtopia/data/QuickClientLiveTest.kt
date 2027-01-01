package io.github.youtopia.data

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import java.net.HttpURLConnection
import java.net.URL
import kotlin.time.measureTimedValue
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class QuickClientLiveTest {
    private var playable = emptySet<String>()
    private val quick by lazy {
        QuickClient(RuntimeEnvironment.getApplication().getSharedPreferences("shorts", Context.MODE_PRIVATE)) { it in playable }
    }

    @Before
    fun setUp() {
        assumeLiveTests()
        GlobalPreferences.instance(RuntimeEnvironment.getApplication())
    }

    @Test
    fun shortsOfAPageArePlayable() = runBlocking {
        val (page, pageTime) = measureTimedValue { quick.page(null) }
        println("Page of ${page.entries.size} in $pageTime")
        assertTrue(page.entries.size > 3)
        val (found, time) = measureTimedValue { page.entries.map { async { measureTimedValue { quick.find(it.id, isWhole = false) {} } } }.awaitAll() }
        println("Found in $time: ${found.map { it.duration.inWholeMilliseconds }}")
        val shorts = found.mapNotNull { it.value }
        assertTrue(shorts.size > found.size / 2)
        shorts.forEach { println("${it.title} | ${it.author} | ${it.streams.volume}") }
        val url = DashManifestParser().parse(Uri.EMPTY, (shorts.first().streams.source as StreamSource.DashManifest).xml.inputStream())
            .getPeriod(0).adaptationSets.first().representations.first().baseUrls.first().url
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.setRequestProperty("Range", "bytes=0-1000")
        assertEquals(206, connection.responseCode)
        assertTrue(quick.page(page.next).entries.isNotEmpty())
    }

    @Test
    fun whatHasSurroundSoundIsLeftToTheCore() = runBlocking {
        suspend fun isFound(id: String, isWhole: Boolean = true): Boolean {
            val (found, time) = measureTimedValue { quick.find(id, isWhole) {} }
            println("$id for $playable: ${found?.title} in $time")
            return found != null
        }
        // Big Buck Bunny has it in all types, the other only in Dolby's.
        assertTrue("it can't be played", isFound(BUNNY))
        playable = setOf(MimeTypes.AUDIO_AAC)
        assertFalse(isFound(BUNNY))
        assertTrue("not in this type", isFound(DOLBY))
        assertTrue("it has none", isFound("dQw4w9WgXcQ"))
        playable = setOf(MimeTypes.AUDIO_E_AC3)
        assertFalse(isFound(DOLBY))
        assertTrue("not asked about", isFound(DOLBY, isWhole = false))
    }

    @Test
    fun categoriesAreTold() = runBlocking {
        val (found, time) = measureTimedValue { listOf("dQw4w9WgXcQ", BUNNY).map { async { quick.category(it) } }.awaitAll() }
        println("$found in $time")
        assertEquals(listOf("Music", "Film & Animation"), found)
    }

    private companion object {
        const val BUNNY = "aqz-KE-bpKQ"
        const val DOLBY = "nK2WNlhKRZk"
    }
}
