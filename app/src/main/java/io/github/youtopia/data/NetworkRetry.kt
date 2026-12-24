package io.github.youtopia.data

import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/**
 * When to try again what the network has let down: each time it's back. A weak one may let nothing through while the
 * system takes it for a working one, so a few tries are made then too, further and further apart.
 */
class NetworkRetry(private val isOnline: Flow<Boolean>) {
    private var tries = 0

    /** It has worked: the next failure is another one. */
    fun reset() {
        tries = 0
    }

    /** Returns when it's time. */
    suspend fun await() {
        if (tries < PAUSES.size) {
            // The system doesn't notice at once that the network is gone.
            delay(PAUSES[tries++])
            if (isOnline.first()) return
        } else {
            isOnline.first { !it }
        }
        isOnline.first { it }
        tries = 0
    }

    private companion object {
        val PAUSES = listOf(2, 5, 10, 20, 30).map { it.seconds }
    }
}

/**
 * Tries until the network lets it through. Any other failure is thrown.
 *
 * @param onOffline the first time it doesn't
 */
suspend fun <T> retryingNetwork(isOnline: Flow<Boolean>, onOffline: suspend () -> Unit = {}, block: suspend () -> T): T {
    val retry = NetworkRetry(isOnline)
    var isFirst = true
    while (true) {
        try {
            return block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e.toAppError() != AppError.Network) throw e
        }
        if (isFirst) onOffline()
        isFirst = false
        retry.await()
    }
}
