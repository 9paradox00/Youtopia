package io.github.youtopia.tv

import java.io.IOException
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray

/** What YouTube, or SmartTube, on a TV can be told while the phone is connected to it. All of it fails with an [IOException] once it isn't. */
interface TvLink {
    /** Whether the app on the TV is open: YouTube lets one connect even if it isn't. */
    val isTvThere: Boolean

    /** All that the TV tells, until it's gone or this is cancelled. For one listener. Fails if YouTube can't be reached. */
    val events: Flow<TvEvent>

    suspend fun play(videoId: String, positionMs: Long = 0)
    suspend fun play()
    suspend fun pause()
    suspend fun seekTo(positionMs: Long)
    suspend fun next()
    suspend fun previous()

    /** @param percent of the loudest */
    suspend fun setVolume(percent: Int)

    /** By so many percent. The TV then tells how loud it is, so 0 asks for that. */
    suspend fun changeVolume(by: Int)
    suspend fun skipAd()

    /** Of [videoId], which is on. @param language like "en", null for none */
    suspend fun setSubtitles(videoId: String, language: String?)

    /** Only those that a remote control for YouTube has: the arrows, [TvKey.Select] and [TvKey.Back]. */
    suspend fun press(key: TvKey)

    /** The TV goes on playing. */
    suspend fun close()
}

/** See [TvRemote.connect]. @param first what the TV's been told of right away */
class TvSession internal constructor(private val open: (url: String) -> HttpURLConnection, private val common: Map<String, String>, first: String) : TvLink {
    private var sessionId = ""
    private var secondId = ""
    @Volatile private var lastEvent = 0
    private val atFirst: List<TvEvent>
    override var isTvThere = false
        private set

    /** The TV takes them in the order they're numbered in. */
    private val order = Mutex()
    private var commands = 0

    init {
        val reader = TvEventReader(StringReader(first))
        atFirst = generateSequence(reader::next).flatMap(::read).toList()
        if (sessionId.isEmpty() || secondId.isEmpty()) throw IOException("No session")
    }

    override val events: Flow<TvEvent> = channelFlow {
        atFirst.forEach { send(it) }
        var isGone = TvEvent.Gone in atFirst
        while (!isGone) {
            val connection = open("${TvRemote.LOUNGE}/bc/bind?" + (address() + mapOf("RID" to "rpc", "CI" to "0", "TYPE" to "xmlhttp")).encoded())
            connection.connectTimeout = CONNECT_MS
            // There's a sign of life every half a minute.
            connection.readTimeout = SILENCE_MS
            // Reading can't be interrupted otherwise.
            val end = launch(start = CoroutineStart.UNDISPATCHED) { try { awaitCancellation() } finally { connection.disconnect() } }
            try {
                val status = connection.responseCode
                if (status in ENDED) {
                    send(TvEvent.Gone)
                    break
                }
                if (status !in 200..299) throw IOException("HTTP status $status")
                val reader = TvEventReader(connection.inputStream.bufferedReader())
                while (!isGone) {
                    for (event in read(reader.next() ?: break)) {
                        send(event)
                        if (event == TvEvent.Gone) isGone = true
                    }
                }
            } catch (_: SocketTimeoutException) {
                // It goes on from the last event.
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                throw e
            } finally {
                end.cancel()
            }
        }
    }.flowOn(Dispatchers.IO)

    private fun read(list: JSONArray): List<TvEvent> = (0..<list.length()).mapNotNull { index ->
        val numbered = list.optJSONArray(index) ?: return@mapNotNull null
        lastEvent = maxOf(lastEvent, numbered.optInt(0))
        val event = numbered.optJSONArray(1) ?: return@mapNotNull null
        when (event.optString(0)) {
            "c" -> null.also { sessionId = event.optString(1) }
            "S" -> null.also { secondId = event.optString(1) }
            "loungeStatus" -> null.also { isTvThere = "\"LOUNGE_SCREEN\"" in event.optJSONObject(1)?.optString("devices").orEmpty() }
            else -> TvEvent.read(event)
        }
    }

    private fun address() = common + mapOf("SID" to sessionId, "gsessionid" to secondId, "AID" to lastEvent.toString())

    override suspend fun play(videoId: String, positionMs: Long) = tell("setPlaylist", "videoId" to videoId, "currentTime" to seconds(positionMs), "currentIndex" to "-1")

    override suspend fun play() = tell("play")

    override suspend fun pause() = tell("pause")

    override suspend fun seekTo(positionMs: Long) = tell("seekTo", "newTime" to seconds(positionMs))

    override suspend fun next() = tell("next")

    override suspend fun previous() = tell("previous")

    override suspend fun setVolume(percent: Int) = tell("setVolume", "volume" to percent.toString())

    override suspend fun changeVolume(by: Int) = tell("setVolume", "delta" to by.toString())

    override suspend fun skipAd() = tell("skipAd")

    override suspend fun setSubtitles(videoId: String, language: String?) = tell("setSubtitlesTrack", "videoId" to videoId, "languageCode" to language.orEmpty())

    override suspend fun press(key: TvKey) {
        val name = when (key) {
            TvKey.Up, TvKey.Down, TvKey.Left, TvKey.Right, TvKey.Back -> key.name.uppercase()
            TvKey.Select -> "ENTER"
            else -> return
        }
        tell("dpadCommand", "key" to name)
    }

    private fun seconds(ms: Long) = "${ms / 1000}.${(ms % 1000).toString().padStart(3, '0')}"

    /** Fails if YouTube can't be reached, or the TV is gone. */
    private suspend fun tell(command: String, vararg parameters: Pair<String, String>) = order.withLock {
        val number = commands++
        val fields = mapOf("count" to "1", "ofs" to number.toString(), "req0__sc" to command) + parameters.associate { (name, value) -> "req0_$name" to value }
        runInterruptible(Dispatchers.IO) { open.post(bind(number), fields) }.check()
    }

    override suspend fun close(): Unit = order.withLock {
        try {
            val fields = mapOf("ui" to "", "TYPE" to "terminate", "clientDisconnectReason" to "MDX_SESSION_DISCONNECT_REASON_DISCONNECTED_BY_USER")
            runInterruptible(Dispatchers.IO) { open.post(bind(commands++), fields) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            // YouTube finds out by itself after a while.
        }
        Unit
    }

    /** The first request was the connection's own. */
    private fun bind(number: Int) = "${TvRemote.LOUNGE}/bc/bind?" + (address() + ("RID" to (number + 2).toString())).encoded()

    private companion object {
        const val CONNECT_MS = 10_000
        const val SILENCE_MS = 60_000

        /** Unknown, expired and gone. */
        val ENDED = setOf(400, 401, 404, 410)
    }
}
