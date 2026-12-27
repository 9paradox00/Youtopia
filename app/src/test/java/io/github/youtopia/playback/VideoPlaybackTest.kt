package io.github.youtopia.playback

import android.app.Application
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException
import androidx.media3.exoplayer.source.preload.DefaultPreloadManager
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.test.utils.FakeDataSource
import androidx.media3.test.utils.robolectric.RobolectricUtil.runMainLooperUntil
import com.liskovsoft.mediaserviceinterfaces.MediaItemService
import com.liskovsoft.mediaserviceinterfaces.data.SponsorSegment
import io.github.youtopia.data.AppError
import io.github.youtopia.data.AppException
import io.github.youtopia.data.FakeCore
import io.github.youtopia.data.QuickStreams
import io.github.youtopia.data.QuickVideo
import io.github.youtopia.data.SkipCategory
import io.github.youtopia.data.SkipSegment
import io.github.youtopia.data.StreamSource
import io.github.youtopia.data.Video
import io.github.youtopia.data.VideoStreams
import io.github.youtopia.data.YouTubeRepository
import io.github.youtopia.data.stub
import io.github.youtopia.downloads.DownloadRepository
import io.github.youtopia.settings.PlayerSettings
import io.reactivex.Observable
import java.io.IOException
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowSystemClock

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VideoPlaybackTest {
    private val videos = FakeVideos()
    private val player = videos.player()
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private val core = FakeCore { FakeCore.refusal("") }
    private val settings = MutableStateFlow(PlayerSettings())
    private val isOnline = MutableStateFlow(true)
    private var segments = emptyList<SponsorSegment>()
    private val skipped = mutableListOf<SkipSegment>()

    private val shorts = QuickStreams(scope, ask = { id, _, _ -> QuickVideo("", null, VideoStreams(StreamSource.Hls(id), isLive = false, volume = 1f)) }, core.streams::streams, now = { 0 })

    private val ahead = ShortsAheadControl().let {
        ShortsAhead(player, DefaultPreloadManager.Builder(RuntimeEnvironment.getApplication(), it).setMediaSourceFactory(videos).build(), it, PortionLoadControl(), shorts, scope)
    }

    private val playback = VideoPlayback(
        player, core.streams, shorts,
        YouTubeRepository(stub(), stub<MediaItemService>("getSponsorSegmentsObserve" to { Observable.just(segments) }), stub(), stub()),
        DownloadRepository(RuntimeEnvironment.getApplication(), StandaloneDatabaseProvider(RuntimeEnvironment.getApplication()), core.streams, FakeDataSource.Factory(), { emptyList() }, scope),
        settings, scope, onSkipped = { skipped += it }, onSubtitlesRefused = {},
        ahead = ahead, aheadSelector = DefaultTrackSelector(RuntimeEnvironment.getApplication()), onDetails = { _, _ -> }, volume = Volume(player), isOnline = isOnline,
        isVp9InHardware = { true },
    )

    @After
    fun tearDown() {
        scope.cancel()
        ahead.release()
        player.release()
    }

    private fun open(video: Video = Video("a", "A"), positionMs: Long = 0) {
        player.setMediaItem(VideoItems.create(video), positionMs)
        player.prepare()
        player.play()
    }

    private fun refusal() = HttpDataSource.InvalidResponseCodeException(403, null, null, emptyMap(), DataSpec("https://a.example".toUri()), ByteArray(0))

    @Test
    fun othersStreamsAreTakenWhenYouTubeStopsGivingTheseAway() {
        videos.errors += refusal()
        open(positionMs = 6_000)
        runMainLooperUntil { player.playbackState == Player.STATE_READY }
        assertEquals(listOf("a", "a"), videos.opened)
        assertTrue(player.currentPosition >= 6_000)
        // It had played, so the same client may do.
        assertEquals(1 to 0, core.renewed to core.switched)
        assertNull(playback.status.value.error)
    }

    @Test
    fun itGivesUpInTheEndAndCanBeTriedAgain() {
        repeat(5) { videos.errors += refusal() }
        open()
        runMainLooperUntil { playback.status.value.error != null }
        assertEquals(5, videos.opened.size)
        assertEquals(4, core.switched)
        assertEquals("IO_BAD_HTTP_STATUS · HTTP 403 · WebView null · Android 14", playback.status.value.report)
        playback.retry()
        runMainLooperUntil { player.playbackState == Player.STATE_READY }
        assertNull(playback.status.value.error)
    }

    /** The clock only goes while the player works, and it doesn't between two tries. */
    private fun runWithClockUntil(isSo: () -> Boolean) = runMainLooperUntil {
        ShadowSystemClock.advanceBy(Duration.ofMillis(10))
        isSo()
    }

    private fun breakdown() = ExoPlaybackException.createForRenderer(
        MediaCodecDecoderException(IllegalStateException(), null), "video", 0,
        Format.Builder().setSampleMimeType(MimeTypes.VIDEO_VP9).setWidth(1920).setHeight(1080).build(), C.FORMAT_HANDLED,
        null, false, PlaybackException.ERROR_CODE_DECODING_FAILED,
    )

    private val asked get() = player.trackSelectionParameters.run { preferredVideoMimeTypes.firstOrNull() to maxVideoHeight }

    /** What a real source tells once it has found the streams. */
    private fun tellQualitiesOf(id: String) = playback.onResolved(
        VideoItems.create(Video(id, "A")),
        ResolvedVideo(isLive = false, voices = emptyList(), qualities = listOf(1080, 720).map { Quality(it, it * 16 / 9, it, 25, isInVp9 = true) }),
    )

    @Test
    fun brokenDecoderIsTriedAgainAndThenAskedForLess() {
        val seen = mutableListOf<Pair<String?, Int>>()
        videos.onOpened = {
            tellQualitiesOf(it)
            seen += asked
        }
        repeat(3) { videos.errors += breakdown() }
        ShadowLooper.idleMainLooper()
        open(positionMs = 6_000)
        runWithClockUntil { player.playbackState == Player.STATE_READY }
        val vp9 = MimeTypes.VIDEO_VP9 to 1080
        // The first source is made before the video is known to be open.
        assertEquals(listOf(vp9, MimeTypes.VIDEO_H264 to 1080, MimeTypes.VIDEO_H264 to 720), seen.drop(1))
        assertNull(playback.status.value.error)
        assertTrue(player.currentPosition >= 6_000)
        // The next one gets its quality back, but not what doesn't work here.
        open(Video("b", "B"))
        tellQualitiesOf("b")
        assertEquals(MimeTypes.VIDEO_H264 to 1080, asked)
    }

    @Test
    fun whatExactlyIsBrokenIsToldInTheEnd() {
        repeat(5) { videos.errors += breakdown() }
        open()
        runWithClockUntil { playback.status.value.error != null }
        assertEquals(5, videos.opened.size)
        assertEquals(AppError.Unknown, playback.status.value.error)
        assertEquals("DECODING_FAILED · video/x-vnd.on2.vp9 1920x1080 · IllegalStateException · Android 14", playback.status.value.report)
        playback.retry()
        assertNull(playback.status.value.report)
        runMainLooperUntil { player.playbackState == Player.STATE_READY }
    }

    @Test
    fun withoutTheInternetItSaysSoAtOnce() {
        videos.errors += IOException("No route")
        open()
        runMainLooperUntil { playback.status.value.error != null }
        assertEquals(AppError.Network, playback.status.value.error)
        assertEquals(listOf("a"), videos.opened)
    }

    @Test
    fun goesOnByItselfOnceTheInternetIsBack() {
        isOnline.value = false
        videos.errors += IOException("No route")
        open(positionMs = 6_000)
        runMainLooperUntil { playback.status.value.error != null }
        ShadowLooper.idleMainLooper(1, TimeUnit.HOURS)
        assertEquals(AppError.Network, playback.status.value.error)
        assertEquals(1, videos.opened.size)
        isOnline.value = true
        runMainLooperUntil { player.playbackState == Player.STATE_READY }
        assertNull(playback.status.value.error)
        assertTrue(player.currentPosition >= 6_000)
        assertTrue(player.playWhenReady)
    }

    @Test
    fun staysPausedOnceTheInternetIsBack() {
        isOnline.value = false
        videos.errors += IOException("No route")
        open()
        runMainLooperUntil { playback.status.value.error != null }
        player.pause()
        isOnline.value = true
        ShadowLooper.idleMainLooper(1, TimeUnit.MINUTES)
        runMainLooperUntil { player.playbackState == Player.STATE_READY }
        assertFalse(player.playWhenReady)
    }

    @Test
    fun whatHasBeenOpenedAnewIsLeftAlone() {
        isOnline.value = false
        videos.errors += IOException("No route")
        open()
        runMainLooperUntil { playback.status.value.error != null }
        open()
        runMainLooperUntil { player.playbackState == Player.STATE_READY }
        isOnline.value = true
        ShadowLooper.idleMainLooper(1, TimeUnit.MINUTES)
        assertEquals(listOf("a", "a"), videos.opened)
    }

    @Test
    fun whyAVideoCannotBePlayedIsTold() {
        videos.errors += AppException(AppError.VideoUnavailable("Private video"))
        open()
        runMainLooperUntil { playback.status.value.error != null }
        assertEquals(AppError.VideoUnavailable("Private video"), playback.status.value.error)
        // The next one has nothing to do with it.
        open(Video("b", "B"))
        assertNull(playback.status.value.error)
    }

    @Test
    fun speedIsForOneVideo() {
        open()
        player.setPlaybackSpeed(2f)
        open(Video("b", "B"))
        runMainLooperUntil { player.playbackState == Player.STATE_READY }
        assertEquals(1f, player.playbackParameters.speed)
    }

    @Test
    fun loudVideoIsTurnedDown() {
        // The next one is known in advance.
        playback.onResolved(VideoItems.create(Video("b", "B")), ResolvedVideo(isLive = false, voices = emptyList(), volume = 0.6f))
        open()
        assertEquals(1f, player.volume)
        playback.onResolved(VideoItems.create(Video("a", "A")), ResolvedVideo(isLive = false, voices = emptyList(), volume = 0.8f))
        assertEquals(0.8f, player.volume)
        open(Video("b", "B"))
        assertEquals(0.6f, player.volume)
        open(Video("c", "C"))
        assertEquals(1f, player.volume)
    }

    @Test
    fun onlyChosenPartsAreSkipped() {
        fun segment(startMs: Long, endMs: Long, kind: SkipCategory) = stub<SponsorSegment>(
            "getStartMs" to { startMs }, "getEndMs" to { endMs }, "getCategory" to { kind.id }, "getAction" to { SponsorSegment.ACTION_SKIP },
        )
        segments = listOf(segment(2_000, 5_000, SkipCategory.Sponsor), segment(6_000, 8_000, SkipCategory.Intro))
        open()
        player.pause()
        runMainLooperUntil { playback.status.value.segments.isNotEmpty() }
        assertEquals(listOf(SkipSegment(2_000, 5_000, SkipCategory.Sponsor)), playback.status.value.segments)
        player.play()
        runMainLooperUntil { player.playbackState == Player.STATE_ENDED }
        assertEquals(playback.status.value.segments, skipped)
    }

    @Test
    fun pictureIsNotEvenAskedForWhenOnlyTheSoundIsWanted() {
        fun isHidden() = C.TRACK_TYPE_VIDEO in player.trackSelectionParameters.disabledTrackTypes
        settings.value = PlayerSettings(soundOnly = true)
        open(Video("short", "S", isShorts = true))
        assertFalse(isHidden())
        open()
        assertTrue(isHidden())
    }
}
