package io.github.youtopia.ui.video

import io.github.youtopia.data.Comment
import io.github.youtopia.data.CommentPage
import io.github.youtopia.ui.feed.FeedStatus
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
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

    @Test
    fun aNewOneComesFirstAndStaysThere() {
        val answer = CompletableDeferred<CommentPage>()
        val pager = CommentsPager(CoroutineScope(Dispatchers.Unconfined), "1") { answer.await() }
        pager.loadMore()
        pager.add(Comment("n", "text", null, null, null, null, null, null))
        answer.complete(page("abn", null))
        assertEquals("nab", pager.ids())
        assertEquals(FeedStatus.End, pager.state.value.status)
    }

    @Test
    fun withNothingToLoadThereIsStillRoomForANewOne() {
        val pager = CommentsPager(CoroutineScope(Dispatchers.Unconfined), null) { error("Asked for $it") }
        assertEquals(FeedStatus.End, pager.state.value.status)
        pager.add(Comment("n", "text", null, null, null, null, null, null))
        pager.loadMore()
        assertEquals("n", pager.ids())
    }

    @Test
    fun aDeletedOneDoesntComeBackAndAChangedOneStaysInPlace() {
        val pages = mapOf("1" to page("abc", "2"), "2" to page("bd", null))
        val pager = CommentsPager(CoroutineScope(Dispatchers.Unconfined), "1") { pages.getValue(it) }
        pager.loadMore()
        val (first, second) = pager.state.value.comments
        pager.remove(second)
        pager.replace(first.copy(text = "new"))
        pager.replace(second.copy(text = "gone"))
        assertEquals("ac", pager.ids())
        assertEquals("new", pager.state.value.comments.first().text)
        pager.loadMore()
        assertEquals("acd", pager.ids())
    }
}
