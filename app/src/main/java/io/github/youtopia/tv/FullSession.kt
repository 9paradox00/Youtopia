package io.github.youtopia.tv

import java.io.IOException
import javax.net.ssl.SSLSocket
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The buttons of a remote control, by their numbers in Android. */
enum class TvKey(internal val code: Int) {
    Home(3), Back(4), Up(19), Down(20), Left(21), Right(22), Select(23), VolumeUp(24), VolumeDown(25), Power(26),
    PlayPause(85), Mute(164), WakeUp(224)
}

/**
 * What a TV tells its [FullRemote].
 *
 * @property volume of [maxVolume], which is 0 if the TV doesn't tell: the sound may be up to something else
 * @property app the one that's open, like "org.smarttube.stable"
 */
data class FullState(val isOn: Boolean = true, val volume: Int = 0, val maxVolume: Int = 0, val isMuted: Boolean = false, val app: String? = null)

/** While the phone is connected to a TV as its [FullRemote]. All of it fails with an [IOException] once it isn't. */
interface FullLink {
    val state: StateFlow<FullState>

    /** Stays connected until it's cancelled. */
    suspend fun stay(): Nothing
    suspend fun press(key: TvKey)

    /** Puts [text] where the TV waits for it. */
    suspend fun write(text: String)

    /** @param link of a page an app there opens, or of an app: "market://launch?id=" and its name */
    suspend fun open(link: String)
}

class FullSession private constructor(private val socket: SSLSocket) : FullLink {
    private val _state = MutableStateFlow(FullState())
    override val state: StateFlow<FullState> = _state.asStateFlow()
    private var features = PING or KEYS or TEXT or POWER or VOLUME or LINKS
    private var appCounter = 0
    private var fieldCounter = 0

    /** Until the TV is ready for the first button. */
    private fun begin() {
        while (!take(ProtoMessage.readDelimited(socket.inputStream))) Unit
    }

    override suspend fun stay(): Nothing = coroutineScope {
        // Reading can't be interrupted otherwise.
        launch(start = CoroutineStart.UNDISPATCHED) { try { awaitCancellation() } finally { close() } }
        withContext(Dispatchers.IO) { while (true) take(ProtoMessage.readDelimited(socket.inputStream)) }
        @Suppress("UNREACHABLE_CODE")
        throw IOException()
    }

    /** @return whether it has said that it's ready */
    private fun take(message: ProtoMessage): Boolean {
        message.message(1)?.let { configure ->
            features = features and configure.number(1)
            say {
                message(1) {
                    number(1, features).message(2) { number(3, 1).text(4, "1").text(5, "atvremote").text(6, "1.0.0") }
                }
            }
        }
        if (message.bytes(2) != null) say { message(2) { number(1, features) } }
        message.message(8)?.let { ping -> say { message(9) { number(1, ping.number(1)) } } }
        message.message(20)?.let { focused ->
            focused.message(1)?.let { app ->
                appCounter = app.number(1)
                _state.update { it.copy(app = app.text(12).ifEmpty { null }) }
            }
            focused.message(2)?.let { fieldCounter = it.number(1) }
        }
        message.message(22)?.message(2)?.let { fieldCounter = it.number(1) }
        message.message(50)?.let { sound ->
            _state.update { it.copy(volume = sound.number(7), maxVolume = sound.number(6), isMuted = sound.number(8) != 0) }
        }
        val start = message.message(40) ?: return false
        _state.update { it.copy(isOn = start.number(1) != 0) }
        return true
    }

    override suspend fun press(key: TvKey) = tell { message(10) { number(1, key.code).number(2, SHORT) } }

    override suspend fun write(text: String) = tell {
        message(21) {
            number(1, appCounter).number(2, fieldCounter).message(3) {
                number(1, 1).message(2) { number(1, text.length).number(2, text.length).text(3, text) }
            }
        }
    }

    override suspend fun open(link: String) = tell { message(90) { text(1, link) } }

    private suspend fun tell(write: ProtoWriter.() -> Unit) = withContext(Dispatchers.IO) { say(write) }

    @Synchronized
    private fun say(write: ProtoWriter.() -> Unit) = socket.outputStream.run {
        write(ProtoWriter().apply(write).delimited())
        flush()
    }

    fun close() = try { socket.close() } catch (_: IOException) {}

    internal companion object {
        private const val PING = 1
        private const val KEYS = 2
        private const val TEXT = 4
        private const val POWER = 32
        private const val VOLUME = 64
        private const val LINKS = 512
        private const val SHORT = 3

        fun begin(socket: SSLSocket) = FullSession(socket).apply {
            try {
                begin()
            } catch (e: Exception) {
                socket.close()
                throw e
            }
        }
    }
}
