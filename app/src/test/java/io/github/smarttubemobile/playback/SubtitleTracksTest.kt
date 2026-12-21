package io.github.smarttubemobile.playback

import android.app.Application
import androidx.media3.common.C
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.text.Cue
import io.github.smarttubemobile.data.SubtitleTrack
import io.github.smarttubemobile.data.Subtitles
import io.github.smarttubemobile.data.Subtitles.Kind
import io.github.smarttubemobile.downloads.KeptStreams
import io.github.smarttubemobile.downloads.parseManifest
import io.github.smarttubemobile.downloads.subtitlesToKeep
import io.github.smarttubemobile.ui.video.text
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SubtitleTracksTest {
    private val known = listOf(
        track("en", "English", Kind.Author, isOriginal = true),
        track("en", "English (auto-generated)", Kind.Automatic, isOriginal = true, more = "&kind=asr"),
        track("de", "German (auto-generated)", Kind.Dub, more = "&kind=asr&variant=x"),
        track("pt-BR", "Portuguese (Brazil)", Kind.Author),
        track("en", "Russian", Kind.Translated, more = "&kind=asr&tlang=ru", language = "ru"),
        track("en", "French", Kind.Translated, more = "&kind=asr&tlang=fr", language = "fr"),
    )
    private val xml = manifest(known.map { it.url })

    @Test
    fun playerLearnsWhatTheyAre() {
        val groups = parseManifest(xml.toByteArray()).withSubtitles(known).getPeriod(0).adaptationSets
            .filter { it.type == C.TRACK_TYPE_TEXT }
            .map { Tracks.Group(TrackGroup(it.representations[0].format), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(false)) }

        assertEquals(known.map { it.subtitles.copy(language = it.subtitles.language.lowercase()) }, Tracks(groups).subtitles().map { it.first })
    }

    @Test
    fun whatWouldBeShownIsKeptAlongWithTheVideosOwn() {
        val manifest = parseManifest(xml.toByteArray())
        val kept = manifest.subtitlesToKeep(known, listOf("ru"))
        assertEquals(listOf("ru", "en", "en", "pt-BR"), kept.map { it.first.subtitles.language })

        val streams = KeptStreams(xml, kept.map { (_, track) -> listOf(0, track.key.groupIndex, track.key.streamIndex) }, subtitles = kept.map { it.first })
        val labels = streams.dashManifest()!!.getPeriod(0).adaptationSets.map { it.representations.single().format.label }
        assertEquals(setOf("Russian", "English", "English (auto-generated)", "Portuguese (Brazil)"), labels.toSet())
        assertEquals(4, labels.size)
    }

    @Test
    fun emptyLinesAndRepeatedTextAreLeftOut() {
        fun cue(text: String) = Cue.Builder().setText(text).build()
        assertEquals("one\ntwo\nthree", listOf(cue(" \none "), cue("two\nthree\n ")).text())
        assertEquals("", listOf(cue(" \n ")).text())
        assertEquals("one\none", listOf(cue("one\none"), cue("one\none ")).text())
    }

    private fun track(of: String, name: String, kind: Kind, isOriginal: Boolean = false, more: String = "", language: String = of) =
        SubtitleTrack("https://www.youtube.com/api/timedtext?v=id&sparams=ip%2Cv&lang=$of&fmt=vtt$more", Subtitles(language, name, kind, isOriginal))

    /** The way the core does it. */
    private fun manifest(urls: List<String>) = """
        <MPD xmlns="urn:mpeg:DASH:schema:MPD:2011" type="static" mediaPresentationDuration="PT60S"><Period duration="PT60S">
          ${urls.joinToString("\n") {
              """<AdaptationSet mimeType="text/vtt" lang="Some Name*"><Role schemeIdUri="urn:mpeg:DASH:role:2011" value="subtitle"/>
              <Representation id="1" bandwidth="268" codecs="wvtt"><BaseURL>${it.replace("&", "&amp;")}</BaseURL></Representation></AdaptationSet>"""
          }}
        </Period></MPD>""".trimIndent()
}
