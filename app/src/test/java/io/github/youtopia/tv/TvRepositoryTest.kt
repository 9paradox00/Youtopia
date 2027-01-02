package io.github.youtopia.tv

import android.app.Application
import io.github.youtopia.data.Video
import java.io.IOException
import java.net.InetAddress
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

    /** @param answers whether SmartTube is really there to tell how loud it is */
    private inner class FakeLink(override val isTvThere: Boolean = true, private val answers: Boolean = true, private val volumeSteps: Int? = null, var step: Int = 0, private val takesZero: Boolean = false) : TvLink {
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

        var slowVolumeMs = 0L

        /** With [volumeSteps] as SmartTube does it: what was asked for is told, also if Android has refused it. */
        override suspend fun setVolume(percent: Int) {
            told += "volume $percent"
            if (volumeSteps == null) return
            delay(slowVolumeMs)
            val wanted = (volumeSteps / 100.0 * percent).toInt()
            if (wanted > 0 || takesZero) step = wanted
            channel.send(TvEvent.Volume(percent, isMuted = false))
        }
        override suspend fun changeVolume(by: Int) {
            if (by != 0) told += "volume by $by" else if (answers) channel.send(TvEvent.Volume(volumeSteps?.let { kotlin.math.ceil(step / (it / 100.0)).toInt() } ?: 40, isMuted = false))
        }
        override suspend fun skipAd() { told += "skip" }
        override suspend fun setSubtitles(videoId: String, language: String?) { told += "subtitles $videoId $language" }
        override suspend fun press(key: TvKey) { told += "press $key" }
        override val left = LeftSession("session", "second", lastEvent = 7, requests = 2, commands = 1, common = emptyMap())
        override suspend fun close() { told += "close" }
    }

    private inner class FakeFull : FullLink {
        override val state = MutableStateFlow(FullState(volume = 3, maxVolume = 10, app = "org.smarttube.stable"))
        val lost = CompletableDeferred<Unit>()
        override suspend fun stay(): Nothing {
            lost.await()
            throw IOException()
        }
        override suspend fun press(key: TvKey) {
            told += "full $key"
            if (key == TvKey.Search && hasSearch) hasField = true
        }
        /** Whether there's a field for a text, and whether the search key opens one. */
        var hasField = true
        var hasSearch = false
        override suspend fun write(text: String): Boolean {
            if (hasField) told += "write $text"
            return hasField
        }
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
        val asked = mutableListOf<Pair<List<String?>, Boolean>>()
        var wait: CompletableDeferred<Unit>? = null
        var onAsked = {}
        override suspend fun near(waitMs: Int, addresses: List<InetAddress>, isEverywhere: Boolean): List<NearTv> {
            asked += addresses.map { it.hostAddress } to isEverywhere
            onAsked()
            wait?.await()
            return if (isOffline) throw IOException() else there
        }
        override suspend fun open(tv: NearTv): Tv? = Tv("lounge", tv.name).also { told += "open" }
        override suspend fun link(code: String): Tv? = Tv("coded", "Bedroom").takeIf { code == "123" }
        override suspend fun isOn(tv: Tv) = tv.id == "coded"
        var connected = 0
        override suspend fun connect(tv: Tv): TvLink? = link.also { connected++ }
        var resumed = 0
        /** Whether YouTube has forgotten a connection that was left open. */
        var hasForgotten = false
        override suspend fun resume(left: LeftSession): TvLink? = link.also { resumed++ }.takeIf { !hasForgotten }
        /** Until this is done it doesn't answer. */
        var reach: CompletableDeferred<Unit>? = null
        override suspend fun takesFull(address: InetAddress): Boolean {
            reach?.await()
            return takesFull
        }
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

    /** With the app there on the screen. */
    private suspend fun TvRepository.opened(): TvControl = open(found()).also { it.openApp() }

    private fun app(id: String?, isOn: Boolean = true) = FullState(isOn = isOn, volume = 3, maxVolume = 10, app = id)

    /** One that has been linked in full before, and then shows [app]. */
    private suspend fun TestScope.linked(app: String?): TvRepository {
        kept = """[{"id":"room","name":"Living room","isSmartTube":true,"lounge":"lounge","address":"192.168.1.5","fingerprint":"print","apps":["com.netflix.ninja"]}]"""
        ways.full = FakeFull().apply { state.value = app(app) }
        return repository(backgroundScope)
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
    fun `everywhere is only looked for who waits, and then at once`() = test { tvs ->
        ways.wait = CompletableDeferred()
        val first = tvs.look()
        assertEquals(first, tvs.look())
        val everywhere = tvs.look(isEverywhere = true)
        assertTrue(first.isCancelled)
        assertEquals(everywhere, tvs.look())
        assertEquals(everywhere, tvs.look(isEverywhere = true))
        assertTrue(tvs.state.value.isLooking)
        ways.wait!!.complete(Unit)
        everywhere.join()
        assertFalse(tvs.state.value.isLooking)
        assertEquals(listOf(false, false, true), ways.asked.map { it.second })
        ways.asked.clear()
        tvs.look().join()
        val address = room.address.hostAddress
        assertEquals("it's asked where it was", List(2) { listOf(address) to false }, ways.asked)
    }

    @Test
    fun `its Android isn't forgotten when it isn't told`() = test { tvs ->
        ways.there = listOf(room.copy(android = 8))
        tvs.found()
        ways.there = listOf(room.copy(android = null))
        assertEquals(8, tvs.found().android)
    }

    @Test
    fun `isn't looked for without leave`() = runTest(UnconfinedTestDispatcher()) {
        val tvs = repository(backgroundScope, mayLook = false)
        tvs.look().join()
        assertEquals(emptyList<KnownTv>(), tvs.state.value.inReach)
    }

    @Test
    fun `is looked for as soon as there's a network, even if that was begun without`() = runTest(UnconfinedTestDispatcher()) {
        kept = """[{"id":"other","name":"Bedroom","isSmartTube":true,"address":"192.168.1.6","fingerprint":"print"}]"""
        ways.reach = CompletableDeferred()
        var isThere = false
        // The network comes after both questions, and before those that haven't answered are asked for.
        val tvs = TvRepository(backgroundScope, ways, { isThere }, { isThere }, kept, keep = { isThere = true }, about = { null }, now = { currentTime })
        val blind = tvs.look()
        assertTrue("it waits for the other one", blind.isActive)
        val look = tvs.look()
        assertTrue(blind.isCancelled)
        ways.reach!!.complete(Unit)
        look.join()
        assertEquals("room", tvs.state.value.inReach.single().id)
        assertFalse(tvs.state.value.isLooking)
    }

    private fun saved(vararg ids: String) = ids.joinToString(",", "[", "]") { """{"id":"$it","name":"$it","isSmartTube":true,"lounge":"$it"}""" }

    private fun near(vararg ids: String) = ids.map { room.copy(id = it, name = it) }

    @Test
    fun `those that are saved are known before any is looked for`() = runTest(UnconfinedTestDispatcher()) {
        kept = saved("room", "kitchen")
        assertEquals(listOf("room", "kitchen"), repository(backgroundScope).state.value.saved.map { it.id })
        assertTrue(ways.asked.isEmpty())
    }

    @Test
    fun `one that's only nearby isn't saved`() = test { tvs ->
        tvs.found()
        assertTrue(tvs.state.value.saved.isEmpty())
        backgroundScope.launch { tvs.openSaved() }
        assertNull(tvs.control.value)
        tvs.opened()
        assertEquals("room", tvs.state.value.saved.single().id)
    }

    @Test
    fun `the last used opens at once, and another instead if only that one is found`() = runTest(UnconfinedTestDispatcher()) {
        kept = saved("room", "kitchen")
        for ((there, opened) in listOf(near("kitchen", "room") to "room", near("kitchen") to "kitchen")) {
            ways.there = there
            val tvs = repository(backgroundScope)
            ways.wait = CompletableDeferred()
            val opening = backgroundScope.launch { tvs.openSaved() }
            assertEquals("room", tvs.control.value?.tv?.id)
            ways.wait!!.complete(Unit)
            assertEquals(opened, tvs.control.value?.tv?.id)
            opening.cancel()
            tvs.close()
            assertNull(tvs.control.value)
        }
    }

    @Test
    fun `another one isn't opened while the last used may still be found`() = runTest(UnconfinedTestDispatcher()) {
        kept = saved("room", "kitchen")
        ways.there = near("kitchen")
        val tvs = repository(backgroundScope)
        var isSecond = false
        ways.onAsked = { if (isSecond) ways.wait = CompletableDeferred() else isSecond = true }
        backgroundScope.launch { tvs.openSaved() }
        assertEquals(listOf("kitchen"), tvs.state.value.inReach.map { it.id })
        assertEquals("room", tvs.control.value?.tv?.id)
        ways.there = near("room")
        ways.wait!!.complete(Unit)
        assertEquals("room", tvs.control.value?.tv?.id)
    }

    @Test
    fun `a forgotten one is gone, and the next one takes its place`() = runTest(UnconfinedTestDispatcher()) {
        kept = saved("room", "kitchen")
        ways.there = near("room", "kitchen")
        val tvs = repository(backgroundScope)
        backgroundScope.launch { tvs.openSaved() }
        assertEquals("room", tvs.control.value?.tv?.id)
        tvs.forget(tvs.control.value!!.tv)
        assertEquals("kitchen", tvs.control.value?.tv?.id)
        assertEquals(listOf("kitchen"), tvs.state.value.saved.map { it.id })
        tvs.forget(tvs.control.value!!.tv)
        assertNull(tvs.control.value)
        assertTrue(tvs.state.value.saved.isEmpty())
        assertEquals("[]", kept)
    }

    @Test
    fun `one that isn't there can be forgotten as well, also while it's watched along with`() = runTest(UnconfinedTestDispatcher()) {
        kept = saved("room", "kitchen")
        ways.there = near("room")
        val tvs = repository(backgroundScope)
        tvs.forget(tvs.state.value.saved.last())
        val control = tvs.opened()
        tvs.keepAlong(control)
        tvs.forget(control.tv)
        assertFalse(control.job.isActive)
        assertEquals("[]", kept)
    }

    @Test
    fun `those of one network aren't in reach in another, and who waits for one has it looked for`() = runTest(UnconfinedTestDispatcher()) {
        kept = saved("room")
        ways.there = near("room")
        val tvs = repository(backgroundScope)
        tvs.onNetwork("home")
        assertTrue("nobody has asked", ways.asked.isEmpty())
        tvs.found()
        tvs.onNetwork("home")
        assertEquals(1, tvs.state.value.inReach.size)
        tvs.onNetwork(null)
        assertTrue(tvs.state.value.inReach.isEmpty())
        ways.there = emptyList()
        backgroundScope.launch { tvs.openSaved() }
        assertTrue(tvs.state.value.inReach.isEmpty())
        ways.there = near("room")
        tvs.onNetwork("home")
        assertEquals("room", tvs.state.value.inReach.single().id)
    }

    /** The network is only told a moment after the app has come back, and it's the same one. */
    @Test
    fun `the TV is there again when the app comes back`() = runTest(UnconfinedTestDispatcher()) {
        kept = saved("room")
        ways.there = near("room")
        var isThere = false
        val tvs = TvRepository(backgroundScope, ways, { isThere }, { isThere }, kept, keep = {}, about = { null }, now = { currentTime })
        repeat(3) {
            val opening = backgroundScope.launch { tvs.openSaved() }
            assertTrue("it isn't said to be missing", tvs.state.value.isLooking)
            assertEquals("room", tvs.control.value?.tv?.id)
            advanceTimeBy(100)
            isThere = true
            tvs.onNetwork("home")
            assertEquals("room", tvs.state.value.inReach.single().id)
            assertFalse(tvs.state.value.isLooking)
            opening.cancel()
            tvs.close()
            isThere = false
            advanceTimeBy(60_000)
        }
    }

    @Test
    fun `a TV that isn't there can be seen, asked and forgotten, and it's found once SmartTube is opened on it`() = runTest(UnconfinedTestDispatcher()) {
        kept = saved("room")
        ways.there = emptyList()
        ways.link = FakeLink(isTvThere = false)
        val tvs = repository(backgroundScope)
        val opening = backgroundScope.launch { tvs.openSaved() }
        advanceTimeBy(20_000)
        val control = tvs.control.value!!
        val problems = mutableListOf<TvControl.Problem>()
        backgroundScope.launch { control.problems.collect { problems += it } }
        assertTrue(control.state.value.isUnknown)
        assertEquals("nothing is said before something's wanted", emptyList<TvControl.Problem>(), problems)
        control.ask()
        control.playPause()
        control.openApp()
        advanceTimeBy(20_000)
        assertTrue(problems.isNotEmpty() && problems.all { it == TvControl.Problem.Closed })
        assertTrue("it can be asked again", control.state.value.isUnknown)
        assertFalse("open" in told || "play" in told)
        ways.there = listOf(room)
        ways.link = FakeLink()
        advanceTimeBy(5_000)
        assertEquals("room", tvs.state.value.inReach.single().id)
        assertEquals("where it's been found", room.address.hostAddress, control.state.value.tv.address)
        assertEquals("it isn't connected to by itself", TvControl.Connection.Absent, control.state.value.connection)
        val asked = ways.asked.size
        advanceTimeBy(20_000)
        assertEquals("no more once it's there", asked, ways.asked.size)
        tvs.forget(control.tv)
        assertNull(tvs.control.value)
        assertEquals("[]", kept)
        opening.cancel()
    }

    @Test
    fun `SmartTube is closed if it doesn't answer, whatever YouTube says`() = runTest(UnconfinedTestDispatcher()) {
        val control = forgotten()
        ways.link = FakeLink(answers = false)
        val problems = mutableListOf<TvControl.Problem>()
        backgroundScope.launch { control.problems.collect { problems += it } }
        ways.there = emptyList()
        control.ask()
        assertTrue(control.state.value.isAsking)
        advanceTimeBy(3_000)
        assertTrue("it may be slow", control.state.value.isAsking)
        advanceTimeBy(10_000)
        assertFalse(control.state.value.isAsking)
        assertEquals(listOf(TvControl.Problem.Closed), problems)
        assertEquals(TvControl.Connection.Absent, control.state.value.connection)
        assertEquals(listOf("close"), told)
        assertEquals("it isn't asked again by itself", 2, ways.connected)
    }

    @Test
    fun `a connection that was left isn't gone on with if SmartTube has been closed since then`() {
        for (isUsed in listOf(false, true)) runTest(UnconfinedTestDispatcher()) {
            told.clear()
            ways.resumed = 0
            ways.link = FakeLink()
            val tvs = left()
            ways.link = FakeLink(answers = false)
            val control = tvs.open(tvs.found())
            val problems = mutableListOf<TvControl.Problem>()
            backgroundScope.launch { control.problems.collect { problems += it } }
            if (isUsed) control.playPause()
            advanceTimeBy(20_000)
            assertTrue(control.state.value.isUnknown)
            assertEquals("bbbbbbbbbbb", control.state.value.playing?.video?.id)
            assertEquals("only who wants something is told", if (isUsed) listOf(TvControl.Problem.Closed) else emptyList(), problems)
            assertEquals(1, ways.resumed)
        }
    }

    @Test
    fun `the last video can still be played after the remote control was left with none open`() = runTest(UnconfinedTestDispatcher()) {
        kept = """[{"id":"room","name":"Living room","isSmartTube":true,"lounge":"lounge","last":{"video":{"id":"bbbbbbbbbbb","title":"B"},"positionMs":50000,"durationMs":100000}}]"""
        val tvs = repository(backgroundScope)
        tvs.open(tvs.found()).ask()
        ways.link!!.channel.send(TvEvent.NowPlaying(null, null))
        tvs.close()
        advanceTimeBy(10_000)
        ways.link = FakeLink()
        val control = tvs.open(tvs.found())
        advanceTimeBy(10_000)
        assertEquals(1, ways.resumed)
        assertEquals("bbbbbbbbbbb", control.state.value.playing?.video?.id)
        control.playPause()
        assertEquals("play bbbbbbbbbbb 50000", told.last())
    }

    @Test
    fun `each wish is answered if SmartTube is closed`() {
        for (wish in listOf(TvControl::ask, TvControl::playPause, TvControl::openApp)) runTest(UnconfinedTestDispatcher()) {
            kept = saved("room")
            ways.there = emptyList()
            ways.link = FakeLink(isTvThere = false)
            val tvs = repository(backgroundScope)
            backgroundScope.launch { tvs.openSaved() }
            advanceTimeBy(5_000)
            val control = tvs.control.value!!
            val problems = mutableListOf<TvControl.Problem>()
            backgroundScope.launch { control.problems.collect { problems += it } }
            wish(control)
            advanceTimeBy(10_000)
            assertEquals(listOf(TvControl.Problem.Closed), problems)
        }
    }

    @Test
    fun `it's told that the full remote can be linked also if the TV is only found later`() = runTest(UnconfinedTestDispatcher()) {
        kept = saved("room")
        ways.there = emptyList()
        val tvs = repository(backgroundScope)
        backgroundScope.launch { tvs.openSaved() }
        advanceTimeBy(5_000)
        assertFalse(tvs.control.value!!.state.value.canLinkFull)
        ways.takesFull = true
        ways.there = listOf(room)
        advanceTimeBy(5_000)
        assertTrue(tvs.control.value!!.state.value.canLinkFull)
    }

    @Test
    fun `the remote control is there without any network as well`() = runTest(UnconfinedTestDispatcher()) {
        kept = saved("room")
        val tvs = TvRepository(backgroundScope, ways, { false }, { false }, kept, keep = {}, about = { null }, now = { currentTime })
        backgroundScope.launch { tvs.openSaved() }
        advanceTimeBy(3_000)
        assertFalse(tvs.state.value.isLooking)
        assertEquals("room", tvs.control.value?.tv?.id)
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
        assertEquals("nothing more", 2, told.size)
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
        val control = tvs.opened()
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
        val control = tvs.opened()
        ways.link!!.channel.send(playing("bbbbbbbbbbb", 10_000))
        advanceTimeBy(3_000)
        val (back, positionMs) = control.takeBack()!!
        assertEquals("bbbbbbbbbbb", back.id)
        assertEquals(13_000L, positionMs)
        assertEquals("pause", told.last())
    }

    @Test
    fun `the last thing told arrives, even if the remote control is left at once`() = test { tvs ->
        val control = tvs.opened()
        ways.link!!.channel.send(playing("bbbbbbbbbbb", 10_000))
        slowMs = 500
        control.takeBack()
        tvs.close()
        advanceTimeBy(1_000)
        assertEquals("pause", told.last())
        assertNull(tvs.control.value)
    }

    @Test
    fun `it's as quiet as it gets if Android doesn't let SmartTube turn the sound off`() {
        for ((steps, least) in listOf(100 to 1, 60 to 2, 30 to 4, 25 to 4, 15 to 7)) test { tvs ->
            val link = FakeLink(volumeSteps = steps, step = steps / 2)
            ways.link = link
            val control = tvs.opened()
            advanceTimeBy(5_000)
            val before = control.state.value.volume!!
            control.toggleMute()
            advanceTimeBy(5_000)
            assertEquals("the least there is of $steps", 1, link.step)
            assertEquals(least, (control.state.value.volume!! * 100).roundToInt())
            assertTrue(control.state.value.isSilent)
            told.clear()
            control.stepVolume(isUp = false)
            advanceTimeBy(5_000)
            assertEquals("it isn't tried again", listOf("volume $least"), told)
            assertEquals(1, link.step)
            control.toggleMute()
            advanceTimeBy(5_000)
            assertEquals(before, control.state.value.volume!!, 0.001f)
            assertFalse(control.state.value.isSilent)
        }
    }

    @Test
    fun `it's known how loud it is also if it's turned down again and again`() = test { tvs ->
        val link = FakeLink(volumeSteps = 100, step = 7)
        link.slowVolumeMs = 300
        ways.link = link
        val control = tvs.opened()
        advanceTimeBy(5_000)
        repeat(8) {
            control.stepVolume(isUp = false)
            advanceTimeBy(100)
        }
        advanceTimeBy(10_000)
        assertEquals(1, link.step)
        assertEquals(0.01f, control.state.value.volume)
        control.stepVolume(isUp = true)
        advanceTimeBy(5_000)
        assertEquals(6, link.step)
    }

    @Test
    fun `the sound is off where SmartTube may turn it off, and another volume chosen meanwhile counts`() = test { tvs ->
        val link = FakeLink(volumeSteps = 100, step = 30, takesZero = true)
        ways.link = link
        val control = tvs.opened()
        advanceTimeBy(5_000)
        told.clear()
        control.setVolume(0f)
        advanceTimeBy(5_000)
        assertEquals(listOf("volume 0"), told)
        assertEquals(0f, control.state.value.volume)
        assertEquals(0f, control.state.value.lowestVolume)
        control.setVolume(0f)
        control.setVolume(0.5f)
        advanceTimeBy(5_000)
        assertEquals(50, link.step)
        assertEquals(0.5f, control.state.value.volume)
    }

    @Test
    fun `is as loud as before once unmuted, even if the remote control was left meanwhile`() = test { tvs ->
        val control = tvs.opened()
        ways.link!!.channel.send(TvEvent.Volume(80, isMuted = false))
        control.toggleMute()
        assertEquals("volume 0", told.last())
        tvs.close()
        advanceTimeBy(1_000)
        ways.link = FakeLink()
        val again = tvs.opened()
        ways.link!!.channel.send(TvEvent.Volume(0, isMuted = false))
        again.toggleMute()
        assertEquals("volume 80", told.last())
    }

    @Test
    fun `an ad is skipped once it can be, and doesn't move the video`() = test { tvs ->
        val control = tvs.opened()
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

    @Test
    fun `opening the remote control leaves the TV as it is`() = test { tvs ->
        val control = tvs.open(tvs.found())
        advanceTimeBy(60_000)
        assertEquals(emptyList<String>(), told)
        assertEquals(TvControl.Connection.Absent, control.state.value.connection)
        control.openApp()
        assertEquals(listOf("open"), told)
        assertEquals(TvControl.Connection.There, control.state.value.connection)
    }

    /** SmartTube that's known already, on a TV that nobody tells of what it shows. */
    private suspend fun TestScope.unseen(): TvRepository {
        kept = """[{"id":"room","name":"Living room","isSmartTube":true,"lounge":"lounge","address":"192.168.1.5"}]"""
        return repository(backgroundScope)
    }

    @Test
    fun `without the full remote it's only connected to once it's to play`() = runTest(UnconfinedTestDispatcher()) {
        val tvs = unseen()
        val control = tvs.open(tvs.found())
        advanceTimeBy(60_000)
        control.next()
        control.stepVolume(isUp = true)
        assertEquals(0, ways.connected)
        assertTrue(control.state.value.isWaiting)
        control.playPause()
        assertEquals(1, ways.connected)
        // As SmartTube tells it from behind another app.
        ways.link!!.channel.send(playing("bbbbbbbbbbb", state = TvProgress.State.Paused))
        assertEquals("play", told.last())
        ways.link!!.channel.send(playing("bbbbbbbbbbb", 10_000))
        assertEquals("it's only told once", 1, told.count { it == "play" })
        assertFalse("pause" in told)
        assertFalse(control.state.value.isWaiting)
    }

    @Test
    fun `the same button pauses what was on the screen all along`() = runTest(UnconfinedTestDispatcher()) {
        val tvs = unseen()
        val control = tvs.open(tvs.found())
        control.playPause()
        ways.link!!.channel.send(playing("bbbbbbbbbbb", 10_000))
        assertEquals("pause", told.last())
        assertEquals(TvProgress.State.Paused, control.state.value.playing?.progress?.state)
    }

    @Test
    fun `plays the last video from where it was if nothing is open there any more`() = runTest(UnconfinedTestDispatcher()) {
        val tvs = unseen()
        val control = tvs.open(tvs.found())
        control.playPause()
        ways.link!!.channel.send(playing("bbbbbbbbbbb", 10_000, TvProgress.State.Paused))
        ways.link!!.channel.send(TvEvent.Progress(TvProgress(TvProgress.State.Paused, 30_000, 100_000)))
        ways.link!!.channel.send(TvEvent.Gone)
        ways.link = FakeLink()
        advanceTimeBy(60_000)
        assertEquals("it isn't connected to again by itself", 1, ways.connected)
        assertEquals("bbbbbbbbbbb", control.state.value.playing?.video?.id)
        control.playPause()
        ways.link!!.channel.send(TvEvent.NowPlaying(null, null))
        assertEquals("play bbbbbbbbbbb 30000", told.last())
    }

    @Test
    fun `plays the last video as well if SmartTube doesn't tell anything, even after the app was closed`() = runTest(UnconfinedTestDispatcher()) {
        val before = unseen()
        before.open(before.found()).openApp()
        ways.link!!.channel.send(playing("bbbbbbbbbbb", 30_000))
        advanceTimeBy(5_000)
        before.close()
        advanceTimeBy(1_000)
        told.clear()
        ways.link = FakeLink()
        ways.hasForgotten = true
        val tvs = repository(backgroundScope)
        val control = tvs.open(tvs.found())
        val shown = control.state.value.playing!!
        assertEquals("Looked up bbbbbbbbbbb", shown.video.title)
        assertEquals(TvProgress.State.Paused, shown.progress.state)
        assertEquals(35_000L, shown.positionMs(currentTime))
        assertEquals("it's only shown", emptyList<String>(), told)
        control.playPause()
        assertEquals("it doesn't vanish meanwhile", "bbbbbbbbbbb", control.state.value.playing?.video?.id)
        advanceTimeBy(5_000)
        assertEquals("play bbbbbbbbbbb 35000", told.last())
        assertTrue(control.state.value.isSending)
    }

    @Test
    fun `a video that was over begins anew`() = runTest(UnconfinedTestDispatcher()) {
        for ((leftMs, playedMs) in listOf(99_000L to 0L, 50_000L to 50_000L)) {
            kept = """[{"id":"room","name":"Living room","isSmartTube":true,"lounge":"lounge","last":{"video":{"id":"bbbbbbbbbbb","title":"B"},"positionMs":$leftMs,"durationMs":100000}}]"""
            ways.link = FakeLink()
            val tvs = repository(backgroundScope)
            tvs.open(tvs.found()).playPause()
            ways.link!!.channel.send(TvEvent.NowPlaying(null, null))
            assertEquals("play bbbbbbbbbbb $playedMs", told.last())
        }
    }

    @Test
    fun `SmartTube is left to choose if no video is known`() = runTest(UnconfinedTestDispatcher()) {
        val tvs = unseen()
        tvs.open(tvs.found()).playPause()
        ways.link!!.channel.send(TvEvent.NowPlaying(null, null))
        assertEquals("play", told.last())
    }

    @Test
    fun `opening the app doesn't press anything there`() = runTest(UnconfinedTestDispatcher()) {
        val tvs = unseen()
        tvs.open(tvs.found()).openApp()
        ways.link!!.channel.send(playing("bbbbbbbbbbb", state = TvProgress.State.Paused))
        assertEquals(listOf("open"), told)
    }

    @Test
    fun `is connected to again if it was cut off in the middle of a video`() = runTest(UnconfinedTestDispatcher()) {
        val tvs = unseen()
        val control = tvs.open(tvs.found())
        control.openApp()
        ways.link!!.channel.send(playing("bbbbbbbbbbb", 10_000))
        val cut = ways.link!!
        ways.link = FakeLink()
        cut.channel.close(IOException())
        advanceTimeBy(5_000)
        assertEquals("the same connection goes on", 1, ways.connected)
        assertEquals(1, ways.resumed)
        assertEquals(TvProgress.State.Playing, control.state.value.playing?.progress?.state)
    }

    /** What SmartTube plays from 10 seconds on, with the remote control left and the app closed since then. */
    private suspend fun TestScope.left(): TvRepository {
        val before = unseen()
        before.open(before.found()).openApp()
        ways.link!!.channel.send(playing("bbbbbbbbbbb", 10_000))
        before.close()
        advanceTimeBy(20_000)
        assertNull(before.control.value)
        assertFalse("SmartTube tells nothing once nobody is connected", "close" in told)
        told.clear()
        ways.link = FakeLink()
        return repository(backgroundScope)
    }

    @Test
    fun `what plays there is shown when the remote control is opened again, without SmartTube being asked`() = runTest(UnconfinedTestDispatcher()) {
        val tvs = left()
        val control = tvs.open(tvs.found())
        val playing = control.state.value.playing!!
        assertEquals(TvProgress.State.Playing, playing.progress.state)
        assertEquals(30_000L, playing.positionMs(currentTime))
        assertFalse(control.state.value.isWaiting)
        advanceTimeBy(5_000)
        assertEquals(1, ways.connected)
        assertEquals(emptyList<String>(), told)
        ways.link!!.channel.send(TvEvent.Progress(TvProgress(TvProgress.State.Paused, 20_000, 100_000)))
        assertEquals("as it was told meanwhile", 20_000L, control.state.value.playing?.positionMs(currentTime))
        assertEquals(TvProgress.State.Paused, control.state.value.playing?.progress?.state)
        control.playPause()
        assertEquals(listOf("play"), told)
    }

    @Test
    fun `the app there can be opened over the connection that was left`() = runTest(UnconfinedTestDispatcher()) {
        val tvs = left()
        val control = tvs.open(tvs.found())
        control.openApp()
        assertEquals(listOf("open"), told)
        assertEquals(1, ways.connected)
    }

    @Test
    fun `it can be left and gone on with again and again`() = runTest(UnconfinedTestDispatcher()) {
        val tvs = left()
        repeat(3) {
            val control = tvs.open(tvs.found())
            assertEquals(TvProgress.State.Playing, control.state.value.playing?.progress?.state)
            tvs.close()
            advanceTimeBy(1_000)
        }
        assertEquals(3, ways.resumed)
        assertEquals(1, ways.connected)
        assertEquals(emptyList<String>(), told)
    }

    @Test
    fun `once YouTube has forgotten the connection it waits for the user`() = runTest(UnconfinedTestDispatcher()) {
        val tvs = left()
        ways.hasForgotten = true
        val control = tvs.open(tvs.found())
        advanceTimeBy(60_000)
        assertTrue(control.state.value.isWaiting)
        assertEquals("bbbbbbbbbbb", control.state.value.playing?.video?.id)
        assertEquals("it's asked only once", 1, ways.resumed)
        assertEquals(1, ways.connected)
        control.playPause()
        assertEquals(2, ways.connected)
    }

    /** With nobody to tell what's on any more, see [left]. */
    private suspend fun TestScope.forgotten(): TvControl {
        val tvs = left()
        ways.hasForgotten = true
        return tvs.open(tvs.found())
    }

    @Test
    fun `asked what's on, it tells without anything being played or paused`() {
        for (state in listOf(TvProgress.State.Playing, TvProgress.State.Paused)) runTest(UnconfinedTestDispatcher()) {
            told.clear()
            ways.hasForgotten = false
            ways.link = FakeLink()
            val control = forgotten()
            assertTrue(control.state.value.isUnknown)
            control.ask()
            assertFalse(control.state.value.isUnknown)
            ways.link!!.channel.send(playing("ccccccccccc", 10_000, state))
            assertEquals("ccccccccccc", control.state.value.playing?.video?.id)
            assertEquals(state, control.state.value.playing?.progress?.state)
            advanceTimeBy(10_000)
            assertEquals(emptyList<String>(), told)
            control.playPause()
            assertEquals(if (state == TvProgress.State.Playing) "pause" else "play", told.single())
        }
    }

    @Test
    fun `asked while no video is open there, the last one can be played`() {
        // SmartTube may tell that there's none, or only how loud it is.
        for (isTold in listOf(true, false)) runTest(UnconfinedTestDispatcher()) {
            told.clear()
            ways.hasForgotten = false
            ways.link = FakeLink()
            val control = forgotten()
            control.ask()
            ways.link!!.channel.send(if (isTold) TvEvent.NowPlaying(null, null) else TvEvent.Volume(40, isMuted = false))
            advanceTimeBy(5_000)
            assertEquals(emptyList<String>(), told)
            assertEquals("bbbbbbbbbbb", control.state.value.playing?.video?.id)
            assertTrue(control.state.value.isNothingOpen)
            control.playPause()
            assertEquals("play bbbbbbbbbbb 10000", told.single())
            ways.link!!.channel.send(playing("bbbbbbbbbbb", 30_000))
            assertFalse(control.state.value.isNothingOpen)
            control.playPause()
            assertEquals("pause", told.last())
        }
    }

    @Test
    fun `what only plays since SmartTube came to the front is paused again`() = runTest(UnconfinedTestDispatcher()) {
        val control = forgotten()
        control.ask()
        // As it tells it from behind the home screen.
        ways.link!!.channel.send(TvEvent.NowPlaying("bbbbbbbbbbb", TvProgress(TvProgress.State.Paused, 0, 0)))
        advanceTimeBy(500)
        ways.link!!.channel.send(playing("bbbbbbbbbbb", 30_000))
        assertEquals(listOf("pause"), told)
        assertEquals(TvProgress.State.Paused, control.state.value.playing?.progress?.state)
        ways.link!!.channel.send(playing("bbbbbbbbbbb", 30_000))
        assertEquals("whoever plays it then means it", listOf("pause"), told)
    }

    @Test
    fun `it plays if the user wants it to right after it was asked, or somebody does there later`() = runTest(UnconfinedTestDispatcher()) {
        val control = forgotten()
        control.ask()
        ways.link!!.channel.send(playing("bbbbbbbbbbb", 30_000, TvProgress.State.Paused))
        control.playPause()
        ways.link!!.channel.send(playing("bbbbbbbbbbb", 30_000))
        assertEquals(listOf("play"), told)
        control.playPause()
        advanceTimeBy(10_000)
        ways.link!!.channel.send(playing("bbbbbbbbbbb", 30_000))
        assertEquals(listOf("play", "pause"), told)
    }

    @Test
    fun `asked while SmartTube is closed, it isn't opened before it's to play`() = runTest(UnconfinedTestDispatcher()) {
        val control = forgotten()
        ways.link = FakeLink(isTvThere = false)
        control.ask()
        advanceTimeBy(10_000)
        assertFalse("open" in told)
        assertTrue(control.state.value.isNothingOpen)
        assertFalse(control.state.value.isUnknown)
        control.playPause()
        assertTrue("open" in told)
    }

    @Test
    fun `nothing is left open where Android there tells what's on the screen`() = runTest(UnconfinedTestDispatcher()) {
        val tvs = linked("org.smarttube.stable")
        tvs.open(tvs.found())
        ways.link!!.channel.send(playing("bbbbbbbbbbb", 10_000))
        tvs.close()
        advanceTimeBy(1_000)
        assertTrue("close" in told)
        assertNull(tvs.state.value.saved.single().left)
    }

    @Test
    fun `isn't connected to while it shows another app`() = runTest(UnconfinedTestDispatcher()) {
        val tvs = linked("com.netflix.ninja")
        val control = tvs.open(tvs.found())
        advanceTimeBy(60_000)
        assertEquals(0, ways.connected)
        assertTrue(control.state.value.takesArrows)
        control.press(TvKey.Home)
        control.playPause()
        assertEquals(listOf("full Home", "full PlayPause"), told)
        // Opened there by its own remote control.
        ways.full!!.state.value = app("org.smarttube.stable")
        advanceTimeBy(100)
        assertEquals(1, ways.connected)
        ways.link!!.channel.send(playing("bbbbbbbbbbb", 10_000))
        assertEquals("bbbbbbbbbbb", control.state.value.playing?.video?.id)
        assertEquals(listOf("full Home", "full PlayPause"), told)
    }

    @Test
    fun `isn't connected to on the home screen either, nor while it's off`() = runTest(UnconfinedTestDispatcher()) {
        val tvs = linked(null)
        tvs.open(tvs.found())
        advanceTimeBy(60_000)
        ways.full!!.state.value = app("org.smarttube.stable", isOn = false)
        advanceTimeBy(60_000)
        assertEquals(0, ways.connected)
    }

    @Test
    fun `the last video stays paused while another app is open`() = runTest(UnconfinedTestDispatcher()) {
        val tvs = linked("org.smarttube.stable")
        val control = tvs.open(tvs.found())
        ways.link!!.channel.send(playing("bbbbbbbbbbb", 10_000))
        advanceTimeBy(5_000)
        ways.full!!.state.value = app("com.netflix.ninja")
        advanceTimeBy(5_000)
        // Told of what goes on behind it.
        ways.link!!.channel.send(TvEvent.Progress(TvProgress(TvProgress.State.Playing, 20_000, 100_000)))
        val left = control.state.value.playing!!
        assertEquals(TvProgress.State.Paused, left.progress.state)
        assertEquals(15_000L, left.positionMs(currentTime))
        told.clear()
        control.playPause()
        control.next()
        control.seekTo(0)
        assertEquals(listOf("full PlayPause"), told)
        assertEquals(15_000L, control.takeBack()!!.second)
        assertEquals("nothing is paused there", listOf("full PlayPause"), told)
        ways.full!!.state.value = app("org.smarttube.stable")
        assertEquals("as it's there now", TvProgress.State.Playing, control.state.value.playing?.progress?.state)
    }

    @Test
    fun `nothing is told to the app while Android there is being connected to anew`() = runTest(UnconfinedTestDispatcher()) {
        val tvs = linked("org.smarttube.stable")
        val control = tvs.open(tvs.found())
        ways.link!!.channel.send(playing("bbbbbbbbbbb", 10_000))
        val full = ways.full!!
        full.state.value = app("com.netflix.ninja")
        ways.full = FakeFull().apply { state.value = app("com.netflix.ninja") }
        full.lost.complete(Unit)
        assertNull(control.state.value.full)
        assertFalse(control.state.value.isAppSeen)
        control.playPause()
        control.next()
        control.press(TvKey.Up)
        assertEquals(emptyList<String>(), told)
        advanceTimeBy(5_000)
        control.playPause()
        assertEquals(listOf("full PlayPause"), told)
    }

    @Test
    fun `a home screen without a name is another app as well`() = runTest(UnconfinedTestDispatcher()) {
        val tvs = linked("org.smarttube.stable")
        val control = tvs.open(tvs.found())
        ways.link!!.channel.send(playing("bbbbbbbbbbb", 10_000))
        ways.full!!.state.value = app(null)
        control.playPause()
        assertEquals(listOf("full PlayPause"), told)
    }

    @Test
    fun `the last video is known when the remote control is opened again`() = runTest(UnconfinedTestDispatcher()) {
        val tvs = linked("org.smarttube.stable")
        tvs.open(tvs.found())
        ways.link!!.channel.send(playing("bbbbbbbbbbb", 10_000))
        tvs.close()
        advanceTimeBy(1_000)
        ways.full!!.state.value = app("com.netflix.ninja")
        val again = tvs.open(tvs.found())
        assertEquals("bbbbbbbbbbb", again.state.value.playing?.video?.id)
        assertEquals(TvProgress.State.Paused, again.state.value.playing?.progress?.state)
    }

    @Test
    fun `a text is only written where it's waited for`() = runTest(UnconfinedTestDispatcher()) {
        val tvs = linked("org.smarttube.stable")
        val control = tvs.open(tvs.found())
        val full = ways.full!!
        assertTrue(control.write("a"))
        full.hasField = false
        full.hasSearch = true
        assertTrue("its search is opened", control.write("b"))
        assertEquals(listOf("write a", "full Search", "write b"), told)
        told.clear()
        full.hasField = false
        full.state.value = app("com.netflix.ninja")
        assertFalse(control.write("c"))
        assertEquals("the assistant isn't called", emptyList<String>(), told)
    }

    @Test
    fun `is called what the user calls it`() = test { tvs ->
        val tv = tvs.found()
        tvs.rename(tv, "  Grandma's ")
        assertEquals("Grandma's", tvs.found().title)
        val again = repository(backgroundScope)
        assertEquals("Grandma's", again.found().title)
        val control = again.open(again.found())
        again.rename(control.tv, "")
        assertEquals("Living room", control.state.value.tv.title)
        assertEquals("Living room", again.found().title)
        again.rename(control.tv, "Living room")
        assertNull("it goes on with the TV's own name", control.tv.ownName)
    }

    @Test
    fun `stays connected while a video is watched along with it`() = test { tvs ->
        val control = tvs.opened()
        tvs.keepAlong(control)
        tvs.close()
        advanceTimeBy(10_000)
        assertEquals(control, tvs.control.value)
        tvs.keepAlong(null)
        advanceTimeBy(10_000)
        assertNull(tvs.control.value)
    }

    private inner class FakePhone(private val scope: TestScope) : TvAlong.Phone {
        val done = mutableListOf<String>()
        private var fromMs = 0L
        private var atMs = 0L
        override var videoId: String? = null
        override var isPlaying = false
        override var isReady = true
        override val positionMs get() = if (isPlaying) fromMs + scope.currentTime - atMs else fromMs
        override fun open(video: Video, positionMs: Long) {
            videoId = video.id
            be(positionMs, isPlaying = true)
            done += "open ${video.id} $positionMs"
        }
        override fun play() { be(positionMs, isPlaying = true); done += "play" }
        override fun pause() { be(positionMs, isPlaying = false); done += "pause" }
        override fun seekTo(positionMs: Long) { be(positionMs, isPlaying); done += "seek $positionMs" }
        fun be(positionMs: Long, isPlaying: Boolean) {
            fromMs = positionMs
            atMs = scope.currentTime
            this.isPlaying = isPlaying
        }
    }

    @Test
    fun `the phone follows the TV`() = test { tvs ->
        val control = tvs.opened()
        val events = ways.link!!.channel
        events.send(playing("bbbbbbbbbbb", 10_000))
        val phone = FakePhone(this)
        val following = backgroundScope.launch { TvAlong(control, phone) { currentTime }.follow() }
        advanceTimeBy(20_000)
        assertEquals(listOf("open bbbbbbbbbbb 10000"), phone.done)
        events.send(TvEvent.Progress(TvProgress(TvProgress.State.Paused, 30_000, 100_000)))
        assertEquals("pause", phone.done[1])
        assertFalse(phone.isPlaying)
        events.send(TvEvent.Progress(TvProgress(TvProgress.State.Playing, 60_000, 100_000)))
        assertEquals("seek 60000", phone.done.last())
        assertTrue(phone.isPlaying)
        events.send(playing("ccccccccccc", 0))
        assertEquals("open ccccccccccc 0", phone.done.last())
        phone.videoId = "another"
        advanceTimeBy(2_000)
        assertFalse(following.isActive)
        assertEquals("open ccccccccccc 0", phone.done.last())
    }

    @Test
    fun `a pause on the phone is the user's, and it catches up after it`() = test { tvs ->
        val control = tvs.opened()
        ways.link!!.channel.send(playing("bbbbbbbbbbb", 10_000))
        val phone = FakePhone(this)
        backgroundScope.launch { TvAlong(control, phone) { currentTime }.follow() }
        advanceTimeBy(2_000)
        phone.be(phone.positionMs, isPlaying = false)
        advanceTimeBy(10_000)
        assertFalse(phone.isPlaying)
        phone.be(phone.positionMs, isPlaying = true)
        advanceTimeBy(1_500)
        assertEquals("seek", phone.done.last().substringBefore(' '))
        assertEquals(control.state.value.playing!!.positionMs(currentTime), phone.positionMs)
    }

    @Test
    fun `the phone stops once the TV shows something else, and for good once it's left`() = runTest(UnconfinedTestDispatcher()) {
        val tvs = linked("org.smarttube.stable")
        val control = tvs.open(tvs.found())
        ways.link!!.channel.send(playing("bbbbbbbbbbb", 10_000))
        val phone = FakePhone(this)
        val following = backgroundScope.launch { TvAlong(control, phone) { currentTime }.follow() }
        ways.full!!.state.value = app("com.netflix.ninja")
        assertFalse(phone.isPlaying)
        ways.full!!.state.value = app("org.smarttube.stable")
        assertTrue(phone.isPlaying)
        tvs.close()
        advanceTimeBy(3_000)
        assertFalse(phone.isPlaying)
        assertFalse(following.isActive)
    }
}
