package io.github.youtopia.ui.video

import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneHoldTest {
    @Test
    fun holdIsToldOnlyWhenItIsClear() {
        assertEquals(listOf(PhoneHold.Upright, PhoneHold.Upright, PhoneHold.Upright), listOf(0, 25, 340).map(::phoneHold))
        assertEquals(listOf(PhoneHold.Sideways, PhoneHold.Sideways), listOf(90, 270).map(::phoneHold))
        assertEquals("in between, upside down, lying flat", listOf(null, null, null), listOf(45, 180, -1).map(::phoneHold))
    }
}
