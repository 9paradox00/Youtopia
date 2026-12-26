package io.github.youtopia.data

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * [QuickRequests] on behalf of the same visitor each time: to get to know a new one takes one more request, and the
 * first video is what's waited for.
 */
class QuickClient(private val kept: SharedPreferences) {
    @Volatile
    private var isRenewed = false

    /** Null if it can't be had like this. @param isWhole see [QuickStreams] */
    suspend fun find(videoId: String, isWhole: Boolean): QuickVideo? = withContext(Dispatchers.IO) {
        val visitor = visitor()
        var answer = QuickRequests.player(videoId, visitor)
        // Either it's not for everybody, or YouTube doesn't believe the visitor any more.
        if (answer.asksToSignIn && !isRenewed) {
            isRenewed = true
            val other = newVisitor()
            if (other != visitor) answer = QuickRequests.player(videoId, other)
        }
        QuickStreams.read(answer, isWhole)
    }

    /** @param token see [QuickRequests.page] */
    internal suspend fun page(token: String?): ShortsPage = withContext(Dispatchers.IO) {
        var page = QuickRequests.page(token, visitor())
        if (page.entries.isEmpty() && token != null) page = QuickRequests.page(null, visitor())
        ShortsPage(page.entries.map { ShortsPage.Entry(it.id, it.pictureUrl, it.params) }, page.next)
    }

    private fun visitor(): String? = kept.getString(VISITOR, null) ?: newVisitor()

    private fun newVisitor(): String? = QuickRequests.newVisitor()?.also { kept.edit { putString(VISITOR, it) } }

    private val JSONObject.asksToSignIn get() = optJSONObject("playabilityStatus")?.optString("status") == "LOGIN_REQUIRED"

    private companion object {
        const val VISITOR = "visitor"
    }
}
