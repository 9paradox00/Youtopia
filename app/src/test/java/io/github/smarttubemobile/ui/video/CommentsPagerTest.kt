package io.github.smarttubemobile.ui.video

import io.github.smarttubemobile.data.Comment
import io.github.smarttubemobile.data.CommentPage
import io.github.smarttubemobile.ui.feed.FeedStatus
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class CommentsPagerTest {
    private fun page(ids: String, next: String?) =
        CommentPage(ids.map { Comment("$it", "text", null, null, null, null, null, null) }, next)

    private fun CommentsPager.ids() = state.value.comments.joinToString("") { it.id }

    @Test
    fun loadsPagesToTheEndAndRepeatsWhatFailed() {
        var isOffline = false
        val pages = mapOf("1" to page("abc", "2"), "2" to page("cd", "3"), "3" to page("", "4"))
        val pager = CommentsPager(CoroutineScope(Dispatchers.Unconfined), "1") {
            if (isOffline) throw IOException() else pages.getValue(it)
        }
        assertEquals(FeedStatus.Idle, pager.state.value.status)

        pager.loadMore()
        assertEquals("abc", pager.ids())
        assertEquals(FeedStatus.HasMore, pager.state.value.status)

        isOffline = true
        pager.loadMore()
        assertTrue((pager.state.value.status as FeedStatus.Failed).isMore)
        assertEquals("abc", pager.ids())

        isOffline = false
        pager.loadMore()
        assertEquals("none of them twice", "abcd", pager.ids())

        pager.loadMore()
        assertEquals("an empty page is the last one", FeedStatus.End, pager.state.value.status)
        pager.loadMore()
        assertEquals("abcd", pager.ids())
    }
}
