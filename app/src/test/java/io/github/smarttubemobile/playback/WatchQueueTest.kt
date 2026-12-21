package io.github.smarttubemobile.playback

import io.github.smarttubemobile.data.Video
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WatchQueueTest {
    private val queue = WatchQueue()
    private val a = Video("a", "A")
    private val b = Video("b", "B")
    private val c = Video("c", "C")

    @Test
    fun goesThereAndBack() {
        queue.open(a)
        assertNull(queue.previous)
        assertNull(queue.goToNext())
        queue.suggest("a", listOf(a, b, c))
        assertEquals(b, queue.goToNext())
        assertNull("not known yet", queue.next)
        assertEquals(a, queue.goToPrevious())
        assertNull(queue.previous)
        // The suggestions come again, but the way on is known.
        queue.suggest("a", listOf(c))
        assertEquals(b, queue.goToNext())
    }

    @Test
    fun doesNotGoInCircles() {
        queue.open(a)
        queue.open(b)
        queue.suggest("b", listOf(a, c))
        assertEquals(c, queue.next)
        queue.suggest("b", listOf(a))
        assertNull(queue.next)
    }

    @Test
    fun choosingAnotherVideoForgetsTheWayOn() {
        queue.open(a)
        queue.open(b)
        queue.goToPrevious()
        queue.open(c)
        assertNull(queue.next)
        assertEquals(a, queue.previous)
    }

    @Test
    fun sameVideoAndLateSuggestionsChangeNothing() {
        queue.open(a)
        queue.open(a.copy(title = "again"))
        assertNull(queue.previous)
        queue.suggest("b", listOf(c))
        assertNull(queue.next)
        queue.clear()
        assertNull(queue.current)
    }

    @Test
    fun listIsGoneThroughInItsOrderAndEnds() {
        queue.open(listOf(a, b, c), 1)
        assertEquals(a, queue.previous)
        // What's like this one isn't in the list.
        queue.suggest("b", listOf(Video("d", "D")))
        assertEquals(c, queue.goToNext())
        queue.suggest("c", listOf(Video("d", "D")))
        assertNull(queue.next)
        assertEquals(b, queue.goToPrevious())
        assertEquals(a, queue.goToPrevious())
        assertNull(queue.previous)
        assertEquals(b, queue.goToNext())
    }

    @Test
    fun videoChosenAfterAListIsFollowedBySuggestions() {
        queue.open(listOf(a, b), 0)
        queue.open(c)
        queue.suggest("c", listOf(Video("d", "D")))
        assertEquals("d", queue.next?.id)
        assertEquals(a, queue.previous)
    }

    @Test
    fun listGoesOnWithWhatIsAddedLater() {
        val d = Video("d", "D")
        queue.open(listOf(a, b), 0)
        queue.append(listOf(c, d))
        assertEquals(listOf(b, c, d), List(3) { queue.goToNext() })
        assertNull(queue.next)
        // Too late: another video has been chosen.
        queue.open(a)
        queue.append(listOf(b))
        assertNull(queue.next)
    }
}
