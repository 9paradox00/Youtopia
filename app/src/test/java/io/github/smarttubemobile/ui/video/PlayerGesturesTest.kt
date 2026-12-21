package io.github.smarttubemobile.ui.video

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import io.github.smarttubemobile.data.Chapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerGesturesTest {
    @Test
    fun goesThroughChapters() {
        val chapters = listOf(Chapter("a", 0), Chapter("b", 60_000), Chapter("c", 120_000))
        fun title(position: Long, forward: Boolean) = chapters.from(position, forward)?.title
        assertEquals("b", title(0, forward = true))
        assertEquals("c", title(60_000, forward = true))
        assertNull(title(130_000, forward = true))
        assertEquals("the beginning of the same one", "b", title(70_000, forward = false))
        assertEquals("the one before if it has just begun", "a", title(61_000, forward = false))
        assertEquals("a", title(1_000, forward = false))
        assertNull(emptyList<Chapter>().from(0, forward = false))
    }

    @Test
    fun seeksFinerHigherAboveTheBar() {
        assertEquals(1f, seekPrecision(0f), 0f)
        assertEquals("below it as well", 1f, seekPrecision(-100f), 0f)
        assertEquals(0.5f, seekPrecision(72f), 0.01f)
        assertEquals(0.05f, seekPrecision(5_000f), 0f)
    }

    @Test
    fun zoomsAroundTheFingersWithinThePicture() {
        // A wide phone with a black bar 200 wide on each side.
        val zoom = PictureZoom().apply { fit(Size(2000f, 900f), 16f / 9) }
        assertEquals(1.25f, zoom.fillingScale, 0.001f)
        zoom.change(Offset(1000f, 450f), Offset.Zero, 1.2f)
        zoom.settle()
        assertTrue("close to the whole screen", zoom.isFilling)
        assertEquals(Offset.Zero, zoom.offset)

        zoom.change(Offset(1500f, 450f), Offset.Zero, 2f)
        assertEquals("the point under the fingers stays", 500f, 500f * zoom.scale / 1.25f + zoom.offset.x, 0.5f)
        zoom.change(Offset(1000f, 450f), Offset(99_999f, 99_999f), 1f)
        assertEquals("no further than its edge", (1600 * zoom.scale - 2000) / 2, zoom.offset.x, 0.5f)

        zoom.change(Offset(1000f, 450f), Offset.Zero, 0.01f)
        zoom.settle()
        assertFalse(zoom.isZoomed)
        assertEquals(Offset.Zero, zoom.offset)
    }
}
