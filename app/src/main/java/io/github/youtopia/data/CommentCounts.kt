package io.github.youtopia.data

import android.util.JsonReader
import android.util.JsonToken
import android.util.Log
import android.util.LruCache
import java.io.IOException
import okhttp3.Interceptor
import okhttp3.Response
import okio.Buffer

/**
 * How many comments videos have. YouTube tells it along with everything else about a video, but the core passes it over,
 * so it's read from the same answer, on its way to the core: nothing more is asked for.
 */
class CommentCounts : Interceptor {
    private val counts = LruCache<String, String>(MAX_COUNTS)

    /** Like "1.5K", as YouTube puts it, null for none or if it isn't known. */
    fun of(videoId: String): String? = counts[videoId]

    /** To be called before the core's first request. If its client is out of reach, there are just no counts. */
    fun listenToCore() {
        // The first one gets the answer unpacked.
        RememberedDns.changeClient { client -> client.apply { interceptors().add(0, this@CommentCounts) } }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (!response.isSuccessful || !chain.request().url().encodedPath().endsWith("/youtubei/v1/next")) return response
        val source = response.body()?.source() ?: return response
        // It stays there for the core, and the copy shares its memory.
        source.request(Long.MAX_VALUE)
        read(source.buffer().clone())
        return response
    }

    internal fun read(answer: Buffer) {
        var videoId: String? = null
        var count: String? = null
        try {
            JsonReader(answer.inputStream().reader()).use { json ->
                json.fields { name ->
                    when (name) {
                        "currentVideoEndpoint" -> videoId = json.at("watchEndpoint", "videoId") { text() }
                        "engagementPanels" -> json.items { json.panelCount()?.let { count = it } }
                        else -> json.skipValue()
                    }
                }
            }
        } catch (e: IOException) {
            Log.w(TAG, "Unreadable: ${e.javaClass.simpleName}")
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Unlike before: ${e.javaClass.simpleName}")
        }
        val id = videoId ?: return
        val known = count?.takeIf { it.isNotBlank() && it != "0" }
        if (known != null) counts.put(id, known) else counts.remove(id)
    }

    /** Null if the panel isn't the one with comments. */
    private fun JsonReader.panelCount(): String? {
        var isForComments = false
        var count: String? = null
        at("engagementPanelSectionListRenderer") {
            fields { name ->
                when (name) {
                    "panelIdentifier" -> isForComments = text() == "comment-item-section"
                    "header" -> count = at("engagementPanelTitleHeaderRenderer", "contextualInfo") { runs() }
                    else -> skipValue()
                }
            }
        }
        return count.takeIf { isForComments }
    }

    /** What YouTube writes as one string or in parts. */
    private fun JsonReader.runs(): String {
        val text = StringBuilder()
        fields { name ->
            when (name) {
                "simpleText" -> text.append(text().orEmpty())
                "runs" -> items { text.append(at("text") { text() }.orEmpty()) }
                else -> skipValue()
            }
        }
        return text.toString()
    }

    private fun JsonReader.text(): String? = if (peek() == JsonToken.STRING) nextString() else null.also { skipValue() }

    /** Reads what's deeper, by the names on the way there. Null if there's nothing. */
    private fun <T> JsonReader.at(vararg path: String, read: JsonReader.() -> T): T? {
        if (path.isEmpty()) return read()
        var found: T? = null
        val rest = path.copyOfRange(1, path.size)
        fields { if (it == path.first()) found = at(*rest, read = read) else skipValue() }
        return found
    }

    private inline fun JsonReader.fields(read: (String) -> Unit) {
        if (peek() != JsonToken.BEGIN_OBJECT) return skipValue()
        beginObject()
        while (hasNext()) read(nextName())
        endObject()
    }

    private inline fun JsonReader.items(read: () -> Unit) {
        if (peek() != JsonToken.BEGIN_ARRAY) return skipValue()
        beginArray()
        while (hasNext()) read()
        endArray()
    }

    private companion object {
        const val TAG = "CommentCounts"
        const val MAX_COUNTS = 200
    }
}
