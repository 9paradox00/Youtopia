package io.github.youtopia.ui.glass

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassCoverTest {
    private val picture = Rect(0f, 100f, 1000f, 660f)

    @Test
    fun glassOverThePictureCoversIt() {
        val cover = GlassCover()
        cover.placePicture(picture)
        cover.placeGlass("button", Rect(450f, 330f, 550f, 430f))
        assertTrue(cover.isCovered)
        cover.placeGlass("button", null)
        assertFalse(cover.isCovered)
    }

    @Test
    fun glassBesideThePictureDoesNot() {
        val cover = GlassCover()
        cover.placePicture(picture)
        // Right under it, touching its edge.
        cover.placeGlass("card", Rect(0f, 660f, 1000f, 900f))
        // Shrunk to nothing on its way out.
        cover.placeGlass("sheet", Rect(500f, 400f, 500f, 400f))
        assertFalse(cover.isCovered)
    }

    @Test
    fun glassStaysAsThePictureMoves() {
        val cover = GlassCover()
        cover.placeGlass("bar", Rect(0f, 2400f, 1000f, 2600f))
        assertFalse(cover.isCovered)
        // The small window over the bar at the bottom.
        cover.placePicture(Rect(500f, 2300f, 1000f, 2580f))
        assertTrue(cover.isCovered)
    }
}
