package io.github.youtopia.ui.video

import io.github.youtopia.data.Comment
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class CommentSenderTest {
    private var answer = CompletableDeferred<Comment>()
    private val asked = mutableListOf<String>()
    private val taken = mutableListOf<String>()
    private val sender = CommentSender(CoroutineScope(Dispatchers.Unconfined)) { videoId, writing, text ->
        asked += listOfNotNull(videoId, (writing as? Writing.Change)?.comment?.id, text).joinToString(" ")
        answer.await()
    }

    private fun send(text: String) = sender.send("v", text) { taken += it.id }

    @Test
    fun sendsOnceHoweverManyTimesItsPressed() {
        send("a")
        send("a")
        sender.forget()
        assertTrue("goes on though the sheet is closed", sender.state.value is Sending.Going)
        assertEquals(listOf("v a"), asked)

        answer.complete(Comment("1", "a", null, null, null, null, null, null))
        assertEquals(listOf("1"), taken)
        assertTrue(sender.state.value is Sending.Sent)
        sender.forget()
        assertNull(sender.state.value)
    }

    @Test
    fun aChangeIsToldApartFromANewOne() {
        val old = Comment("1", "a", null, null, null, null, null, null)
        sender.send("v", "b", Writing.Change(old)) { taken += it.text }
        assertEquals(listOf("v 1 b"), asked)
        answer.complete(old.copy(text = "b"))
        assertEquals(listOf("b"), taken)
        val sent = sender.state.value as Sending.Sent
        assertEquals("b", sent.comment.text)
        assertTrue(Writing.Change(old.copy(likes = "1")).isAs(sent.writing))
        assertFalse(Writing.New.isAs(sent.writing))
        assertFalse(Writing.Reply(old, old).isAs(sent.writing))
    }

    @Test
    fun replyToAnotherReplyBeginsWithTheName() {
        fun comment(id: String, author: String?) = Comment(id, "a", author, null, null, null, null, null)
        val parent = comment("1", "@one")
        assertEquals("", Writing.Reply(parent, parent).start)
        assertEquals("@two ", Writing.Reply(parent, comment("1.2", "@two")).start)
        assertEquals("not a name YouTube would link", "", Writing.Reply(parent, comment("1.2", "Two")).start)
        assertEquals("", Writing.Reply(parent, comment("1.2", null)).start)
    }

    @Test
    fun aFailureIsToldAndMayBeTriedAgain() {
        send("a")
        answer.completeExceptionally(IOException())
        assertTrue((sender.state.value as Sending.Failed).cause is IOException)
        assertEquals(emptyList<String>(), taken)

        answer = CompletableDeferred()
        send("a")
        assertTrue(sender.state.value is Sending.Going)
        assertEquals(2, asked.size)
    }
}
