package io.github.smarttubemobile.data

import android.app.Application
import android.os.Looper
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.toList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class YouTubeRepositoryLiveTest {
    private val repository by lazy {
        val core = YouTubeServiceManager.instance()
        YouTubeRepository(core.contentService, core.mediaItemService, core.commentsService)
    }

    @Before
    fun setUp() {
        assumeLiveTests()
        GlobalPreferences.instance(RuntimeEnvironment.getApplication())
    }

    @Test
    fun searchGoesOnToNextPage() {
        val first = await { repository.search("big buck bunny").toList() }.flatten().first { it.next != null }
        val second = await { first.next!!() }!!

        (first.videos.take(3) + second.videos.take(3)).forEach(::println)
        assertTrue(first.videos.isNotEmpty())
        assertTrue((second.videos - first.videos.toSet()).isNotEmpty())
    }

    @Test
    fun suggestionsAreGiven() {
        assertFalse(await { repository.suggestions("big bu") }.isEmpty())
    }

    @Test
    fun guestFeedsAreEmptyRatherThanFailing() {
        assertEquals(0, await { repository.home().toList() }.flatten().sumOf { it.videos.size })
        assertEquals(0, await { repository.subscriptions().toList() }.flatten().sumOf { it.videos.size })
    }

    @Test
    fun shortsAreGivenToGuestsAsWell() {
        val first = await { repository.shorts().toList() }.flatten().last()
        val second = await { first.next!!() }!!
        (first.videos.take(3) + second.videos.take(3)).forEach(::println)
        assertTrue(first.videos.size > 5)
        assertTrue((first.videos + second.videos).all { it.isShorts && it.thumbnailUrl != null && it.title.isNotBlank() })
        assertTrue((second.videos.map { it.id } - first.videos.map { it.id }.toSet()).isNotEmpty())
    }

    @Test
    fun detailsAndSegmentsAreGiven() {
        val details = await { repository.details(BIG_BUCK_BUNNY) }
        details.related.take(4).forEach(::println)
        assertTrue(details.description.orEmpty().isNotEmpty())
        assertTrue(details.related.size > 3)
        assertTrue(details.related.all { it.thumbnailUrl != null && it.id != BIG_BUCK_BUNNY })
        // Big Buck Bunny has its end credits marked.
        assertTrue(await { repository.skipSegments(BIG_BUCK_BUNNY) }.any { it.category == SkipCategory.Outro })
    }

    @Test
    fun chaptersAreGiven() {
        val chapters = await { repository.details(WITH_CHAPTERS) }.chapters
        chapters.take(3).forEach(::println)
        assertTrue(chapters.size > 2)
        assertEquals(chapters.sortedBy { it.startMs }, chapters)
    }

    @Test
    fun commentsAndRepliesAreGiven() {
        val first = await { repository.comments(repository.details(BIG_BUCK_BUNNY).commentsKey!!) }
        val second = await { repository.comments(first.nextKey!!) }
        val replies = await { repository.comments(first.comments.first { it.repliesKey != null }.repliesKey!!) }
        (first.comments.take(2) + replies.comments.take(2)).forEach(::println)
        assertTrue(first.comments.size > 5)
        assertTrue((second.comments.map { it.id } - first.comments.map { it.id }.toSet()).size > 5)
        assertTrue(replies.comments.isNotEmpty())
    }

    @Test
    fun channelIsGivenInSections() {
        val details = await { repository.details(BIG_BUCK_BUNNY) }
        println(details.channel)
        assertTrue(details.likes != null)
        val sections = await { repository.channel(details.channel!!.id).toList() }.flatten().filter { it.videos.isNotEmpty() }
        sections.forEach { println("${it.title}: ${it.videos.size}, ${it.videos.first()}") }
        assertTrue(sections.first().videos.size > 5)
        assertTrue(await { sections.first { it.next != null }.next!!() }!!.videos.isNotEmpty())
    }

    @Test
    fun playlistGoesOnToItsEnd() {
        val first = await { repository.playlist(Playlist(PLAYLIST, "")).toList() }.flatten().single()
        val second = await { first.next!!() }!!
        (first.videos.take(2) + second.videos.take(2)).forEach(::println)
        assertTrue(first.videos.size > 5)
        assertTrue((second.videos.map { it.id } - first.videos.map { it.id }.toSet()).size > 5)
        assertTrue(first.videos.all { it.thumbnailUrl != null && it.title.isNotBlank() })
    }

    @Test
    fun whatAddressesLeadToIsFound() {
        val video = await { repository.details(BIG_BUCK_BUNNY) }.video!!
        println(video)
        assertTrue(video.title.startsWith("Big Buck Bunny") && video.author != null && video.badge != null)
        for (name in listOf("@@khanacademy", "@khanacademy", KHAN_ACADEMY)) {
            val (channel, videoId) = await { repository.findChannel(name) }!!
            println("$name: $channel, $videoId")
            assertEquals(KHAN_ACADEMY, channel.id)
        }
        assertEquals(null, await { repository.findChannel("@@nosuchchannel98765x") })
        assertEquals("Multivariable calculus", await { repository.playlistTitle(PLAYLIST) })
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun <T> await(block: suspend () -> T): T {
        val result = CoroutineScope(Dispatchers.IO).async { block() }
        // The core delivers some results on the main thread, which is this one: keep it going.
        val deadline = System.currentTimeMillis() + 60_000
        while (!result.isCompleted && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(50)
        }
        assertTrue("No answer in a minute", result.isCompleted)
        return result.getCompleted()
    }

    private companion object {
        const val KHAN_ACADEMY = "UC4a-Gbdw7vOaccHmFo40b9g"
        const val BIG_BUCK_BUNNY = "aqz-KE-bpKQ"
        /** "Multivariable calculus" by Khan Academy. */
        const val PLAYLIST = "PLSQl0a2vh4HC5feHa6Rc5c0wbRTx56nF7"
        /** Let's build GPT, by Andrej Karpathy. */
        const val WITH_CHAPTERS = "kCc8FmEb1nY"
    }
}
