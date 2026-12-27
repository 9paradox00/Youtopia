package io.github.youtopia.tv

import android.app.Application
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.youtubeapi.lounge.LoungeService
import com.liskovsoft.youtubeapi.lounge.models.commands.CommandItem
import io.github.youtopia.data.assumeLiveTests
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The TV here is the core's, which is what SmartTube on a TV is made of. Both reach each other through YouTube. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TvLiveTest {
    private val remote = TvRemote({ URL(it).openConnection() as HttpURLConnection }, "Телефон", "11111111-2222-4333-8444-555555555555")

    @Before
    fun setUp() {
        assumeLiveTests()
        GlobalPreferences.instance(RuntimeEnvironment.getApplication())
    }

    @Test
    fun wrongCodeIsNoTv() = runBlocking { assertNull(remote.link("000 000 000 000")) }

    @Test
    fun tvDoesWhatItIsTold() = runBlocking {
        val told = LinkedBlockingQueue<CommandItem>()
        val service = LoungeService.instance()
        val code = service.pairingCode
        thread(isDaemon = true) { service.startListening { told += it } }
        val tv = remote.link(code)!!
        println("TV: ${tv.name}")
        withTimeout(20_000) { while (!remote.isOn(tv)) kotlinx.coroutines.delay(500) }
        val session = remote.connect(tv)!!
        val events = Channel<TvEvent>(Channel.UNLIMITED)
        val listening = launch(Dispatchers.IO) { session.events.collect { println("EVENT $it"); events.send(it) } }

        fun next(type: String): CommandItem {
            while (true) {
                val item = told.poll(15, TimeUnit.SECONDS) ?: error("The TV wasn't told: $type")
                println("TOLD ${item.type}")
                if (item.type == type) return item
            }
        }
        session.play("aqz-KE-bpKQ", 61_500)
        val playlist = next(CommandItem.TYPE_SET_PLAYLIST).playlistParams
        assertEquals("aqz-KE-bpKQ", playlist.videoId)
        println("time ${playlist.currentTimeSec} index ${playlist.playlistIndex} list ${playlist.playlistId}")
        service.postStartPlaying("aqz-KE-bpKQ", 61_000, 634_000, 1)
        withTimeout(15_000) { while ((events.receive() as? TvEvent.NowPlaying)?.videoId != "aqz-KE-bpKQ") Unit }
        session.pause()
        next(CommandItem.TYPE_PAUSE)
        service.postStateChange(62_000, 634_000, 2)
        withTimeout(15_000) { while ((events.receive() as? TvEvent.Progress)?.progress != TvProgress(TvProgress.State.Paused, 62_000, 634_000)) Unit }
        session.seekTo(120_000)
        assertEquals("120", next(CommandItem.TYPE_SEEK_TO).seekToParams.newTimeSec.substringBefore('.'))
        session.setVolume(40)
        next(CommandItem.TYPE_SET_VOLUME)
        session.close()
        next(CommandItem.TYPE_REMOTE_DISCONNECTED)
        listening.cancel()
    }
}
