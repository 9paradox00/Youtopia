package io.github.youtopia.tv

import java.io.IOException
import javax.net.ssl.SSLSocket
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The buttons of a remote control, by their numbers in Android. */
enum class TvKey(internal val code: Int) {
    Home(3), Back(4), Up(19), Down(20), Left(21), Right(22), Select(23), VolumeUp(24), VolumeDown(25), Power(26), Enter(66), Delete(67),
    Search(84), PlayPause(85), Mute(164), WakeUp(224)
}

/**
 * What a TV tells its [FullRemote].
 *
 * @property volume of [maxVolume], which is 0 if the TV doesn't tell: the sound may be up to something else
 * @property takesVoice whether it has an assistant that can be spoken to
 * @property app the one that's open, like "org.smarttube.stable"
 */
data class FullState(val isOn: Boolean = true, val volume: Int = 0, val maxVolume: Int = 0, val isMuted: Boolean = false, val takesVoice: Boolean = false, val app: String? = null)

const val VOICE_HZ = 8_000

/** While the phone is connected to a TV as its [FullRemote]. All of it fails with an [IOException] once it isn't. */
interface FullLink {
    val state: StateFlow<FullState>

    /** Stays connected until it's cancelled. */
    suspend fun stay(): Nothing
    suspend fun press(key: TvKey)

    /**
     * Puts [text] where the TV waits for it, in place of what's there, and has it searched for.
     *
     * @return false if it waits for none: then nothing is pressed either, or whatever is chosen on the screen would be opened
     */
    suspend fun write(text: String): Boolean

    /**
     * What [sound] there is goes to the TV's assistant, until that's over.
     *
     * @param sound at [VOICE_HZ], one channel, 16 bits
     * @return whether the TV has listened
     */
    suspend fun speak(sound: Flow<ByteArray>): Boolean

    /** @param link of a page an app there opens, or of an app: "market://launch?id=" and its name */
    suspend fun open(link: String)
    fun close()
}

class FullSession private constructor(private val socket: SSLSocket) : FullLink {
    private val _state = MutableStateFlow(FullState())
    override val state: StateFlow<FullState> = _state.asStateFlow()
    private var features = PING or KEYS or TEXT or VOICE or POWER or VOLUME or LINKS
    private var appCounter = 0

    /** Where the TV waits for a text: which state of it that is, and what's there. */
    private val field = MutableStateFlow(0 to "")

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
            _state.update { it.copy(takesVoice = features and VOICE != 0) }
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
            focused.message(2)?.let(::takeField)
        }
        message.message(22)?.message(2)?.let(::takeField)
        message.message(50)?.let { sound ->
            _state.update { it.copy(volume = sound.number(7), maxVolume = sound.number(6), isMuted = sound.number(8) != 0) }
        }
        message.message(30)?.let { listening.trySend(it.number(1)) }
        val start = message.message(40) ?: return false
        _state.update { it.copy(isOn = start.number(1) != 0) }
        return true
    }

    override suspend fun press(key: TvKey) = tell { message(10) { number(1, key.code).number(2, SHORT) } }

    private fun takeField(message: ProtoMessage) {
        field.value = message.number(1) to message.text(2)
    }

    override suspend fun write(text: String): Boolean {
        // What's there would stay before it. What's sent before the TV has done the last thing is lost.
        repeat(field.value.second.length.coerceAtMost(MAX_WRITTEN)) { press(TvKey.Delete) }
        // Otherwise it couldn't be told from the same text left there before.
        if (!awaitField { it.isEmpty() }) return false
        put(text)
        if (!awaitField { text.trim().lowercase() in it.lowercase() }) return false
        press(TvKey.Enter)
        return true
    }

    /** By what number the TV has begun to listen. */
    private val listening = Channel<Int>(Channel.CONFLATED)

    override suspend fun speak(sound: Flow<ByteArray>): Boolean {
        listening.tryReceive()
        press(TvKey.Search)
        val id = withTimeoutOrNull(LISTENS_MS.milliseconds) { listening.receive() } ?: return false
        tell { message(30) { number(1, id) } }
        try {
            // Too small a part isn't taken, and too large a one ends it all.
            var waiting = ByteArray(0)
            sound.collect { part ->
                waiting += part
                if (waiting.size < VOICE_PART) return@collect
                val full = waiting
                waiting = ByteArray(0)
                say(id, full)
            }
            say(id, waiting.copyOf(VOICE_PART))
        } finally {
            withContext(NonCancellable) { tell { message(32) { number(1, id) } } }
        }
        return true
    }

    private suspend fun say(id: Int, sound: ByteArray) = tell { message(31) { number(1, id).bytes(2, sound) } }

    private suspend fun awaitField(isSo: (String) -> Boolean) = withTimeoutOrNull(FIELD_MS.milliseconds) { field.first { isSo(it.second) } } != null

    private suspend fun put(text: String) = tell {
        message(21) {
            number(1, appCounter).number(2, field.value.first).message(3) {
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

    override fun close() = socket.closeElsewhere()

    internal companion object {
        private const val PING = 1
        private const val KEYS = 2
        private const val TEXT = 4
        private const val VOICE = 8
        private const val POWER = 32
        private const val VOLUME = 64
        private const val LINKS = 512
        private const val SHORT = 3
        private const val LISTENS_MS = 2_000L

        /** Half a second. */
        private const val VOICE_PART = 8 * 1024
        private const val MAX_WRITTEN = 200
        private const val FIELD_MS = 1_500L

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
