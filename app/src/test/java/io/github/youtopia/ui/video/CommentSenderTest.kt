package io.github.youtopia.ui.video

import io.github.youtopia.data.Comment
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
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
    private val sender = CommentSender(CoroutineScope(Dispatchers.Unconfined)) { videoId, changed, text ->
        asked += listOfNotNull(videoId, changed?.id, text).joinToString(" ")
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
        sender.send("v", "b", old) { taken += it.text }
        assertEquals(listOf("v 1 b"), asked)
        answer.complete(old.copy(text = "b"))
        assertEquals(listOf("b"), taken)
        assertEquals("1", sender.state.value?.changed?.id)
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
