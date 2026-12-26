package io.github.youtopia.data

import android.app.Application
import com.liskovsoft.sharedutils.okhttp.OkHttpManager
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CommentCountsTest {
    private val counts = CommentCounts()

    private fun read(answer: String) = counts.read(Buffer().writeUtf8(answer))

    /** The panels as YouTube answers a TV, without what isn't read. */
    private fun answer(videoId: String, info: String?) = """{"responseContext":{"a":[1,null,{"b":true}]},"contents":{},
        "currentVideoEndpoint":{"clickTrackingParams":"x","watchEndpoint":{"videoId":"$videoId","ustreamerConfig":"y"}},
        "engagementPanels":[{"other":{}},
        {"engagementPanelSectionListRenderer":{"header":{"engagementPanelTitleHeaderRenderer":{"title":{"runs":[{"text":"Комментарии"}]}
        ${info?.let { ""","contextualInfo":$it""" }.orEmpty()}}},"panelIdentifier":"comment-item-section","content":{}}},
        {"engagementPanelSectionListRenderer":{"header":{"engagementPanelTitleHeaderRenderer":{"contextualInfo":{"simpleText":"7"}}}}}],
        "frameworkUpdates":{}}"""

    @Test
    fun countIsReadAsYouTubePutsIt() {
        read(answer("a", """{"runs":[{"text":"10\u00a0"},{"text":"млн"}]}"""))
        read(answer("b", """{"simpleText":"35"}"""))
        assertEquals("10\u00a0млн", counts.of("a"))
        assertEquals("35", counts.of("b"))
    }

    @Test
    fun noneAndUnknownAreNotShown() {
        read(answer("a", """{"simpleText":"0"}"""))
        read(answer("b", null))
        assertNull(counts.of("a"))
        assertNull(counts.of("b"))
        assertNull(counts.of("c"))
    }

    @Test
    fun anythingElseIsLeftAlone() {
        listOf("", "<html>", "[]", """{"currentVideoEndpoint":null,"engagementPanels":{"a":1}}""", """{"engagementPanels":[""").forEach(::read)
        assertNull(counts.of("a"))
    }

    @Test
    fun getsTheAnswerFirstOfAll() {
        counts.listenToCore()
        assertSame(counts, OkHttpManager.instance().client.interceptors().first())
    }
}
