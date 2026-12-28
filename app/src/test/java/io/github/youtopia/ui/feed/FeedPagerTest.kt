package io.github.youtopia.ui.feed

import io.github.youtopia.data.AppError
import io.github.youtopia.data.AppException
import io.github.youtopia.data.FeedGroup
import io.github.youtopia.data.KeptFeed
import io.github.youtopia.data.Video
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class FeedPagerTest {
    private val pager = FeedPager(CoroutineScope(Dispatchers.Unconfined))

    private fun videos(vararg ids: String, shorts: Boolean = false) =
        ids.map { Video(id = it, title = it, isShorts = shorts) }

    private fun group(title: String?, vararg ids: String, more: (suspend () -> FeedGroup?)? = null) =
        FeedGroup(title, videos(*ids), more)

    private val sections get() = pager.state.value.sections.map { s -> s.videos.joinToString("") { it.id } }
    private val status get() = pager.state.value.status

    @Test
    fun singleGroupGrowsInPlace() {
        pager.load { flowOf(listOf(group(null, "a", "b") { group(null, "c") { group(null, "d") } })) }
        assertEquals(FeedStatus.HasMore, status)
        pager.loadMore()
        pager.loadMore()
        assertEquals(listOf("abcd"), sections)
        assertEquals(FeedStatus.End, status)
        pager.loadMore()
        assertEquals(FeedStatus.End, status)
    }

    @Test
    fun groupsContinueAfterAllOfThem() {
        pager.load {
            flowOf(
                listOf(group("1", "a") { group("1", "c") { group("1", "d") } }),
                listOf(group("2", "b") { group("2", "e") }),
            )
        }
        assertEquals(listOf("a", "b"), sections)
        repeat(3) { pager.loadMore() }
        assertEquals(listOf("a", "b", "cd", "e"), sections)
        assertEquals(FeedStatus.End, status)
    }

    @Test
    fun repeatsAreDroppedAndStartingOverEndsTheFeed() {
        var loads = 0
        fun same(): FeedGroup = group(null, "a", "b") { loads++; same() }
        pager.load { flowOf(listOf(same())) }
        pager.loadMore()
        assertEquals(listOf("ab"), sections)
        assertEquals(FeedStatus.End, status)
        assertEquals(3, loads)
    }

    private val withShelf = FeedPager(CoroutineScope(Dispatchers.Unconfined), hasOneShelf = true)
    private fun shorts(vararg ids: String) = FeedGroup(null, videos(*ids, shorts = true), null)
    private fun FeedState.ids() = sections.map { s -> s.videos.joinToString("") { it.id } }

    @Test
    fun allTheShortsAreInOneRowAfterThreeVideos() {
        fun ids() = withShelf.state.value.ids()
        val feed = MutableSharedFlow<List<FeedGroup>>()
        withShelf.load({ KeptFeed(listOf(shorts("1", "2"), group(null, "a", "b"), shorts("3"), group(null, "c", "d", "e"))) }) { feed }
        assertEquals(listOf("ab", "c", "123", "de"), ids())
        withShelf.onUsed(5)
        runBlocking {
            feed.emit(listOf(shorts("4"), group(null, "f")))
            feed.emit(listOf(shorts("2", "5")))
        }
        assertEquals("what's in sight stays, and the row only grows at its end", listOf("ab", "c", "12345", "d", "f"), ids())
    }

    @Test
    fun theRowOfShortsIsNeverTheFirst() = runBlocking {
        val feed = MutableSharedFlow<List<FeedGroup>>()
        withShelf.load({ KeptFeed(listOf(shorts("0"))) }) { feed }
        assertEquals(emptyList<String>(), withShelf.state.value.ids())
        feed.emit(listOf(shorts("1")))
        assertEquals("it waits for the videos", emptyList<String>(), withShelf.state.value.ids())
        feed.emit(listOf(group(null, "a"), shorts("2")))
        assertEquals(listOf("a"), withShelf.state.value.ids())
        feed.emit(listOf(group(null, "b", "c", "d")))
        assertEquals(listOf("a", "bc", "12", "d"), withShelf.state.value.ids())
        val state = withShelf.state.value
        assertEquals("one to go on with is one of the three", listOf("xa", "b", "12", "c", "d"), state.startingWith(Video("x", "")).withOneShelf().ids())
        assertEquals("others take the place of those hidden", listOf("bc", "d", "12"), state.without { it.id == "a" }.withOneShelf().ids())
        assertEquals(emptyList<String>(), state.without { !it.isShorts }.withOneShelf().ids())
    }

    @Test
    fun nextPagesAddToTheRowOfShorts() {
        val more: suspend () -> FeedGroup? = {
            FeedGroup(null, videos("5", shorts = true), next = { FeedGroup(null, videos("d") + videos("6", shorts = true) + videos("e", "f"), null) })
        }
        withShelf.load { flowOf(listOf(shorts("4"), group(null, "c", more = more))) }
        assertEquals("there are no more for now", listOf("c", "4"), withShelf.state.value.ids())
        withShelf.loadMore()
        assertEquals("a page with nothing but Shorts is followed by the next one", listOf("c", "de", "456", "f"), withShelf.state.value.ids())
        assertEquals(FeedStatus.End, withShelf.state.value.status)
    }

    @Test
    fun shortsShelfIsNotContinued() {
        pager.load {
            flowOf(listOf(FeedGroup("Shorts", videos("s", shorts = true)) { error("Not expected") }))
        }
        assertEquals(true, pager.state.value.sections.single().isShorts)
        assertEquals(FeedStatus.End, status)
    }

    @Test
    fun failedPageCanBeRetried() {
        var online = false
        val more: suspend () -> FeedGroup? = {
            if (!online) throw IllegalStateException(IOException())
            group(null, "b")
        }
        pager.load { flowOf(listOf(group(null, "a", more = more))) }
        pager.loadMore()
        assertEquals(FeedStatus.Failed(AppError.Network, isMore = true), status)
        assertEquals(listOf("a"), sections)
        online = true
        pager.retry()
        assertEquals(listOf("ab"), sections)
    }

    @Test
    fun failedRefreshKeepsVideos() {
        var online = true
        pager.load { flow { if (online) emit(listOf(group(null, "a"))) else throw IOException() } }
        online = false
        pager.refresh()
        assertEquals(FeedStatus.Failed(AppError.Network, isMore = false), status)
        assertEquals(listOf("a"), sections)
        online = true
        pager.retry()
        assertEquals(listOf("a"), sections)
        assertEquals(FeedStatus.End, status)
    }

    @Test
    fun newFeedReplacesOneStillLoading() {
        val slow = CompletableDeferred<Unit>()
        val old: Flow<List<FeedGroup>> = flow { slow.await(); emit(listOf(group(null, "old"))) }
        pager.load { old }
        assertEquals(FeedStatus.Loading, status)
        pager.load { flowOf(listOf(group(null, "new"))) }
        slow.complete(Unit)
        assertEquals(listOf("new"), sections)
    }

    @Test
    fun rowsBeforeShortsAreFull() {
        fun section(vararg ids: String, shorts: Boolean = false) = FeedSection(videos(*ids, shorts = shorts))
        fun rows(columns: Int, vararg sections: FeedSection) =
            sections.toList().inFullRows(columns).map { s -> s.videos.joinToString("") { it.id } }
        val feed = arrayOf(section("a", "b", "c", "d"), section("x", "y", shorts = true), section("e", "f", "g", "h"))
        assertEquals(listOf("abc", "xy", "defgh"), rows(3, *feed))
        assertEquals(listOf("abcd", "xy", "efgh"), rows(2, *feed))
        assertEquals("too few for a row", listOf("xy", "ab"), rows(3, section("a"), section("x", "y", shorts = true), section("b")))
        assertEquals("nothing after them", listOf("ab", "xy"), rows(3, section("a", "b"), section("x", "y", shorts = true)))
    }

    @Test
    fun whatIsKeptGivesWayToTheNewOnes() {
        val feed = MutableSharedFlow<List<FeedGroup>>()
        pager.load(kept = { KeptFeed(listOf(group(null, "a", "b"))) }) { feed }
        assertEquals(listOf("ab"), sections)
        assertEquals(true, pager.state.value.isKept)
        val generation = pager.state.value.generation
        runBlocking { feed.emit(listOf(group(null, "c", "a"))) }
        assertEquals("the same video may come again", listOf("ca"), sections)
        assertEquals(false, pager.state.value.isKept)
        assertEquals(generation + 1, pager.state.value.generation)
    }

    @Test
    fun newOnesComeAfterWhatIsBeingLookedAt() {
        val feed = MutableSharedFlow<List<FeedGroup>>()
        pager.load(kept = { KeptFeed(listOf(group(null, "a", "b"), FeedGroup(null, videos("s", "t", shorts = true), null), group(null, "c", "d"))) }) { feed }
        val generation = pager.state.value.generation
        pager.onUsed(4)
        pager.onUsed(1)
        runBlocking { feed.emit(listOf(group(null, "d", "a", "e"))) }
        assertEquals("the row of Shorts is one of the four", listOf("ab", "st", "c", "de"), sections)
        assertEquals("it stays where it is", generation, pager.state.value.generation)
        runBlocking { feed.emit(listOf(group(null, "f"))) }
        assertEquals(listOf("ab", "st", "c", "de", "f"), sections)
        pager.refresh()
        runBlocking { feed.emit(listOf(group(null, "g"))) }
        assertEquals("asked for by hand", listOf("g"), sections)
    }

    @Test
    fun recentOnesStayWithoutHavingBeenSeen() {
        val feed = MutableSharedFlow<List<FeedGroup>>()
        val kept = KeptFeed(listOf(FeedGroup(null, videos("s", "t", shorts = true), null), group(null, "a", "b"), group(null, "seen")), staying = 2)
        pager.load(kept = { kept }) { feed }
        val generation = pager.state.value.generation
        runBlocking { feed.emit(listOf(group(null, "c", "seen"))) }
        assertEquals(listOf("st", "ab", "cseen"), sections)
        assertEquals(generation, pager.state.value.generation)
        assertEquals("nothing comes in their place", false, pager.state.value.isRefreshing)
        pager.refresh()
        assertEquals(true, pager.state.value.isRefreshing)
        runBlocking { feed.emit(listOf(group(null, "d"))) }
        assertEquals(listOf("d"), sections)
    }

    @Test
    fun whatIsKeptStaysWhenNothingComes() {
        var answer: List<FeedGroup>? = null
        pager.load(kept = { KeptFeed(listOf(group(null, "a")), staying = 1) }) { flow { emit(answer ?: throw AppException(AppError.NoVideos)) } }
        assertEquals(listOf("a"), sections)
        assertEquals("told of below them", FeedStatus.Failed(AppError.NoVideos, isMore = true), status)
        answer = listOf(group(null, "b"))
        pager.retry()
        assertEquals(listOf("a", "b"), sections)
        assertEquals(FeedStatus.End, status)
        answer = null
        pager.refresh()
        assertEquals("nor do they go when asked for by hand", listOf("a", "b"), sections)
    }

    @Test
    fun othersComeToTheTopWhenNothingNewDoes() {
        var error: Exception? = null
        val feed = listOf(group(null, "a", "b"), FeedGroup(null, videos("s", shorts = true), null), group(null, "c", "d") { group(null, "e") })
        pager.load(rearranged = { all -> all.sortedBy { it.id in setOf("a", "b") } }) { flow { emit(error?.let { throw it } ?: feed) } }
        val generation = pager.state.value.generation
        error = AppException(AppError.NoVideos)
        pager.refresh()
        assertEquals(listOf("cd", "s", "ab"), sections)
        assertEquals("the grid goes to the top", generation + 1, pager.state.value.generation)
        assertEquals("it goes on from where it was", FeedStatus.HasMore, status)
        pager.loadMore()
        assertEquals(listOf("cd", "s", "ab", "e"), sections.take(4))
        pager.refresh()
        assertEquals("the next one has come up as well", listOf("cd", "s", "ea", "b"), sections)
        pager.refresh()
        assertEquals("nothing else to show", FeedStatus.Failed(AppError.NoVideos, isMore = false), status)
        error = null
        pager.refresh()
        error = IOException()
        pager.refresh()
        assertEquals(listOf("cd", "s", "ab"), sections)
        assertEquals("the user is told why", FeedStatus.Failed(AppError.Network, isMore = false), status)
    }

    @Test
    fun sameVideoIsNeverThereTwice() {
        val feed = MutableSharedFlow<List<FeedGroup>>()
        pager.load(kept = { KeptFeed(listOf(group(null, "a", "b"), group(null, "b", "c"), group(null, "a"))) }) { feed }
        assertEquals(listOf("ab", "c"), sections)
        pager.onUsed(3)
        runBlocking { feed.emit(listOf(group(null, "c", "d"), group(null, "d", "b", "e"))) }
        assertEquals(listOf("ab", "c", "d", "e"), sections)
    }

    @Test
    fun whatIsKeptStaysWithoutTheNetwork() {
        pager.load(kept = { KeptFeed(listOf(group(null, "a"))) }) { flow { throw IOException() } }
        assertEquals(listOf("a"), sections)
        assertEquals(FeedStatus.Failed(AppError.Network, isMore = false), status)
        pager.load { flowOf(listOf(group(null, "b"))) }
        assertEquals(listOf("b"), sections)
    }

    @Test
    fun `one that's to come first does, wherever it was`() {
        fun videos(vararg ids: String, isShorts: Boolean = false) = FeedSection(ids.map { Video(it, it, isShorts = isShorts) })
        fun FeedState.ids() = sections.map { section -> section.videos.map { it.id } }
        val state = FeedState(listOf(videos("s", isShorts = true), videos("a", "b"), videos("c")))
        assertEquals(listOf(listOf("x", "a", "b"), listOf("s"), listOf("c")), state.startingWith(Video("x", "x")).ids())
        assertEquals(listOf(listOf("c", "a", "b"), listOf("s")), state.startingWith(Video("c", "c")).ids())
        assertEquals(state, state.startingWith(null))
        assertEquals("not on its own", FeedState(), FeedState().startingWith(Video("x", "x")))
    }
}
