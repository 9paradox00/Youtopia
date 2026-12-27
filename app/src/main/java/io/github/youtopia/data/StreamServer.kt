package io.github.youtopia.data

import android.util.Log
import androidx.core.net.toUri
import java.io.IOException
import java.net.HttpURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

/** Every video is on a server of its own, and to find it and agree on a key takes longer than the first piece of the video. */
class StreamServer(private val open: (url: String) -> HttpURLConnection) {
    /** Connects to the one the stream at this [address] is on. The connection is left for the player. */
    suspend fun connect(address: String) {
        val host = address.toUri().host ?: return
        try {
            runInterruptible(Dispatchers.IO) {
                // It's there for just that, and answers with nothing.
                val connection = open("https://$host/generate_204")
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                (if (connection.responseCode < 400) connection.inputStream else connection.errorStream)?.use { it.readBytes() }
            }
        } catch (e: IOException) {
            // The player will tell.
            Log.w("Streams", "Not connected ahead: ${e.safeDescription}")
        }
    }

    private companion object {
        const val TIMEOUT_MS = 5_000
    }
}
