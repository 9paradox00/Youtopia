package io.github.smarttubemobile.ui.video

import android.util.Log
import io.github.smarttubemobile.data.ChatMessage
import io.github.smarttubemobile.data.safeDescription
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The chat of a live stream. To be used on the main thread, [scope] included.
 *
 * @param isOnline without a connection the core would ask for messages over and over, without a pause
 * @param receive begins with the recent messages, never ends by itself
 */
class LiveChat(scope: CoroutineScope, private val isOnline: Flow<Boolean>, private val receive: () -> Flow<ChatMessage>) {
    private var shown = emptyList<ChatMessage>()

    /** The last ones, the newest at the end. Received only while somebody looks. */
    val messages: StateFlow<List<ChatMessage>> = channelFlow {
        isOnline.collectLatest { if (it) show() }
    }.stateIn(scope, SharingStarted.WhileSubscribed(STAYS_MS), emptyList())

    private suspend fun ProducerScope<List<ChatMessage>>.show() = coroutineScope {
        val waiting = ArrayDeque<ChatMessage>()
        val arrived = Channel<Unit>(Channel.CONFLATED)
        launch {
            try {
                receive().collect {
                    waiting += it
                    arrived.send(Unit)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "No chat: ${e.safeDescription}")
            }
        }
        // The recent ones come first, all at once, and are shown so.
        arrived.receive()
        delay(GATHERING_MS.milliseconds)
        add(waiting)
        waiting.clear()
        // Then YouTube is asked every few seconds: what has come is shown bit by bit, as if it were just being written.
        for (signal in arrived) {
            while (waiting.isNotEmpty()) {
                add(List((waiting.size + STEPS - 1) / STEPS) { waiting.removeFirst() })
                delay(STEP_MS.milliseconds)
            }
        }
    }

    /** After a break the recent messages come again. */
    private suspend fun ProducerScope<List<ChatMessage>>.add(messages: List<ChatMessage>) {
        val known = shown.mapTo(HashSet()) { it.id }
        shown = (shown + messages.filter { known.add(it.id) }).takeLast(MAX_SHOWN)
        send(shown)
    }

    private companion object {
        const val TAG = "LiveChat"

        /** Turning the phone isn't leaving. */
        const val STAYS_MS = 5_000L
        const val GATHERING_MS = 200L
        const val STEP_MS = 250L
        const val STEPS = 12
        const val MAX_SHOWN = 300
    }
}
