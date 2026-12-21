package io.github.youtopia.data

import java.io.IOException
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class GuestHomeTest {
    private var watched = listOf("a", "b")
    private var related: (String) -> List<Video> = { id -> listOf(video("${id}1"), video("${id}2")) }
    private var popular: () -> List<FeedGroup> = { listOf(FeedGroup(null, listOf(video("popular")), null)) }

    private fun video(id: String) = Video(id, id)

    private fun load(): List<FeedGroup> = runBlocking {
        GuestHome({ watched }, { related(it) }, { popular() }).videos().toList().flatten()
    }

    private val FeedGroup.ids get() = videos.map { it.id }

    @Test
    fun similarToTheWatchedComeBeforeThePopular() =
        assertEquals(listOf(listOf("a1", "b1", "a2", "b2"), listOf("popular")), load().map { it.ids })

    @Test
    fun newGuestGetsThePopular() {
        watched = emptyList()
        assertEquals(listOf(listOf("popular")), load().map { it.ids })
    }

    @Test
    fun watchedAreNotOffered() {
        related = { listOf(video("a"), video("b"), video("c")) }
        assertEquals(listOf("c"), load().first().ids)
    }

    @Test
    fun goesOnWithSimilarToTheSimilar() = runBlocking {
        val first = load().first()
        assertEquals(listOf("a11", "b11", "a21", "b21", "a12", "b12", "a22", "b22"), first.next!!()!!.ids)
    }

    @Test
    fun endsWithNothingNew() = runBlocking {
        related = { listOf(video("a1")) }
        assertNull(load().first().next!!())
    }

    @Test
    fun oneThatFailsLeavesTheOthers() {
        related = { if (it == "a") throw IOException() else listOf(video("b1")) }
        assertEquals(listOf("b1"), load().first().ids)
        popular = { throw IOException() }
        assertEquals(listOf(listOf("b1")), load().map { it.ids })
        related = { throw IOException() }
        assertThrows(IOException::class.java) { load() }
    }

    @Test
    fun failedPageCanBeAskedForAgain() = runBlocking {
        val next = load().first().next!!
        val answer = related
        related = { throw IOException() }
        assertThrows(IOException::class.java) { runBlocking { next() } }
        related = answer
        assertEquals("a11", next()!!.ids.first())
    }
}
