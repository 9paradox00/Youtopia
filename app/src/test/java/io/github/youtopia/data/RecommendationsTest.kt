package io.github.youtopia.data

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RecommendationsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val accounts = MutableStateFlow<AccountState?>(accountsOf(1))
    private var opened = emptySet<String>()
    private var now = 1_000_000_000L
    private var channels = emptyList<String>()
    private var latest: suspend () -> List<Video> = { emptyList() }

    private inner class Rules(scope: CoroutineScope) {
        val blacklist = Blacklist(folder.root.resolve("blacklist.json"), accounts, scope) { _, _ -> }
        val watched = WatchedVideos(
            folder.root.resolve("watched.json"), accounts, scope, { null }, flowOf(true), { false }, { false }, { null },
        )
        val shown = ShownVideos(folder.root.resolve("shown.json"), accounts, scope, { opened }, { now })
        val subscribed = SubscribedVideos(folder.root.resolve("subscribed.json"), accounts, scope, { channels }, { latest() }, { opened }, { now })
        val all = Recommendations(blacklist, watched, shown, subscribed, scope)

        suspend fun show(vararg ids: String) {
            shown.onShown(ids.toList())
            repeat(100) { if (!shown.unopened().containsAll(ids.toSet() - opened)) kotlinx.coroutines.delay(20) }
        }
    }

    private fun group(vararg ids: String, next: (suspend () -> FeedGroup?)? = null) = FeedGroup(null, ids.map { Video(it, it, subtitle = "by $it • 5 views") }, next)
    private fun List<FeedGroup>.ids() = map { group -> group.videos.map { it.id } }

    @Test
    fun `those that have been in sight go after the others`() = testWithFiles { scope ->
        val rules = Rules(scope)
        rules.show("a", "c", "e")
        opened = setOf("e")
        val feed = rules.all.arranged(flowOf(listOf(group("a", "b")), listOf(group("c", "d", "e")))).toList()
        assertEquals(listOf(listOf(listOf("b")), listOf(listOf("d", "e")), listOf(listOf("a", "c"))), feed.map { it.ids() })
        now += 25 * 60 * 60_000L
        assertEquals(listOf(listOf(listOf("a", "b"))), rules.all.arranged(flowOf(listOf(group("a", "b")))).toList().map { it.ids() })
    }

    @Test
    fun `nothing unwanted comes, on the next pages either`() = testWithFiles { scope ->
        val rules = Rules(scope)
        rules.watched.onWatched(Video("whole", ""), 100, 100)
        rules.watched.onWatched(Video("whole2", ""), 100, 100)
        rules.blacklist.hide(Video("hidden", ""))
        rules.blacklist.hideChannelOf(Video("x", "", subtitle = "by b"))
        rules.all.unwanted.await { all -> listOf("whole", "whole2", "hidden").all { Video(it, "") in all } && Video("y", "", subtitle = "by b • 1 view") in all }
        rules.show("c")
        // A page with nothing left on it doesn't end the feed.
        val feed = rules.all.arranged(flowOf(listOf(group("a", "b", "whole", next = { group("whole2", next = { group("c", "hidden", "d") }) })))).toList()
        assertEquals(listOf(listOf("a")), feed.single().ids())
        assertEquals(listOf("d", "c"), feed.single().single().next?.invoke()?.videos?.map { it.id })
        assertEquals(true, feed.single().single().videos.single().isRecommended)
    }

    @Test
    fun `what's kept begins with what hasn't been in sight`() = testWithFiles { scope ->
        val rules = Rules(scope)
        rules.show("a", "b", "c")
        suspend fun arranged(staying: Int, count: Int) = rules.all.arranged(KeptFeed(listOf(group("a", "b", "d"), group("c", "e")), staying), count)
        val feed = arranged(staying = 2, count = 3)
        assertEquals(listOf(listOf("d"), listOf("e"), listOf("a")), feed.groups.ids())
        assertEquals("not the one that has been in sight", 2, feed.staying)
        assertEquals(listOf(listOf("d"), listOf()), arranged(staying = 2, count = 1).groups.ids())
        assertEquals("they're old", 0, arranged(staying = 0, count = 3).staying)
    }

    @Test
    fun `a feed without videos is asked for again, once`() = runBlocking {
        var asked = 0
        fun feed(answers: List<List<FeedGroup>?>) = flow { answers[asked++]?.let { emit(it) } }.neverEmpty()
        assertEquals(listOf(listOf(listOf("a"))), feed(listOf(null, listOf(group("a")))).toList().map { it.ids() })
        asked = 0
        val failure = runCatching { feed(listOf(null, listOf(group()), listOf(group("a")))).toList() }.exceptionOrNull()
        assertEquals(AppError.NoVideos, failure?.toAppError())
        assertEquals(2, asked)
    }

    @Test
    fun `the user's channels come first, with their new videos`() = testWithFiles { scope ->
        val rules = Rules(scope)
        rules.show("n2", "d")
        opened = setOf("n3")
        channels = listOf("by c", "by d", "by e")
        fun new(id: String, watched: WatchPosition? = null) = Video(id, id, subtitle = "by n • 1 view", watched = watched)
        latest = { listOf(new("n1"), new("n2"), new("n3"), new("n4", WatchPosition(1, 2, 3)), Video("c", "c", subtitle = "by c")) }
        rules.subscribed.fresh()
        rules.subscribed.names.await { it == setOf("by c", "by d", "by e", "by n") }
        val dismissal = Dismissal("token")
        val recommended = group("a", "c", "d", next = { group("f", "e") })
        val feed = rules.all.arranged(flowOf(listOf(FeedGroup(null, recommended.videos.map { it.copy(dismissal = dismissal) }, recommended.next)), listOf(group("g", "e")))).toList()
        assertEquals(listOf(listOf(listOf("n1", "c"), listOf("a")), listOf(listOf("e"), listOf("g")), listOf(listOf("n2", "d"))), feed.map { it.ids() })
        assertEquals("it can be told of", dismissal, feed[0][0].videos[1].dismissal)
        assertEquals(true, feed[0][0].videos[0].isRecommended)
        assertEquals(listOf("e", "f"), feed[0][1].next?.invoke()?.videos?.map { it.id })

        val kept = rules.all.arranged(KeptFeed(listOf(group("a", "d"), group("b", "e")), staying = 2), count = 3)
        assertEquals(listOf(listOf("e"), listOf("a"), listOf("b"), listOf()), kept.groups.ids())
        assertEquals("newer ones of them may come", 0, kept.staying)
        assertEquals(listOf("e", "a", "b", "d"), rules.all.rearranged(group("a", "d", "b", "e").videos).map { it.id })
        assertEquals("beside a video", listOf("d", "a"), rules.all.wanted(group("a", "d").videos, Unwanted(), rules.all.channels.value).map { it.id })
    }

    @Test
    fun `without the subscriptions there are the others`() = testWithFiles { scope ->
        latest = { throw java.io.IOException() }
        val rules = Rules(scope)
        assertEquals(listOf(listOf(listOf("a"))), rules.all.arranged(flowOf(listOf(group("a")))).toList().map { it.ids() })
        latest = { error("Not to be asked for a guest") }
        accounts.value = accountsOf(null)
        assertEquals(emptyList<Video>(), rules.subscribed.fresh())
    }

    @Test
    fun `channels are asked for once a day, or after a change`() = testWithFiles { scope ->
        val rules = Rules(scope)
        // One that's under way isn't begun again.
        suspend fun learn(name: String) = kotlinx.coroutines.withTimeout(5_000) {
            channels = listOf(name)
            while (rules.subscribed.known() != setOf(name)) {
                rules.subscribed.fresh()
                kotlinx.coroutines.delay(20)
            }
        }
        suspend fun staysAs(name: String) {
            repeat(5) {
                rules.subscribed.fresh()
                kotlinx.coroutines.delay(20)
            }
            assertEquals(setOf(name), rules.subscribed.known())
        }
        learn("one")
        channels = listOf("two")
        staysAs("one")
        rules.subscribed.onChanged()
        learn("two")
        now += 25 * 60 * 60_000L
        learn("three")
        now += 25 * 60 * 60_000L
        // It's more likely that YouTube hasn't told.
        channels = emptyList()
        staysAs("three")
    }

    @Test
    fun `an unfinished one doesn't come first once it's hidden`() = testWithFiles { scope ->
        val rules = Rules(scope)
        rules.watched.onWatched(Video("half", "Half", subtitle = "by half"), 50, 100)
        rules.all.first.await { it?.id == "half" }
        rules.blacklist.hideChannelOf(Video("half", "Half", subtitle = "by half"))
        assertNull(rules.all.first.await { it == null })
    }
}
