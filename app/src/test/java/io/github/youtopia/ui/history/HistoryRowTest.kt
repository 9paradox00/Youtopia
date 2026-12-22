package io.github.youtopia.ui.history

import io.github.youtopia.data.Video
import io.github.youtopia.ui.feed.FeedSection
import io.github.youtopia.ui.feed.FeedState
import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryRowTest {
    private fun shown(vararg videos: Video) = FeedState(listOf(FeedSection(videos.toList()))).lastWatched().map { it.id }

    @Test
    fun `Shorts are left out unless there's nothing else`() {
        val short = Video("short", "", isShorts = true)
        assertEquals(listOf("a", "b"), shown(Video("a", ""), short, Video("b", "")))
        assertEquals(listOf("short"), shown(short))
        assertEquals(emptyList<String>(), FeedState().lastWatched().map { it.id })
    }
}
