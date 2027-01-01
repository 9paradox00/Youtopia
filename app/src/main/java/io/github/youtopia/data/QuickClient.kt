package io.github.youtopia.data

import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import java.io.IOException
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * [QuickRequests] on behalf of the same visitor each time: to get to know a new one takes one more request, and the
 * first video is what's waited for.
 *
 * @param canPlay whether surround sound of this type is of use here, see [SurroundSound]
 */
class QuickClient(private val kept: SharedPreferences, private val canPlay: (mimeType: String) -> Boolean) {
    @Volatile
    private var isRenewed = false

    /** Null if it can't be had like this. @param isWhole and [onAddress] see [QuickStreams] */
    suspend fun find(videoId: String, isWhole: Boolean, onAddress: (String) -> Unit): QuickVideo? = withContext(Dispatchers.IO) {
        val visitor = visitor()
        val hasSurround = async { isWhole && hasSurround(videoId, visitor) }
        var answer = QuickRequests.player(videoId, visitor)
        // Either it's not for everybody, or YouTube doesn't believe the visitor any more.
        if (answer.asksToSignIn && !isRenewed) {
            isRenewed = true
            val other = newVisitor()
            if (other != visitor) answer = QuickRequests.player(videoId, other)
        }
        QuickStreams.address(answer)?.let(onAddress)
        // It's only given to the core.
        read(answer, isWhole)?.takeUnless { hasSurround.await() }.also { hasSurround.cancel() }
    }

    private fun read(answer: JSONObject, isWhole: Boolean): QuickVideo? = try {
        QuickStreams.read(answer, isWhole)
    } catch (e: RuntimeException) {
        // Now and then the core trips over an answer it reads well the next time. The usual way would take a second longer.
        Log.w(TAG, "Read once more: ${e.safeDescription}")
        QuickStreams.read(answer, isWhole)
    }

    /** Asked at the same time as for the rest, so that it takes no longer. False if there's no telling. */
    private suspend fun hasSurround(videoId: String, visitor: String?): Boolean {
        if (SurroundSound.TYPES.none(canPlay)) return false
        return try {
            withTimeoutOrNull(SOUNDS_MS) { runInterruptible { QuickRequests.sounds(videoId, visitor) } }
                ?.let(SurroundSound::types).orEmpty().any(canPlay)
        } catch (e: IOException) {
            Log.w(TAG, "No telling whether there's surround sound: ${e.safeDescription}")
            false
        }
    }

    /** When the video was published, null if YouTube doesn't tell. */
    suspend fun publishedMs(videoId: String): Long? = withContext(Dispatchers.IO) {
        val date = QuickRequests.published(videoId, visitor()) ?: return@withContext null
        try {
            OffsetDateTime.parse(date).toInstant().toEpochMilli()
        } catch (e: DateTimeParseException) {
            Log.w(TAG, "Not a date: ${e.safeDescription}")
            null
        }
    }

    /** What the video is about, see [Categories]. */
    suspend fun category(videoId: String): String? = withContext(Dispatchers.IO) { QuickRequests.category(videoId, visitor())?.ifEmpty { null } }

    /** @param token see [QuickRequests.page] */
    internal suspend fun page(token: String?): ShortsPage = withContext(Dispatchers.IO) {
        var page = QuickRequests.page(token, visitor())
        if (page.entries.isEmpty() && token != null) page = QuickRequests.page(null, visitor())
        ShortsPage(page.entries.map { ShortsPage.Entry(it.id, it.pictureUrl, it.params) }, page.next)
    }

    /** Many may ask at once: one new visitor is enough for all. */
    @Synchronized
    private fun visitor(): String? = kept.getString(VISITOR, null) ?: newVisitor()

    private fun newVisitor(): String? = QuickRequests.newVisitor()?.also { kept.edit { putString(VISITOR, it) } }

    private val JSONObject.asksToSignIn get() = optJSONObject("playabilityStatus")?.optString("status") == "LOGIN_REQUIRED"

    private companion object {
        const val TAG = "Streams"
        const val VISITOR = "visitor"

        /** It takes a tenth of that. */
        const val SOUNDS_MS = 1_500L
    }
}
