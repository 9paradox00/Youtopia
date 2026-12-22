package io.github.youtopia.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test

class ActionRowTest {
    private val weights = listOf(1f, 1.3f, 1.5f)

    @Test
    fun `the width is divided by the weights, to the last pixel`() {
        assertEquals(listOf(100, 130, 150), shares(380, weights, listOf(80, 36, 36)))
        assertEquals(1001, shares(1001, weights, listOf(0, 0, 0)).sum())
    }

    @Test
    fun `one that needs more gets it from the others`() {
        assertEquals(listOf(100, 65, 75), shares(240, weights, listOf(100, 36, 36)))
        assertEquals(listOf(100, 40, 36), shares(176, weights, listOf(100, 40, 36)))
        assertEquals("no room at all", listOf(100, 40, 36), shares(90, weights, listOf(100, 40, 36)))
    }
}
