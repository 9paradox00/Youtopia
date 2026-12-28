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
    private var now = 1_000_000L

    private inner class Rules(scope: CoroutineScope) {
        val blacklist = Blacklist(folder.root.resolve("blacklist.json"), accounts, scope) { _, _ -> }
        val watched = WatchedVideos(
            folder.root.resolve("watched.json"), accounts, scope, { null }, flowOf(true), { false }, { false }, { null },
        )
        val shown = ShownVideos(folder.root.resolve("shown.json"), accounts, scope, { opened }, { now })
        val all = Recommendations(blacklist, watched, shown, scope)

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
    fun `an unfinished one doesn't come first once it's hidden`() = testWithFiles { scope ->
        val rules = Rules(scope)
        rules.watched.onWatched(Video("half", "Half", subtitle = "by half"), 50, 100)
        rules.all.first.await { it?.id == "half" }
        rules.blacklist.hideChannelOf(Video("half", "Half", subtitle = "by half"))
        assertNull(rules.all.first.await { it == null })
    }
}
