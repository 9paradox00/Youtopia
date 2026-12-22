package io.github.youtopia.downloads

import android.app.Application
import androidx.core.net.toUri
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.test.utils.FakeDataSet
import androidx.media3.test.utils.FakeDataSource
import io.github.youtopia.data.AppError
import io.github.youtopia.data.AppException
import io.github.youtopia.data.FakeCore
import io.github.youtopia.data.SkipCategory
import io.github.youtopia.data.SkipSegment
import io.github.youtopia.data.Video
import io.github.youtopia.playback.Quality
import java.io.IOException
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VideoDownloaderTest {
    @get:Rule val folder = TemporaryFolder()
    private val files by lazy { DownloadFiles(folder.root, StandaloneDatabaseProvider(RuntimeEnvironment.getApplication())) }
    private val core = FakeCore { FakeCore.manifest(MANIFEST) }
    private var web = web()
    private val sources = mutableListOf<FakeDataSource>()
    private val http = DataSource.Factory { FakeDataSource(web).also(sources::add) }

    @After
    fun tearDown() = files.cache.release()

    private fun web(change: FakeDataSet.() -> Unit = {}) = FakeDataSet().apply {
        setData(PICTURE, bytes(3_000))
        setData(SMALL_PICTURE, bytes(1_500))
        setData(SOUND, bytes(300))
        setData(COVER, bytes(50))
        change()
    }

    private fun bytes(count: Int) = ByteArray(count) { (it % 100).toByte() }

    private fun downloader(lines: Int = 1080, segments: () -> List<SkipSegment> = { emptyList() }) = VideoDownloader(
        DownloadInfo(Video("id", "Title", thumbnailUrl = COVER), Quality(lines, 1920, 1080, 30), null),
        files, http, core.streams, { segments() }, { 0 },
    )

    private fun read(url: String): ByteArray {
        val key = StreamCacheKeys("id").buildCacheKey(DataSpec(url.toUri()))
        return files.cache.getCachedSpans(key).flatMap { it.file!!.readBytes().asList() }.toByteArray()
    }

    private fun refusal(url: String) = HttpDataSource.InvalidResponseCodeException(403, null, null, emptyMap(), DataSpec(url.toUri()), ByteArray(0))

    @Test
    fun pictureSoundAndCoverAreKept() {
        val part = SkipSegment(1, 2, SkipCategory.Sponsor)
        val progress = mutableListOf<Float>()
        downloader(segments = { listOf(part) }).download { length, _, percent ->
            assertEquals(3_300L, length)
            progress += percent
        }
        assertArrayEquals(bytes(3_000), read(PICTURE))
        assertArrayEquals(bytes(300), read(SOUND))
        assertEquals(2, files.keys("id").size)
        assertArrayEquals(bytes(50), files.thumbnail("id").readBytes())
        assertEquals(progress.sorted(), progress)
        assertEquals(100f, progress.last())
        val kept = files.readStreams("id")
        assertEquals(listOf(part), kept.segments)
        assertEquals(listOf("137", "251"), kept.dashManifest()!!.getPeriod(0).adaptationSets.flatMap { it.representations }.map { it.format.id })
    }

    @Test
    fun chosenQualityIsDownloaded() {
        downloader(lines = 720).download(null)
        assertArrayEquals(bytes(1_500), read(SMALL_PICTURE))
        assertEquals(0, read(PICTURE).size)
    }

    @Test
    fun soundAloneGoesWithoutThePicture() {
        val info = DownloadInfo(Video("id", "Title", thumbnailUrl = COVER), null, null)
        VideoDownloader(info, files, http, core.streams, { emptyList() }, { 0 }).download(null)
        assertEquals(0, files.keys("id").size)
        assertEquals(1, files.keys("id.sound").size)
        assertTrue(files.thumbnail("id.sound").exists())
        assertEquals(listOf("251"), files.readStreams("id.sound").dashManifest()!!.getPeriod(0).adaptationSets.flatMap { it.representations }.map { it.format.id })
    }

    @Test
    fun coverIsTakenFromTheOtherCopy() {
        val cover = folder.newFile().apply { writeBytes(bytes(70)) }
        val info = DownloadInfo(Video("id", "Title", thumbnailUrl = cover.toUri().toString()), null, null)
        VideoDownloader(info, files, http, core.streams, { emptyList() }, { 0 }).download(null)
        assertArrayEquals(bytes(70), files.thumbnail("id.sound").readBytes())
    }

    @Test
    fun interruptedDownloadGoesOnFromWhereItStopped() {
        web = web { newData(PICTURE).appendReadData(bytes(3_000).copyOf(1_000)).appendReadError(refusal(PICTURE)).appendReadData(2_000) }
        assertThrows(HttpDataSource.InvalidResponseCodeException::class.java) { downloader().download(null) }
        // It gave something, so new addresses from the same client may do.
        assertEquals(1 to 0, core.renewed to core.switched)

        web = web()
        sources.clear()
        downloader().download(null)
        val requests = sources.flatMap { it.getAndClearOpenedDataSpecs().asList() }
        assertArrayEquals(bytes(3_000), read(PICTURE))
        assertEquals(1_000L, requests.first { it.uri == PICTURE.toUri() }.position)
        assertTrue("the cover is there already", requests.none { it.uri == COVER.toUri() })
    }

    @Test
    fun anotherClientIsAskedIfThisOneGivesNothing() {
        web = web { newData(PICTURE).appendReadError(refusal(PICTURE)).appendReadData(3_000) }
        assertThrows(HttpDataSource.InvalidResponseCodeException::class.java) { downloader().download(null) }
        assertEquals(0 to 1, core.renewed to core.switched)
    }

    @Test
    fun streamsOfAnotherQualityAreNotLeftBehind() {
        downloader(lines = 720).download(null)
        downloader(lines = 1080).download(null)
        assertEquals(0, read(SMALL_PICTURE).size)
        assertEquals(2, files.keys("id").size)
    }

    @Test
    fun videoIsWorthKeepingWithoutTheCoverAndTheMarks() {
        web = FakeDataSet().apply { setData(PICTURE, bytes(3_000)); setData(SOUND, bytes(300)) }
        downloader(segments = { throw IOException("SponsorBlock is down") }).download(null)
        assertArrayEquals(bytes(3_000), read(PICTURE))
        assertFalse(files.thumbnail("id").exists())
        assertEquals(emptyList<SkipSegment>(), files.readStreams("id").segments)
    }

    @Test
    fun onlyWhatMayPassIsTriedAgain() {
        // The manager tries again after an IOException alone.
        core.info = { FakeCore.refusal("Private video") }
        val refused = assertThrows(IllegalStateException::class.java) { downloader().download(null) }
        assertEquals(AppError.VideoUnavailable("Private video"), (refused.cause as AppException).error)
        core.info = { throw IOException("No route") }
        val offline = assertThrows(IOException::class.java) { downloader().download(null) }
        assertEquals(AppError.Network, (offline as AppException).error)
    }

    @Test
    fun cancelledDownloadStopsAndRemovedOneLeavesNothing() {
        val cancelled = downloader()
        cancelled.cancel()
        cancelled.download(null)
        assertEquals(0, read(PICTURE).size)

        downloader().run { download(null); remove() }
        assertEquals(0, files.keys("id").size)
        assertFalse(files.thumbnail("id").exists())
    }

    private companion object {
        const val PICTURE = "https://a.example/v?itag=137&lmt=1&clen=3000"
        const val SMALL_PICTURE = "https://a.example/v?itag=136&lmt=1&clen=1500"
        const val SOUND = "https://a.example/v?itag=251&lmt=1&clen=300"
        const val COVER = "https://a.example/cover.jpg"

        fun representation(id: String, codecs: String, size: String, url: String) = """
            <Representation id="$id" codecs="$codecs" bandwidth="1000" $size>
              <BaseURL>${url.replace("&", "&amp;")}</BaseURL>
              <SegmentBase indexRange="10-20"><Initialization range="0-9"/></SegmentBase>
            </Representation>"""

        val MANIFEST = """
            <MPD xmlns="urn:mpeg:DASH:schema:MPD:2011" type="static" mediaPresentationDuration="PT60S"><Period duration="PT60S">
              <AdaptationSet mimeType="video/mp4">
                ${representation("137", "avc1.640028", """width="1920" height="1080" frameRate="30"""", PICTURE)}
                ${representation("136", "avc1.64001f", """width="1280" height="720" frameRate="30"""", SMALL_PICTURE)}
              </AdaptationSet>
              <AdaptationSet mimeType="audio/webm" lang="en">${representation("251", "opus", "", SOUND)}</AdaptationSet>
            </Period></MPD>""".trimIndent()
    }
}
