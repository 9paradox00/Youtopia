package io.github.youtopia.data

import android.app.Application
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import java.net.URLDecoder
import okio.ByteString.Companion.decodeBase64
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
        val body = JSONObject(CommentRequests.createBody("Gp3BRbNSLEA", text))
        assertEquals(text, body.getString("commentText"))
        // The same as in the pull request.
        assertEquals("EgtHcDNCUmJOU0xFQSoAUAc%3D", body.getString("createCommentParams"))
    }

    @Test
    fun changingAndDeletingNameTheCommentAndTheVideo() {
        val change = JSONObject(CommentRequests.updateBody("Gp3BRbNSLEA", "Ugx", "New \"text\""))
        assertEquals("New \"text\"", change.getString("commentText"))
        assertEquals("0a03556778" + "220b" + VIDEO, bytes(change.getString("updateCommentParams")))
        val delete = JSONObject(CommentRequests.deleteBody("Gp3BRbNSLEA", "Ugx")).getJSONArray("actions")
        assertEquals(1, delete.length())
        assertEquals("0806" + "1002" + "1a03556778" + "2a0b" + VIDEO, bytes(delete.getString(0)))
        val long = JSONObject(CommentRequests.deleteBody("Gp3BRbNSLEA", "a".repeat(200))).getJSONArray("actions").getString(0)
        assertEquals("the length takes two bytes", "08061002" + "1ac801" + "61", bytes(long).take(16))
    }

    @Test
    fun replyNamesTheVideoAndTheCommentItBelongsTo() {
        val reply = JSONObject(CommentRequests.replyBody("Gp3BRbNSLEA", "Ugx", "@me \"hi\""))
        assertEquals("@me \"hi\"", reply.getString("commentText"))
        assertEquals("120b" + VIDEO + "2203556778" + "2a020800" + "5007", bytes(reply.getString("createReplyParams")))
    }

    @Test
    fun changedReplyIsNamedAsYouTubeDoes() {
        val change = JSONObject(CommentRequests.updateReplyBody("Gp3BRbNSLEA", "Ugx.9y", "New \"text\""))
        assertEquals("New \"text\"", change.getString("replyText"))
        assertEquals("0a065567782e3979" + "220b" + VIDEO + "2a020800" + "4000" + "920100", bytes(change.getString("updateReplyParams")))
        val told = CommentRequests.comment(
            """{"contents":{"commentRenderer":{"commentId":"Ugx.9y","publishedTimeText":{"simpleText":"now (edited)"}}},
                "actions":[{"openPopupAction":{}}],"actionResult":{"status":"STATUS_SUCCEEDED"}}""",
            "New",
        )
        assertEquals("Ugx.9y", told.id)
        assertEquals("now (edited)", told.date)
    }

    @Test
    fun replyIsntTakenForTheCommentItBelongsTo() {
        fun told(id: String) = CommentRequests.replyTo("Ugx", Comment(id, "Hi", "@me", null, null, null, null, null))
        assertEquals("Ugx.9y", told("Ugx.9y").id)
        assertEquals("Hi", told("Ugx").text)
        assertEquals(false, told("Ugx").isKnown)
        assertEquals(false, told("Ugxy.9y").isKnown)
    }

    private fun bytes(params: String) = URLDecoder.decode(params, "UTF-8").decodeBase64()!!.hex()

    @Test
    fun deletionIsDoneUnlessYouTubeSaysOtherwise() {
        fun check(answer: String) = CommentRequests.checkDone(JSONObject(answer))
        check("""{"actions":[{"removeCommentAction":{"commentId":"Ugx","actionResult":{"status":"STATUS_SUCCEEDED"}}}]}""")
        check("{}")
        val refusal = assertThrows(Refused::class.java) {
            check("""{"actions":[{"removeCommentAction":{"actionResult":{"status":"STATUS_FAILED","feedbackText":{"simpleText":"No"}}}}]}""")
        }
        assertEquals("No", refusal.reason)
    }

    @Test
    fun onlyWhatIsWholeCanBeChanged() {
        fun comment(id: String, text: String) = Comment(id, text, null, null, null, null, null, null)
        assertEquals(true, comment("Ugx", "See https://youtu.be/abc... no, 1:20").isChangeable.not())
        assertEquals(true, comment("Ugx", "Well... https://youtu.be/abc").isChangeable)
        assertEquals("a reply", true, comment("Ugx.9y", "Hi").isChangeable)
    }

    @Test
    fun takenCommentIsAsYouTubeShowsIt() {
        val comment = CommentRequests.comment(
            """{"contents":{"commentThreadRenderer":{}},"actions":[{"commentRenderer":{"trackingParams":"x"}},{"listMutationCommand":{"operations":[{"contents":[{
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

    private companion object {
        /** "Gp3BRbNSLEA" */
        const val VIDEO = "4770334252624e534c4541"
    }

    private fun refusal(answer: String) = assertThrows(Refused::class.java) { CommentRequests.comment(answer, "Hi") }.reason
}
