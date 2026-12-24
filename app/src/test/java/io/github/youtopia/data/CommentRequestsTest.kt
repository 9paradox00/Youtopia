package io.github.youtopia.data

import android.app.Application
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CommentRequestsTest {
    @Before
    fun setUp() {
        GlobalPreferences.instance(RuntimeEnvironment.getApplication())
    }

    @Test
    fun asksWithTheVideoAndTheTextAsItIs() {
        val text = "Он сказал \"да\" на 100% \\ и\nушёл 🙂"
        val body = JSONObject(CommentRequests.body("Gp3BRbNSLEA", text))
        assertEquals(text, body.getString("commentText"))
        // The same as in the pull request.
        assertEquals("EgtHcDNCUmJOU0xFQSoAUAc%3D", body.getString("createCommentParams"))
    }

    @Test
    fun takenCommentIsAsYouTubeShowsIt() {
        val comment = CommentRequests.comment(
            """{"contents":{"commentThreadRenderer":{}},"actions":[{"a":1},{"listMutationCommand":{"operations":[{"contents":[{
                "commentThreadRenderer":{"comment":{"commentRenderer":{"commentId":"Ugx","authorText":{"simpleText":"@me"},
                "authorThumbnail":{"thumbnails":[{"url":"https://small"},{"url":"https://big"}]},
                "publishedTimeText":{"runs":[{"text":"0 seconds"},{"text":" ago"}]}}}}}]}]}}],
                "actionResult":{"status":"STATUS_SUCCEEDED"}}""",
            "Hi",
        )
        assertEquals(Comment("Ugx", "Hi", "@me", "https://big", "0 seconds ago", null, null, null), comment)
    }

    @Test
    fun takenWithoutDetailsIsStillTaken() {
        assertEquals("Hi", CommentRequests.comment("{}", "Hi").text)
    }

    @Test
    fun refusalIsToldWithItsReason() {
        assertEquals("Slow down", refusal("""{"actionResult":{"status":"STATUS_FAILED","feedbackText":{"runs":[{"text":"Slow down"}]}}}"""))
        assertEquals(null, refusal("""{"actionResult":{"status":"STATUS_FAILED"}}"""))
        assertEquals(null, refusal("<html>"))
    }

    private fun refusal(answer: String) = assertThrows(Refused::class.java) { CommentRequests.comment(answer, "Hi") }.reason
}
