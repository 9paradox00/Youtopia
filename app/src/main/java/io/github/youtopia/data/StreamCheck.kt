package io.github.youtopia.data

import android.util.Log
import androidx.core.net.toUri
import java.io.IOException
import java.net.HttpURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

/**
 * Whether YouTube really gives a stream away. To those it doesn't believe it gives the first minute and refuses the rest,
 * so what's asked for is the last byte.
 */
class StreamCheck(private val open: (url: String) -> HttpURLConnection) {
    /** False as well if there's no telling: then it's up to the player. */
    suspend fun isRefused(url: String): Boolean {
        val last = (url.toUri().getQueryParameter("clen")?.toLongOrNull() ?: return false) - 1
        return try {
            runInterruptible(Dispatchers.IO) {
                val connection = open(url)
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                connection.setRequestProperty("Range", "bytes=$last-$last")
                val status = connection.responseCode
                // Read to its end, the connection is left for the player.
                (if (status < 400) connection.inputStream else connection.errorStream)?.use { it.readBytes() }
                status in REFUSALS
            }
        } catch (e: IOException) {
            Log.w("Streams", "No telling whether it's given: ${e.safeDescription}")
            false
        }
    }

    private companion object {
        const val TIMEOUT_MS = 2_000
        val REFUSALS = setOf(HttpURLConnection.HTTP_FORBIDDEN, HttpURLConnection.HTTP_NOT_FOUND, HttpURLConnection.HTTP_GONE)
    }
}
