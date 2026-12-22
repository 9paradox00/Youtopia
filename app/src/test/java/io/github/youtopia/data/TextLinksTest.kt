package io.github.youtopia.data

import io.github.youtopia.data.TextLink.Target
import org.junit.Assert.assertEquals
import org.junit.Test

class TextLinksTest {
    private fun links(text: String, durationMs: Long? = 5 * HOUR) =
        TextLink.findAll(text, durationMs).map { text.substring(it.range) to it.target }

    private fun times(text: String, durationMs: Long? = 5 * HOUR) = links(text, durationMs).map { (shown, target) ->
        shown to (target as Target.Time).ms / 1000
    }

    @Test
    fun timesLeadToTheirPlaces() {
        assertEquals(
            listOf("0:00" to 0L, "1:45" to 105L, "1:03:10" to 3790L),
            times("⌨️ (0:00\u200B) Introduction\n1:45 – PyCharm\n[1:03:10]Lists"),
        )
        assertEquals(listOf("9:45" to 585L, "12:20" to 740L), times("9:45 DBMS;12:20"))
        assertEquals("a sentence ends", listOf("2:39" to 159L), times("Look at 2:39."))
    }

    @Test
    fun whatOnlyLooksLikeATimeIsLeft() {
        assertEquals(emptyList<Any>(), links("at 15,642:38:20, 1:2, 3:75, 12:34:56:78, 9:30pm, 9:30 a.m., 1:99:00"))
        assertEquals("the video is shorter", listOf("1:59" to 119L), times("1:59 2:00 2:01", durationMs = 120_000))
        assertEquals("not known yet, or on now", emptyList<Any>(), links("1:59", durationMs = null))
    }

    @Test
    fun addressesAreTakenWithoutWhatFollows() {
        assertEquals(
            listOf(
                "https://www.withmelt.com/" to Target.Web("https://www.withmelt.com/"),
                "www.example.org/a" to Target.Web("https://www.example.org/a"),
                "https://en.wikipedia.org/wiki/Python_(language)" to Target.Web("https://en.wikipedia.org/wiki/Python_(language)"),
                "http://сайт.рф/путь" to Target.Web("http://сайт.рф/путь"),
            ),
            links(
                "(dubbed via Melt - https://www.withmelt.com/), www.example.org/a. " +
                    "https://en.wikipedia.org/wiki/Python_(language)! «http://сайт.рф/путь»",
            ),
        )
        assertEquals("a time in an address", 1, links("https://example.org/12:30").size)
    }

    @Test
    fun youTubesAddressesAreOpenedHere() {
        assertEquals(
            listOf(
                Target.YouTube(YouTubeLink.ToVideo("KJgsSFOSQv0", startMs = 90_000)),
                Target.YouTube(YouTubeLink.ToChannel("UCvmINlrza7JHB1zkIOuXEbw")),
                Target.Web("https://www.youtube.com/redirect?q=x"),
            ),
            links(
                "💻C: https://youtu.be/KJgsSFOSQv0?t=90 https://www.youtube.com/channel/UCvmINlrza7JHB1zkIOuXEbw\n" +
                    "https://www.youtube.com/redirect?q=x",
            ).map { it.second },
        )
    }

    private companion object {
        const val HOUR = 3_600_000L
    }
}
