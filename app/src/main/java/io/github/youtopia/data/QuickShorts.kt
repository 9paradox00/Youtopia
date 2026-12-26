package io.github.youtopia.data

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * [ShortRequests] on behalf of the same visitor each time: to get to know a new one takes one more request, and the
 * first Short is what's waited for.
 */
class QuickShorts(private val kept: SharedPreferences) {
    @Volatile
    private var isRenewed = false

    /** Null if it can't be had like this. */
    suspend fun find(videoId: String): FoundShort? = withContext(Dispatchers.IO) {
        val visitor = visitor()
        var answer = ShortRequests.player(videoId, visitor)
        // Either it's not for everybody, or YouTube doesn't believe the visitor any more.
        if (answer.asksToSignIn && !isRenewed) {
            isRenewed = true
            val other = newVisitor()
            if (other != visitor) answer = ShortRequests.player(videoId, other)
        }
        ShortStreams.read(answer)
    }

    /** @param token see [ShortRequests.page] */
    internal suspend fun page(token: String?): ShortsPage = withContext(Dispatchers.IO) {
        var page = ShortRequests.page(token, visitor())
        if (page.entries.isEmpty() && token != null) page = ShortRequests.page(null, visitor())
        ShortsPage(page.entries.map { ShortsPage.Entry(it.id, it.pictureUrl, it.params) }, page.next)
    }

    private fun visitor(): String? = kept.getString(VISITOR, null) ?: newVisitor()

    private fun newVisitor(): String? = ShortRequests.newVisitor()?.also { kept.edit { putString(VISITOR, it) } }

    private val JSONObject.asksToSignIn get() = optJSONObject("playabilityStatus")?.optString("status") == "LOGIN_REQUIRED"

    private companion object {
        const val VISITOR = "visitor"
    }
}
