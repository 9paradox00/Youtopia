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
}
