package io.github.youtopia.data

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WatchedVideosTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val accounts = MutableStateFlow<AccountState?>(accountsOf(1))
    /** The account's, the last first, and how much of each has been watched. */
    private var history = listOf<Video>()
    private val asked = mutableListOf<String?>()
    private var refusedAt: String? = null
    private val isHistoryKept = MutableStateFlow(true)
    private var mayGoThrough = true
    private val liked = HashSet<String>()
    private val published = HashMap<String, Long>()
    private val checked = mutableListOf<String>()
    private var now = 1_000 * DAY

    private fun video(id: String, percent: Int, isShorts: Boolean = false) =
        Video(id, "Title $id", isShorts = isShorts, watched = WatchPosition(percent * 1_000L, 100_000, now))

    private fun watched(scope: CoroutineScope) = WatchedVideos(
        folder.root.resolve("watched.json"), accounts, scope,
        history = { token ->
            asked += token
            val from = token?.toInt() ?: 0
            if (token != null && token == refusedAt) null
            else HistoryPage(history.drop(from).take(PAGE), "${from + PAGE}".takeIf { from + PAGE < history.size })
        },
        isHistoryKept, { mayGoThrough },
        isLiked = { checked += it; it in liked },
        publishedMs = { published[it] },
        now = { now },
    )

    @Test
    fun `only what has been watched to the end isn't wanted`() = testWithFiles { scope ->
        val watched = watched(scope)
        watched.onWatched(video("half", 0), 50_000, 100_000)
        watched.unfinished.await { it?.id == "half" }
        assertTrue(watched.known().isEmpty())
        watched.onWatched(video("whole", 0), 91_000, 100_000)
        watched.unwanted.await { it == setOf("whole") }
        assertNull("nothing is left of the last one", watched.unfinished.value)
        assertEquals(1, watched.count.value)
    }

    @Test
    fun `what has been watched to the end isn't unfinished when it's opened again`() = testWithFiles { scope ->
        val watched = watched(scope)
        watched.onWatched(video("whole", 0), 95_000, 100_000)
        watched.unwanted.await { it == setOf("whole") }
        watched.onWatched(video("whole", 0), 20_000, 100_000)
        delay(300)
        assertNull(watched.unfinished.value)
        assertEquals(setOf("whole"), watched.known())
    }

    @Test
    fun `the one left unfinished stays the same while another plays`() = testWithFiles { scope ->
        val watched = watched(scope)
        suspend fun watch(id: String, positionMs: Long) {
            watched.onWatched(video(id, 0), positionMs, 100_000)
            delay(200)
        }
        assertNull(watched.unfinishedBefore("a"))
        watch("half", 50_000)
        assertEquals("half", watched.unfinishedBefore("a"))
        repeat(2) { watch("a", 10_000) }
        assertEquals("half", watched.unfinishedBefore("a"))
        assertEquals("a", watched.unfinishedBefore("b"))
        watch("a", 100_000)
        assertNull("it's been watched to the end since", watched.unfinishedBefore("b"))
    }

    @Test
    fun `the whole history is gone through once, then only what's new`() = testWithFiles { scope ->
        history = List(20) { video("v$it", if (it % 2 == 0) 100 else 50) }
        val watched = watched(scope)
        watched.sync()
        watched.count.await { it == 10 }
        assertEquals(setOf("v0", "v2", "v18"), watched.known().filterTo(HashSet()) { it in setOf("v0", "v1", "v2", "v18", "v19") })
        delay(300)
        asked.clear()
        history = List(7) { video("n$it", 95) } + history
        watched.sync()
        watched.count.await { it == 17 }
        delay(300)
        assertEquals(listOf(null, "5"), asked)
    }

    @Test
    fun `goes on where it was stopped`() = testWithFiles { scope ->
        history = List(20) { video("v$it", 100) }
        mayGoThrough = false
        val watched = watched(scope)
        watched.sync()
        watched.count.await { it == 5 }
        delay(200)
        asked.clear()
        mayGoThrough = true
        watched.sync()
        watched.count.await { it == 20 }
        assertEquals(listOf(null, "5", "10", "15"), asked)
    }

    @Test
    fun `the last one of the history comes first if it's left unfinished`() = testWithFiles { scope ->
        mayGoThrough = false
        val watched = watched(scope)
        history = listOf(video("short", 10, isShorts = true), video("elsewhere", 40), video("older", 20))
        watched.sync()
        assertEquals(40_000L, watched.unfinished.await { it?.id == "elsewhere" }?.watched?.positionMs)
        // YouTube doesn't have it yet.
        watched.onWatched(video("here", 0), 30_000, 100_000)
        watched.unfinished.await { it?.id == "here" }
        watched.sync()
        delay(300)
        assertEquals("here", watched.unfinished.value?.id)
        now += DAY
        history = listOf(video("later", 99)) + history
        watched.sync()
        watched.unfinished.await { it == null }
    }

    @Test
    fun `what's watched here counts if YouTube isn't told`() = testWithFiles { scope ->
        isHistoryKept.value = false
        history = listOf(video("elsewhere", 40))
        val watched = watched(scope)
        watched.onWatched(video("here", 0), 30_000, 100_000)
        watched.unfinished.await { it?.id == "here" }
        now += DAY
        watched.sync()
        delay(500)
        assertEquals("here", watched.unfinished.value?.id)
    }

    @Test
    fun `a liked one may be recommended a year after it was published`() = testWithFiles { scope ->
        val watched = watched(scope)
        listOf("old", "new", "plain", "unknown").forEach { watched.onWatched(video(it, 0), 100_000, 100_000) }
        watched.count.await { it == 4 }
        liked += listOf("old", "new", "unknown")
        published["old"] = now - 366 * DAY
        published["new"] = now - 300 * DAY
        published["plain"] = now - 900 * DAY
        watched.check(listOf("old", "new"))
        watched.check(listOf("plain", "unknown"))
        watched.unwanted.await { it == setOf("new", "plain", "unknown") }
        withClue { checked.size == 4 }
        delay(200)
        watched.check(listOf("old", "new", "plain"))
        delay(3_500)
        assertEquals("it's known already", 4, checked.size)
        now += 70 * DAY
        watched.check(listOf("new"))
        watched.unwanted.await { it == setOf("plain", "unknown") }
        liked -= "old"
        watched.onLikeChanged("old")
        watched.unwanted.await { "old" in it }
    }

    private suspend fun withClue(isDone: () -> Boolean) {
        repeat(100) { if (!isDone()) delay(50) }
        assertTrue(isDone())
    }

    private companion object {
        const val DAY = 24 * 60 * 60_000L
        const val PAGE = 5
    }
}
