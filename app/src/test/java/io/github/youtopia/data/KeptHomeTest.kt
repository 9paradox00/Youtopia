package io.github.youtopia.data

import android.app.Application
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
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
class KeptHomeTest {
    @get:Rule
    val folder = TemporaryFolder()

    private var account = "1"
    private var now = 1_000_000_000L
    private val home by lazy { KeptHome(File(folder.root, "home.json"), CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), { now }) { account } }

    private fun group(vararg ids: String) = FeedGroup(null, ids.map { Video(it, "Title $it", dismissal = Dismissal("token $it")) }, next = { null })

    private fun load(feed: Flow<List<FeedGroup>>) = runBlocking { home.keeping(feed).toList() }

    private fun kept() = runBlocking { home.feed().groups }

    /** The file is written in its own time. */
    private fun assertKept(vararg groups: List<String>) = runBlocking {
        val expected = groups.toList()
        suspend fun ids() = home.feed().groups.map { group -> group.videos.map { it.id } }
        withTimeoutOrNull(2_000) { while (ids() != expected) delay(10) }
        assertEquals(expected, ids())
    }

    @Test
    fun beginningIsKeptWithItsGroups() {
        assertTrue(kept().isEmpty())
        val passed = load(flowOf(listOf(group("a", "b")), listOf(group(), group(*Array(70) { "c$it" }))))
        assertEquals("nothing is lost on the way", 70, passed[1][1].videos.size)
        assertKept(listOf("a", "b"), List(58) { "c$it" })
        assertEquals("Title a", kept()[0].videos[0].title)
        assertEquals("it may still be dismissed", Dismissal("token a"), kept()[0].videos[0].dismissal)
        load(flowOf(listOf(group("d"))))
        assertKept(listOf("d"))
    }

    @Test
    fun recentOnesStay() {
        load(flowOf(listOf(group("a"), group("b"))))
        assertKept(listOf("a"), listOf("b"))
        fun staying() = runBlocking { home.feed().staying }
        now += 2 * 60 * 60_000L
        assertEquals(2, staying())
        now += 2 * 60 * 60_000L
        assertEquals(0, staying())
        now -= 24 * 60 * 60_000L
        assertEquals("the clock has been set back", 0, staying())
    }

    @Test
    fun streamsAreNotKept() {
        load(flowOf(listOf(FeedGroup(null, listOf(Video("a", "A", isLive = true), Video("b", "B")), null))))
        assertKept(listOf("b"))
    }

    @Test
    fun failureLeavesWhatThereWas() {
        load(flowOf(listOf(group("a"))))
        load(flow<List<FeedGroup>> { throw IOException() }.catch { })
        assertKept(listOf("a"))
    }

    @Test
    fun anotherAccountHasItsOwn() {
        load(flowOf(listOf(group("a"))))
        assertKept(listOf("a"))
        account = "2"
        assertTrue(kept().isEmpty())
    }
}
