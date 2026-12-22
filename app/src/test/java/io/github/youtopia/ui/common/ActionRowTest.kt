package io.github.youtopia.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test

class ActionRowTest {
    private fun inFull(room: Int, least: Int = 96) = fittingInFull(room, least, full = listOf(110, 126), short = listOf(50, 50))

    @Test
    fun `the last one gets short first, then the one before`() {
        assertEquals(2, inFull(400))
        assertEquals(1, inFull(300))
        assertEquals(0, inFull(260))
        assertEquals("no room at all", 0, inFull(100))
    }

    @Test
    fun `the main one stays the widest, and as wide as it has to be`() {
        assertEquals("126 are left", 2, inFull(362))
        assertEquals("125 are left", 1, inFull(361))
        assertEquals("140 are needed", 1, inFull(362, least = 140))
        assertEquals("110 are left", 1, inFull(270))
        assertEquals("109 are left", 0, inFull(269))
    }

    @Test
    fun `without others`() = assertEquals(0, fittingInFull(300, 96, emptyList(), emptyList()))
}
