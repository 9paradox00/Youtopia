package io.github.smarttubemobile.ui.common

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class WindowRoomTest {
    @Test
    fun layoutsOfUsualWindows() {
        assertEquals("small phone", "", layout(360, 640))
        assertEquals("phone", "", layout(405, 880))
        assertEquals("phone sideways", "wide, low, video alone", layout(880, 405))
        assertEquals("phone in split screen", "low", layout(405, 420))
        assertEquals("unfolded phone", "wide", layout(852, 883))
        assertEquals("tablet", "wide", layout(800, 1280))
        assertEquals("tablet sideways", "wide, two panes", layout(1280, 800))
        assertEquals("tablet sideways in split screen", "wide", layout(640, 800))
        assertEquals("tablet split top and bottom", "wide", layout(800, 640))
        assertEquals("small tablet sideways", "wide, two panes", layout(960, 600))
    }

    private fun layout(width: Int, height: Int): String = WindowRoom(width.dp, height.dp).run {
        listOfNotNull(
            "wide".takeIf { isWide },
            "low".takeIf { isLow },
            "video alone".takeIf { isForVideoAlone },
            "two panes".takeIf { hasTwoPanes },
        ).joinToString()
    }
}
