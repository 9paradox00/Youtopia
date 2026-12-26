package io.github.youtopia.downloads

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileExportsTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun `a taken name gets a number`() {
        assertEquals("One. Two.mp4", freeName(folder.root, "One. Two.mp4").name)
        folder.newFile("One. Two.mp4")
        assertEquals("One. Two (2).mp4", freeName(folder.root, "One. Two.mp4").name)
        folder.newFile("One. Two (2).mp4")
        assertEquals("One. Two (3).mp4", freeName(folder.root, "One. Two.mp4").name)
    }
}
