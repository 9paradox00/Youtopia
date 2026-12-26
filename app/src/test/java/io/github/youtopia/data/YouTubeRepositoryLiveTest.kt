package io.github.youtopia.data

import android.app.Application
import android.content.Context
import android.os.Looper
import com.liskovsoft.mediaserviceinterfaces.ContentService
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import com.liskovsoft.youtubeapi.service.data.YouTubeMediaGroup
import com.liskovsoft.youtubeapi.service.data.YouTubeMediaItem
import io.reactivex.Observable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.take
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
        YouTubeRepository(core.contentService, core.mediaItemService, core.commentsService, core.liveChatService)
    }

    private val quick by lazy { QuickClient(RuntimeEnvironment.getApplication().getSharedPreferences("shorts", Context.MODE_PRIVATE)) { false } }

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
    fun anythingCanBeSearchedFor() {
        for (query in listOf("big buck bunny \\", "AC\\DC", "it's a trap", "\"big buck bunny\"")) {
            assertTrue(query, await { repository.search(query).toList() }.flatten().any { it.videos.isNotEmpty() })
        }
    }

    @Test
    fun suggestionsAreGiven() {
        assertFalse(await { repository.suggestions("big bu") }.isEmpty())
    }

    @Test
    fun guestFeedsAreEmptyRatherThanFailing() {
        assertEquals(0, await { repository.home().toList() }.flatten().sumOf { it.videos.size })
        assertEquals(0, await { repository.subscriptions().toList() }.flatten().sumOf { it.videos.size })
        assertEquals(0, await { repository.subscribedChannels() }.size)
    }

    @Test
    fun guestHomeHasVideos() {
        fun home(vararg watched: String) = GuestHome({ watched.toList() }, repository::related, repository::popular)

        val popular = await { home().videos().toList() }.flatten()
        popular.flatMap { it.videos }.also { println(it.size) }.take(9).forEach(::println)
        assertTrue(popular.sumOf { it.videos.size } > 15)
        assertTrue(popular.flatMap { it.videos }.all { it.thumbnailUrl != null && it.title.isNotBlank() && !it.isLive })
        assertTrue(await { popular.first { it.next != null }.next!!() }!!.videos.isNotEmpty())

        val similar = await { home(BIG_BUCK_BUNNY, WITH_CHAPTERS).videos().toList() }.flatten().first()
        similar.videos.also { println(it.size) }.take(9).forEach(::println)
        assertTrue(similar.videos.size > 10)
        assertTrue(await { similar.next!!() }!!.videos.size > 10)
    }

    @Test
    fun shortsAreGivenToGuestsAsWell() {
        val first = await { repository.shorts(hasAccount = false, quick::page).toList() }.flatten().last()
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
    fun channelIsPutInOtherOrders() {
        val orders = await { repository.channelOrders(khan) }
        assertEquals(listOf("Latest", "Popular", "Oldest"), orders.map { it.title })
        val pages = orders.map { await { it.next!!() }!! }
        pages.forEach { println(it.videos.first()) }
        assertEquals(3, pages.map { it.videos.first().id }.distinct().size)
        assertTrue(pages.all { it.videos.size > 5 && it.videos.first().thumbnailUrl != null })
        assertTrue(await { pages[1].next!!() }!!.videos.isNotEmpty())
        assertEquals(emptyList<FeedGroup>(), await { repository.channelOrders(Channel("UCnosuchchannel0000000000", "None")) })
    }

    @Test
    fun channelIsSearched() {
        val found = await { repository.searchChannel(khan, "integral").toList() }.flatten().single()
        found.videos.take(3).forEach(::println)
        assertTrue(found.videos.size > 5 && found.videos.all { it.author == khan.name && khan.name in it.subtitle.orEmpty() })
        assertTrue(await { found.next!!() }!!.videos.isNotEmpty())
        assertTrue(await { repository.searchChannel(khan, "say \"hello\" \\ {").toList() }.flatten().sumOf { it.videos.size } > 0)
        assertEquals(0, await { repository.searchChannel(khan, "zzqqxxyy123").toList() }.flatten().sumOf { it.videos.size })
    }

    @Test
    fun liveStreamHasChat() {
        val lives = await { repository.search("lofi girl live").toList() }.flatten().flatMap { it.videos }.filter { it.isLive }
        val key = lives.take(4).firstNotNullOf { live -> await { repository.details(live.id) }.chatKey }
        val messages = await { repository.chat(key).take(10).toList() }
        messages.take(3).forEach(::println)
        assertTrue(messages.all { it.text.isNotBlank() && it.author != null && it.authorPhotoUrl != null })
        assertEquals(10, messages.distinctBy { it.id }.size)
        assertEquals(null, await { repository.details(BIG_BUCK_BUNNY) }.chatKey)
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
    fun subscribedChannelLeadsToItsVideosAndPage() {
        val core = YouTubeServiceManager.instance()
        fun item(id: String, name: String, isNew: Boolean = false) = object : YouTubeMediaItem() {
            override fun hasNewContent() = isNew
        }.also {
            it.channelId = id
            it.title = name
        }
        // There's no account here, the rest is asked of YouTube.
        val content = object : ContentService by core.contentService {
            override fun getSubscribedChannelsByLastViewedObserve(): Observable<MediaGroup> = Observable.just(
                YouTubeMediaGroup(MediaGroup.TYPE_CHANNEL_UPLOADS).also {
                    it.mediaItems = listOf(item("a", "A"), item("b", "B", isNew = true), item("a", "A"), item(KHAN_ACADEMY, "Khan Academy", isNew = true))
                },
            )
        }
        val repository = YouTubeRepository(content, core.mediaItemService, core.commentsService, core.liveChatService)
        val channels = await { repository.subscribedChannels() }
        assertEquals(listOf("B", "Khan Academy", "A"), channels.map { it.name })
        assertEquals(listOf(true, true, false), channels.map { it.hasNew })
        val videos = await { channels[1].videos() }!!
        videos.videos.take(3).forEach(::println)
        assertTrue(videos.videos.size > 5)
        assertTrue(await { videos.next!!() }!!.videos.isNotEmpty())
        val (channel, videoId) = await { repository.findChannel(channels[1], videos.videos) }!!
        println("$channel, $videoId")
        assertEquals(KHAN_ACADEMY, channel.id)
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

    private val khan = Channel(KHAN_ACADEMY, "Khan Academy")

    private companion object {
        const val KHAN_ACADEMY = "UC4a-Gbdw7vOaccHmFo40b9g"
        const val BIG_BUCK_BUNNY = "aqz-KE-bpKQ"
        /** "Multivariable calculus" by Khan Academy. */
        const val PLAYLIST = "PLSQl0a2vh4HC5feHa6Rc5c0wbRTx56nF7"
        /** Let's build GPT, by Andrej Karpathy. */
        const val WITH_CHAPTERS = "kCc8FmEb1nY"
    }
}
