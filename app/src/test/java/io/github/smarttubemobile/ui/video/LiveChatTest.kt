package io.github.smarttubemobile.ui.video

import io.github.smarttubemobile.data.ChatMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LiveChatTest {
    private val isOnline = MutableStateFlow(true)
    private var arriving = Channel<ChatMessage>(Channel.UNLIMITED)
    private var connections = 0

    private fun arrive(ids: IntRange) = ids.forEach { arriving.trySend(ChatMessage("$it", "@a", null, "text $it")) }

    private fun receive() = flow {
        connections++
        for (message in arriving) emit(message)
    }

    @Test
    fun showsRecentAtOnceAndNewBitByBit() = runTest(UnconfinedTestDispatcher()) {
        val chat = LiveChat(backgroundScope, isOnline, ::receive)
        assertEquals(0, connections)
        backgroundScope.launch { chat.messages.collect {} }
        arrive(1..70)
        advanceTimeBy(300)
        assertEquals(70, chat.messages.value.size)
        arrive(71..76)
        advanceTimeBy(300)
        assertTrue(chat.messages.value.size in 71..73)
        advanceTimeBy(2_000)
        assertEquals((1..76).map { "$it" }, chat.messages.value.map { it.id })
        // However many come, they don't pile up.
        arrive(77..676)
        advanceTimeBy(15_000)
        assertEquals("676", chat.messages.value.last().id)
        assertEquals(300, chat.messages.value.size)
    }

    @Test
    fun receivesOnlyOnlineAndOnlyForSomebody() = runTest(UnconfinedTestDispatcher()) {
        val chat = LiveChat(backgroundScope, isOnline, ::receive)
        val looking = backgroundScope.launch { chat.messages.collect {} }
        arrive(1..5)
        advanceTimeBy(1_000)
        isOnline.value = false
        arrive(4..8)
        advanceTimeBy(60_000)
        assertEquals(5, chat.messages.value.size)
        assertEquals(1, connections)
        isOnline.value = true
        advanceTimeBy(1_000)
        // The recent ones come again, and are there once.
        assertEquals((1..8).map { "$it" }, chat.messages.value.map { it.id })
        assertEquals(2, connections)
        looking.cancel()
        advanceTimeBy(10_000)
        arrive(9..9)
        advanceTimeBy(10_000)
        assertEquals("8", chat.messages.value.last().id)
    }
}
