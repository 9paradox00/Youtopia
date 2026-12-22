package io.github.youtopia.downloads

import android.app.Application
import androidx.core.net.toUri
import androidx.media3.common.Format
import androidx.media3.datasource.DataSpec
import io.github.youtopia.data.Chapter
import io.github.youtopia.data.Video
import io.github.youtopia.data.VideoDetails
import io.github.youtopia.data.WatchPosition
import io.github.youtopia.playback.Quality
import io.github.youtopia.playback.Voice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class KeptStreamsTest {
    private val anything = { _: Format -> 0 }

    @Test
    fun sameStreamHasSameKeyAtAnotherAddress() {
        fun key(uri: String) = StreamCacheKeys("video").buildCacheKey(DataSpec(uri.toUri()))
        val first = key("https://a.example/videoplayback?expire=1&itag=137&lmt=5&sig=x")

        assertEquals(first, key("https://b.example/videoplayback?lmt=5&itag=137&expire=2&sig=y"))
        assertEquals(first, key("https://b.example/videoplayback/expire/3/itag/137/lmt/5/sig/z"))
        assertNotEquals(first, key("https://a.example/videoplayback?itag=137&lmt=6"))
        assertNotEquals(first, key("https://a.example/videoplayback?itag=137&lmt=5&sq=1"))
        assertNotEquals(first, key("https://a.example/videoplayback?itag=137&lmt=5&xtags=drc%3D1"))
    }

    @Test
    fun subtitlesAreToldApartByWhatTheyAre() {
        fun key(query: String) = StreamCacheKeys("video").buildCacheKey(DataSpec("https://a.example/api/timedtext?$query".toUri()))
        val first = key("v=video&expire=1&kind=asr&lang=en&fmt=vtt")

        assertEquals(first, key("v=video&expire=2&signature=z&kind=asr&lang=en&fmt=vtt"))
        assertNotEquals(first, key("lang=en&fmt=vtt"))
        assertNotEquals(first, key("kind=asr&lang=en&fmt=vtt&tlang=ru"))
        assertNotEquals(first, key("kind=asr&lang=de&fmt=vtt"))
    }

    @Test
    fun eachQualityIsOfferedOnceWithTheOriginalSound() {
        val choices = parseManifest(MANIFEST.toByteArray()).choices(null, anything)

        assertEquals(listOf(1080, 720), choices.map { it.quality.lines })
        // Of the same picture the smaller one, but not the HDR one.
        assertEquals(listOf("248", "251"), choices[0].tracks.map { it.format.id })
        assertEquals("en (original)", choices[0].tracks[1].format.language)
        assertEquals(2_000L + 300, choices[0].bytes)
        assertEquals(listOf("136", "251"), choices[1].tracks.map { it.format.id })
    }

    @Test
    fun chosenDubIsDownloadedIfThereIsSuchOne() {
        fun sound(voice: String) = parseManifest(MANIFEST.toByteArray()).choices(Voice(voice), anything)[0].tracks[1].format.language

        assertEquals("ru", sound("ru (dubbed)"))
        assertEquals("en (original)", sound("de (dubbed)"))
    }

    @Test
    fun whatPlaysWithLessEffortIsPreferredAndTheRestLeftOut() {
        val choices = parseManifest(MANIFEST.toByteArray()).choices(null) { format ->
            when (format.id) { "137" -> 1; "136" -> null; else -> 0 }
        }
        assertEquals(listOf("137"), choices.map { it.tracks[0].format.id })
    }

    @Test
    fun onlyDownloadedTracksAreLeft() {
        val key = parseManifest(MANIFEST.toByteArray()).choices(null, anything)[0].tracks.map { it.key }
        val kept = KeptStreams(MANIFEST, key.map { listOf(it.periodIndex, it.groupIndex, it.streamIndex) })
        val manifest = kept.dashManifest()!!

        assertEquals(listOf("248", "251"), manifest.getPeriod(0).adaptationSets.flatMap { it.representations }.map { it.format.id })
    }

    @Test
    fun largeFileIsAskedForInPiecesWithoutGaps() {
        val length = 25L * 1024 * 1024 + 3
        val pieces = filePieces("https://a.example/videoplayback?itag=18&clen=$length".toUri())

        assertEquals(3, pieces.size)
        assertEquals(length, pieces.sumOf { it.bytes!! })
        pieces.zipWithNext { a, b -> assertEquals(a.spec.position + a.spec.length, b.spec.position) }
        assertNull(filePieces("https://a.example/videoplayback?itag=18".toUri()).single().bytes)
    }

    @Test
    fun streamInPartsIsAskedForPartByPart() {
        val manifest = parseManifest(PARTS.toByteArray())
        val video = manifest.choices(null, anything).single().tracks[0]

        assertNull(video.bytes)
        assertEquals(
            listOf("0", "1", "2", "3"),
            video.representation.pieces(manifest.getPeriodDurationUs(0)).map { it.spec.uri.getQueryParameter("sq") },
        )
    }

    @Test
    fun whatIsToldAboutVideoIsKept() {
        val video = Video("id", "Название", badge = "1:00", watched = WatchPosition(1, 2, 3))
        val info = DownloadInfo(video, Quality(1080, 1920, 1080, 60), VideoDetails("text", listOf(Chapter("a", 1))))
        val read = DownloadInfo.from(info.toBytes())

        assertEquals(info, read)
        assertEquals("1080p60", read.quality)
        assertNull(read.video.watched)
        assertEquals("text", read.details.description)
    }

    @Test
    fun soundAloneIsKeptApartFromTheVideo() {
        val video = Video("id", "Title", isShorts = true)
        val sound = DownloadInfo(video, null, null)

        assertEquals("id.sound", sound.id)
        assertEquals("id", DownloadInfo(sound.video, Quality(720, 1280, 720, 30), null).id)
        assertTrue(sound.video.isSoundOnly)
        assertFalse("it's not to be swiped through", sound.video.isShorts)
        assertEquals("251", parseManifest(MANIFEST.toByteArray()).soundAlone(null)!!.format.id)
        val withAac = MANIFEST.replace("\"250\" codecs=\"opus\"", "\"140\" codecs=\"mp4a.40.2\"")
        assertEquals("140", parseManifest(withAac.toByteArray()).soundAlone(null)!!.format.id)
    }

    @Test
    fun fileNameFitsAnyFileSystem() {
        assertEquals("AC DC What Is it .mp4".replace(" .", "."), fileName("Band", "AC/DC: What?\n\"Is\" it...", false))
        assertEquals("Band - Song.m4a", fileName("Band", "Song", true))
        assertEquals("Youtopia.mp4", fileName(null, "???", false))
        assertTrue(fileName(null, "😀".repeat(200), true).toByteArray().size < 255)
        assertFalse(fileName(null, "a" + "😀".repeat(200), true).contains('?'))
    }

    private companion object {
        fun representation(id: String, codecs: String, bitrate: Int, size: String, clen: Int, xtags: String = "") = """
            <Representation id="$id" codecs="$codecs" bandwidth="$bitrate" $size>
              <BaseURL>https://a.example/videoplayback?itag=$id&amp;lmt=1&amp;clen=$clen&amp;xtags=$xtags</BaseURL>
              <SegmentBase indexRange="10-20"><Initialization range="0-9"/></SegmentBase>
            </Representation>"""

        const val FULL_HD = """width="1920" height="1080" frameRate="30""""
        const val HD = """width="1280" height="720" frameRate="30""""

        val MANIFEST = """
            <MPD xmlns="urn:mpeg:DASH:schema:MPD:2011" type="static" mediaPresentationDuration="PT60S"><Period duration="PT60S">
              <AdaptationSet mimeType="video/mp4">
                ${representation("137", "avc1.640028", 3000, FULL_HD, 3_000)}
                ${representation("136", "avc1.64001f", 1500, HD, 1_500)}
              </AdaptationSet>
              <AdaptationSet mimeType="video/webm">
                ${representation("335", "vp09.02.41.10", 1000, FULL_HD, 1_000)}
                ${representation("248", "vp9", 2000, FULL_HD, 2_000)}
              </AdaptationSet>
              <AdaptationSet mimeType="audio/webm" lang="ru">${representation("251", "opus", 900, "", 900)}</AdaptationSet>
              <AdaptationSet mimeType="audio/webm" lang="en (original)">
                ${representation("251-drc", "opus", 400, "", 400, "drc%3D1")}
                ${representation("251", "opus", 300, "", 300)}
                ${representation("250", "opus", 100, "", 100)}
                ${representation("258", "mp4a.40.2", 384_000, "", 384_000)}
              </AdaptationSet>
            </Period></MPD>""".trimIndent()

        val PARTS = """
            <MPD xmlns="urn:mpeg:DASH:schema:MPD:2011" type="static" mediaPresentationDuration="PT15S"><Period duration="PT15S">
              <AdaptationSet mimeType="video/mp4">
                <Representation id="137" codecs="avc1.640028" bandwidth="1" $FULL_HD>
                  <SegmentTemplate timescale="1000" media="https://a.example/v?itag=137&amp;sq=${'$'}Number${'$'}"
                      initialization="https://a.example/v?itag=137&amp;sq=0" startNumber="1">
                    <SegmentTimeline><S t="0" d="5000" r="2"/></SegmentTimeline>
                  </SegmentTemplate>
                </Representation>
              </AdaptationSet>
            </Period></MPD>""".trimIndent()
    }
}
