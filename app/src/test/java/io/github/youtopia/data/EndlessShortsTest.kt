package io.github.youtopia.data

import android.app.Application
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class EndlessShortsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val tokens = mutableListOf<String?>()
    private var account = "1"
    private var subscribed = emptyList<String>()
    private var isOffline = false
    private var isQuickWayThere = true
    /** Pages of ten: p0, p1 and so on. */
    private var last = 0
    private val file by lazy { File(folder.root, "shorts.json") }

    private val shorts by lazy {
        EndlessShorts(
            file, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            account = { account },
            page = { token ->
                if (isOffline) throw AppException(AppError.Network)
                tokens += token
                ShortsPage(List(10) { ShortsPage.Entry("p${last++}", null) }, "token$last")
            },
            subscribed = { if (isOffline) throw IOException() else subscribed.map(::short) },
            find = { if (isQuickWayThere) QuickVideo("Title of $it", "Channel", VideoStreams(StreamSource.Hls(it), false, 1f)) else null },
            usual = { flowOf(listOf(FeedGroup(null, listOf(short("core")), null))) },
        )
    }

    private fun short(id: String) = Video(id, id, isShorts = true)

    private fun load(): List<FeedGroup> = runBlocking { shorts.shorts().toList().flatten() }

    private fun List<FeedGroup>.ids() = flatMap { it.videos }.map { it.id }

    @Test
    fun subscriptionsAreAmongTheOthersAndMoreComes() {
        subscribed = listOf("s1", "s2")
        val groups = load()
        assertEquals(12, groups.ids().toSet().size)
        assertTrue(groups.ids().containsAll(listOf("s1", "s2", "p0", "p9")))
        assertEquals("Title of p0", groups.single().videos.first { it.id == "p0" }.title)
        val more = runBlocking { groups.single().next!!() }!!
        assertEquals("p10", more.videos.first().id)
        assertEquals(listOf(null, "token10"), tokens)
    }

    @Test
    fun unseenAreThereAtOnceTheNextTimeAndTheSeenDontComeAgain() {
        subscribed = listOf("s1")
        val first = load().ids()
        first.take(3).forEach(shorts::onSeen)
        val groups = load()
        assertEquals("before anything is loaded", first.drop(3).take(5), groups.first().videos.map { it.id })
        assertTrue(groups.ids().none { it in first.take(3) })
        assertEquals(groups.ids().distinct(), groups.ids())
        assertEquals(first.drop(3).take(5), runBlocking { shorts.first() }.map { it.id })
    }

    @Test
    fun withEnoughOfThemNoPageIsAskedFor() {
        repeat(3) { load() }
        assertEquals(2, tokens.size)
    }

    @Test
    fun offlineThoseLeftAreShown() {
        val first = load().ids()
        isOffline = true
        var failure: Throwable? = null
        val groups = runBlocking { shorts.shorts().catch { failure = it }.toList().flatten() }
        assertEquals(first, groups.ids())
        assertEquals(AppError.Network, (failure as AppException).error)
    }

    @Test
    fun anotherAccountHasItsOwn() {
        load()
        account = "2"
        assertEquals("p10", load().ids().first())
    }

    @Test
    fun coreIsAskedIfTheQuickWayIsClosed() {
        isQuickWayThere = false
        assertEquals(listOf("core"), load().ids())
    }
}
