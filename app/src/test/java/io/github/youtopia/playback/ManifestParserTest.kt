package io.github.youtopia.playback

import android.app.Application
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ManifestParserTest {
    @Test
    fun surroundSoundIsKnownByItsNumber() {
        fun sound(id: String, codecs: String) = """<Representation id="$id" codecs="$codecs" bandwidth="1" audioSamplingRate="44100">
            <BaseURL>https://a.example/$id</BaseURL><SegmentBase indexRange="10-20"><Initialization range="0-9"/></SegmentBase></Representation>"""
        val xml = """
            <MPD xmlns="urn:mpeg:DASH:schema:MPD:2011" type="static" mediaPresentationDuration="PT60S"><Period duration="PT60S">
              <AdaptationSet mimeType="audio/mp4">${sound("140", "mp4a.40.2")}${sound("256", "mp4a.40.5")}${sound("258", "mp4a.40.2")}
                ${sound("328-1", "ec-3")}${sound("380", "ac-3")}</AdaptationSet>
            </Period></MPD>""".trimIndent()
        val formats = ManifestParser().parse(Uri.EMPTY, xml.byteInputStream()).getPeriod(0).adaptationSets.single().representations.map { it.format }
        assertEquals(
            mapOf("140" to (Format.NO_VALUE to 44_100), "256" to (Format.NO_VALUE to 44_100), "258" to (6 to 48_000), "328-1" to (6 to 48_000), "380" to (6 to 48_000)),
            formats.associate { it.id to (it.channelCount to it.sampleRate) },
        )
    }
}
