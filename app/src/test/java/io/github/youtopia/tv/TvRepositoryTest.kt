package io.github.youtopia.tv

import android.app.Application
import io.github.youtopia.data.Video
import java.io.IOException
import java.net.InetAddress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TvRepositoryTest {
    private val address = InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 5))
    private val room = NearTv("room", "Living room", address, "http://192.168.1.5:8090/apps", isSmartTube = true, android = 14)
    private val video = Video("aaaaaaaaaaa", title = "A video")
    private val told = mutableListOf<String>()
    private var kept: String? = null
    private var slowMs = 0L

    private inner class FakeLink(override val isTvThere: Boolean = true) : TvLink {
        val channel = Channel<TvEvent>(Channel.UNLIMITED)
        override val events = channel.receiveAsFlow().takeWhile { it != TvEvent.Gone }
        override suspend fun play(videoId: String, positionMs: Long) { told += "play $videoId $positionMs" }
        override suspend fun play() { told += "play" }
        override suspend fun pause() {
            delay(slowMs)
            told += "pause"
        }
        override suspend fun seekTo(positionMs: Long) { told += "seek $positionMs" }
        override suspend fun next() { told += "next" }
        override suspend fun previous() { told += "previous" }
        override suspend fun setVolume(percent: Int) { told += "volume $percent" }
        override suspend fun changeVolume(by: Int) { if (by != 0) told += "volume by $by" }
        override suspend fun skipAd() { told += "skip" }
        override suspend fun setSubtitles(videoId: String, language: String?) { told += "subtitles $videoId $language" }
        override suspend fun press(key: TvKey) { told += "press $key" }
        override suspend fun close() { told += "close" }
    }

    private inner class FakeFull : FullLink {
        override val state = MutableStateFlow(FullState(volume = 3, maxVolume = 10, app = "org.smarttube.stable"))
        override suspend fun stay(): Nothing = awaitCancellation()
        override suspend fun press(key: TvKey) { told += "full $key" }
        override suspend fun write(text: String) { told += "write $text" }
        override suspend fun open(link: String) { told += "open $link" }
        override suspend fun speak(sound: Flow<ByteArray>) = true
        override fun close() { told += "full close" }
    }

    private inner class FakeWays : TvWays {
        var there = listOf(room)
        var isOffline = false
        var link: FakeLink? = FakeLink()
        var full: FakeFull? = null
        var takesFull = false
        override suspend fun near(waitMs: Int): List<NearTv> = if (isOffline) throw IOException() else there
        override suspend fun open(tv: NearTv): Tv? = Tv("lounge", tv.name).also { told += "open" }
        override suspend fun link(code: String): Tv? = Tv("coded", "Bedroom").takeIf { code == "123" }
        override suspend fun isOn(tv: Tv) = tv.id == "coded"
        override suspend fun connect(tv: Tv): TvLink? = link
        override suspend fun takesFull(address: InetAddress) = takesFull
        override suspend fun linkFull(address: InetAddress): FullRemote.Linking = throw IOException()
        override suspend fun connectFull(address: InetAddress, fingerprint: String): FullLink? = full
    }

    private val ways = FakeWays()

    private fun test(block: suspend TestScope.(TvRepository) -> Unit) = runTest(UnconfinedTestDispatcher()) { block(repository(backgroundScope)) }

    private fun TestScope.repository(scope: CoroutineScope, mayLook: Boolean = true) = TvRepository(
        scope, ways, { mayLook }, { true }, kept, keep = { kept = it }, about = { Video(it, title = "Looked up $it") }, now = { currentTime },
    )

    private suspend fun TvRepository.found(): KnownTv {
        look().join()
        return state.value.inReach.first()
    }

    private fun playing(id: String, positionMs: Long = 0, state: TvProgress.State = TvProgress.State.Playing) = TvEvent.NowPlaying(id, TvProgress(state, positionMs, 100_000))

    @Test
    fun `finds those that are there, and forgets those that are gone`() = test { tvs ->
        assertEquals("Living room", tvs.found().name)
        ways.there = emptyList()
        tvs.look().join()
        assertEquals(emptyList<KnownTv>(), tvs.state.value.inReach)
        assertFalse(tvs.state.value.isLooking)
    }

    @Test
    fun `isn't looked for without leave`() = runTest(UnconfinedTestDispatcher()) {
        val tvs = repository(backgroundScope, mayLook = false)
        tvs.look().join()
        assertEquals(emptyList<KnownTv>(), tvs.state.value.inReach)
    }

    @Test
    fun `a TV that's off is still there if it can be turned on`() = test { tvs ->
        ways.full = FakeFull()
        tvs.open(tvs.found()).onFullLinked("print")
        ways.there = emptyList()
        ways.takesFull = true
        tvs.look().join()
        assertEquals("room", tvs.state.value.inReach.single().id)
    }

    @Test
    fun `a video is sent from where it was, and the phone lets go`() = test { tvs ->
        val control = tvs.send(tvs.found(), video, 61_000)
        assertEquals(listOf("open", "play aaaaaaaaaaa 61000"), told)
        assertTrue(control.state.value.isSending)
        tvs.close()
        assertNotNull("not before it's taken", tvs.control.value)
        ways.link!!.channel.send(playing(video.id))
        assertFalse(control.state.value.isSending)
        assertNull(tvs.control.value)
        assertEquals("close", told.last())
        assertTrue("known the next time", "lounge" in kept!!)
    }

    @Test
    fun `the remote stays open after a video is taken`() = test { tvs ->
        val control = tvs.send(tvs.found(), video, 0)
        ways.link!!.channel.send(playing(video.id))
        advanceTimeBy(60_000)
        assertEquals(control, tvs.control.value)
        assertEquals("A video", control.state.value.playing?.video?.title)
    }

    @Test
    fun `plays even if the same video was paused there`() = test { tvs ->
        tvs.send(tvs.found(), video, 0)
        ways.link!!.channel.send(playing(video.id, state = TvProgress.State.Paused))
        assertEquals("play", told.last())
    }

    @Test
    fun `tells if a video isn't taken`() = test { tvs ->
        val control = tvs.send(tvs.found(), video, 0)
        val problems = mutableListOf<TvControl.Problem>()
        backgroundScope.launch { control.problems.collect { problems += it } }
        advanceTimeBy(30_000)
        assertEquals(listOf(TvControl.Problem.NotSent), problems)
        assertFalse(control.state.value.isSending)
    }

    @Test
    fun `the position goes on by itself, and a pause stops it at once`() = test { tvs ->
        val control = tvs.open(tvs.found())
        ways.link!!.channel.send(playing("bbbbbbbbbbb", 10_000))
        assertEquals("Looked up bbbbbbbbbbb", control.state.value.playing?.video?.title)
        advanceTimeBy(5_000)
        assertEquals(15_000L, control.state.value.playing!!.positionMs(currentTime))
        control.playPause()
        advanceTimeBy(5_000)
        assertEquals(15_000L, control.state.value.playing!!.positionMs(currentTime))
        control.seekBy(-60_000)
        assertEquals(0L, control.state.value.playing!!.positionMs(currentTime))
        assertEquals(listOf("pause", "seek 0"), told.takeLast(2))
    }

    @Test
    fun `takes it back to the phone`() = test { tvs ->
        val control = tvs.open(tvs.found())
        ways.link!!.channel.send(playing("bbbbbbbbbbb", 10_000))
        advanceTimeBy(3_000)
        val (back, positionMs) = control.takeBack()!!
        assertEquals("bbbbbbbbbbb", back.id)
        assertEquals(13_000L, positionMs)
        assertEquals("pause", told.last())
    }

    @Test
    fun `the last thing told arrives, even if the remote control is left at once`() = test { tvs ->
        val control = tvs.open(tvs.found())
        ways.link!!.channel.send(playing("bbbbbbbbbbb", 10_000))
        slowMs = 500
        control.takeBack()
        tvs.close()
        advanceTimeBy(1_000)
        assertEquals(listOf("pause", "close"), told.takeLast(2))
        assertNull(tvs.control.value)
    }

    @Test
    fun `is as loud as before once unmuted, even if the remote control was left meanwhile`() = test { tvs ->
        val control = tvs.open(tvs.found())
        ways.link!!.channel.send(TvEvent.Volume(80, isMuted = false))
        control.toggleMute()
        assertEquals("volume 0", told.last())
        tvs.close()
        advanceTimeBy(1_000)
        ways.link = FakeLink()
        val again = tvs.open(tvs.found())
        ways.link!!.channel.send(TvEvent.Volume(0, isMuted = false))
        again.toggleMute()
        assertEquals("volume 80", told.last())
    }

    @Test
    fun `an ad is skipped once it can be, and doesn't move the video`() = test { tvs ->
        val control = tvs.open(tvs.found())
        val events = ways.link!!.channel
        events.send(playing("bbbbbbbbbbb", 10_000, TvProgress.State.Paused))
        events.send(TvEvent.Ad(isOn = true, canSkip = false))
        events.send(TvEvent.Progress(TvProgress(TvProgress.State.Ad, 2_000, 5_000)))
        assertTrue(control.state.value.isAdOn)
        assertFalse("skip" in told)
        assertEquals(10_000L, control.state.value.playing!!.positionMs(currentTime))
        events.send(TvEvent.Ad(isOn = true, canSkip = true))
        assertEquals("skip", told.last())
    }

    @Test
    fun `the arrows only work where they do`() = test { tvs ->
        val control = tvs.open(tvs.found())
        assertFalse("SmartTube on Android 14", control.state.value.takesArrows)
        ways.full = FakeFull()
        control.onFullLinked("print")
        assertTrue(control.state.value.takesArrows)
        control.press(TvKey.Up)
        assertEquals("full Up", told.last())
        assertEquals(0.3f, control.state.value.volume)
        assertEquals(listOf("org.smarttube.stable"), control.tv.apps)
    }

    @Test
    fun `turns the TV off without the remote control, but never on`() = test { tvs ->
        ways.full = FakeFull()
        tvs.open(tvs.found()).onFullLinked("print")
        tvs.close()
        told.clear()
        tvs.turnOff("room")
        assertEquals(listOf("full Power", "full close"), told)
        told.clear()
        ways.full!!.state.value = FullState(isOn = false)
        tvs.turnOff("room")
        assertEquals(listOf("full close"), told)
    }

    @Test
    fun `is no longer linked once the TV has forgotten it`() = test { tvs ->
        val control = tvs.open(tvs.found())
        ways.takesFull = true
        control.onFullLinked("print")
        assertNull(control.tv.fingerprint)
        assertTrue(control.state.value.canLinkFull)
    }

    @Test
    fun `links by a code`() = test { tvs ->
        assertNull(tvs.link("999"))
        val tv = tvs.link("123")!!
        assertEquals("Bedroom", tv.name)
        assertFalse(tv.isSmartTube)
        assertEquals(listOf(tv), tvs.state.value.inReach)
        val again = repository(backgroundScope)
        ways.there = emptyList()
        again.look().join()
        assertEquals(listOf("Bedroom"), again.state.value.inReach.map { it.name })
        again.forget(tv)
        assertEquals(emptyList<KnownTv>(), again.state.value.inReach)
    }

    @Test
    fun `the last used is the first`() = test { tvs ->
        ways.there = listOf(room, room.copy(id = "kitchen", name = "Kitchen"))
        tvs.look().join()
        val kitchen = tvs.state.value.inReach.first { it.id == "kitchen" }
        tvs.open(kitchen)
        assertEquals(listOf("kitchen", "room"), tvs.state.value.inReach.map { it.id })
        tvs.look().join()
        assertEquals(listOf("kitchen", "room"), tvs.state.value.inReach.map { it.id })
    }
}
