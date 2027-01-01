package io.github.youtopia.data

import android.app.Application
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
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
class CategoriesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val asked = CopyOnWriteArrayList<String>()
    private var now = 1_000_000_000_000L

    /** Those beginning with "m" are music. */
    private var find: suspend (String) -> String? = { if (it.startsWith("m")) "Music" else "Gaming" }

    private fun categories(scope: CoroutineScope, file: String = "categories.json") = Categories(folder.root.resolve(file), scope, { asked += it; find(it) }, { now })

    @Test
    fun `those of the same category are found, and remembered`() = testWithFiles { scope ->
        assertEquals(setOf("m1", "m2"), categories(scope).alike("m", listOf("g1", "m1", "g2", "m2")))
        assertEquals(setOf("m", "g1", "m1", "g2", "m2"), asked.toSet())
        // Two can't have the same file open.
        folder.root.resolve("categories.json").copyTo(folder.root.resolve("copy.json"))
        asked.clear()
        assertEquals("after a restart too", setOf("g2"), categories(scope, "copy.json").alike("g1", listOf("m1", "g2")))
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun `both who ask at once get one answer`() = testWithFiles { scope ->
        val categories = categories(scope)
        val isTold = CompletableDeferred<Unit>()
        find = { isTold.await(); "Music" }
        val answers = List(2) { async { categories.alike("a", listOf("b")) } }
        while (asked.size < 2) delay(20)
        isTold.complete(Unit)
        assertEquals(List(2) { setOf("b") }, answers.map { it.await() })
        assertEquals(listOf("a", "b"), asked.sorted())
    }

    @Test
    fun `what takes too long is for the next time`() = testWithFiles { scope ->
        val categories = categories(scope)
        val isTold = CompletableDeferred<Unit>()
        find = { if (it == "slow") isTold.await(); "Music" }
        assertEquals(emptySet<String>(), categories.alike("a", listOf("b", "slow")))
        isTold.complete(Unit)
        delay(300)
        assertEquals("the order doesn't change any more", emptySet<String>(), categories.alike("a", listOf("b", "slow")))
        assertEquals(setOf("a", "slow"), categories.alike("b", listOf("a", "slow")))
        assertEquals("they aren't asked about again", 3, asked.size)
    }

    @Test
    fun `those that aren't told are asked about again`() = testWithFiles { scope ->
        val categories = categories(scope)
        find = { if (it == "lost") throw IOException() else if (it == "untold") null else "Music" }
        assertEquals(setOf("b"), categories.alike("a", listOf("lost", "untold", "b")))
        assertEquals("without its own there's nothing to go by", emptySet<String>(), categories.alike("untold", listOf("a", "lost")))
        find = { "Music" }
        assertEquals(setOf("a", "lost"), categories.alike("untold", listOf("a", "lost", "a")))
    }

    @Test
    fun `there's a limit for a video and for an hour`() = testWithFiles { scope ->
        val categories = categories(scope)
        fun others(video: Int) = List(30) { "m$video-$it" }
        assertEquals("the video is one of them", others(0).take(Categories.MAX_AT_ONCE - 1).toSet(), categories.alike("m0", others(0)))
        assertEquals(Categories.MAX_AT_ONCE, asked.size)
        for (video in 1..20) categories.alike("m$video", others(video))
        assertEquals(Categories.MAX_AN_HOUR, asked.size)
        assertEquals("what's known is still of use", others(0).take(Categories.MAX_AT_ONCE - 1).toSet(), categories.alike("m0", others(0)))
        now += 60 * 60_000L
        assertTrue(categories.alike("m20", others(20)).isNotEmpty())
        assertEquals(Categories.MAX_AN_HOUR + Categories.MAX_AT_ONCE, asked.size)
    }
}
