package io.github.youtopia.tv

import android.util.Log
import io.github.youtopia.data.Video
import io.github.youtopia.data.safeDescription
import java.io.IOException
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The remote control of one TV, from when it's opened until it's left: by YouTube's way, or SmartTube's, and by Android's
 * as well if that's been linked.
 *
 * To be used on the main thread.
 *
 * @param near where it is in the home network, null while it isn't found there
 * @param now the time by a clock that only goes forward
 */
class TvControl internal constructor(
    tv: KnownTv,
    private val scope: CoroutineScope,
    private val ways: TvWays,
    private val near: () -> NearTv?,
    private val about: suspend (videoId: String) -> Video?,
    private val now: () -> Long,
    /** By the ids of the TVs: how loud they were before they were muted. Outlives the remote control. */
    private val beforeMute: MutableMap<String, Float>,
    private val onChange: ((KnownTv) -> KnownTv) -> Unit,
) {
    enum class Connection { Coming, There, Absent }

    /** @property atMs when it was so */
    data class Playing(val video: Video, val progress: TvProgress, val atMs: Long) {
        /** The TV only tells it when something changes. */
        fun positionMs(now: Long): Long {
            val passed = if (progress.state == TvProgress.State.Playing) now - atMs else 0
            return (progress.positionMs + passed).let { if (progress.durationMs > 0) it.coerceAtMost(progress.durationMs) else it }
        }
    }

    /**
     * @property connection to YouTube or SmartTube
     * @property full what Android there tells, null if it isn't connected
     * @property canLinkFull whether it could be
     * @property isSending whether a video is on its way
     * @property volume from 0 to 1, null if it isn't known
     */
    data class State(
        val tv: KnownTv,
        val connection: Connection = Connection.Coming,
        val full: FullState? = null,
        val canLinkFull: Boolean = false,
        val isSending: Boolean = false,
        val playing: Playing? = null,
        val volume: Float? = null,
        val isMuted: Boolean = false,
        val isAdOn: Boolean = false,
        val hasPrevious: Boolean = true,
        val hasNext: Boolean = true,
    ) {
        val isOn: Boolean get() = full?.isOn != false
        val takesArrows: Boolean get() = full != null || connection == Connection.There && tv.takesArrows
    }

    private val _state = MutableStateFlow(State(tv))
    val state: StateFlow<State> = _state.asStateFlow()
    val tv: KnownTv get() = _state.value.tv
    private val _problems = Channel<Problem>(capacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** For one listener. */
    val problems: Flow<Problem> = _problems.receiveAsFlow()

    enum class Problem { NotSent }

    /** Whether to stay connected once there's nothing more to send. */
    internal var isWanted = true
        set(value) {
            field = value
            if (value) leaving?.cancel()
        }
    private var link: TvLink? = null
    private var fullLink: FullLink? = null
    private var toSend: Pair<Video, Long>? = null
    private var isToOpen = false
    private var connecting: Job? = null
    private var sending: Job? = null
    private var leaving: Job? = null
    private var linkingFull: Job? = null

    internal val job: Job = scope.launch(start = CoroutineStart.LAZY) {
        connecting = launch { stayConnected() }
        linkingFull = launch { stayFull() }
    }

    init {
        // Not before it's known here.
        job.start()
    }

    private suspend fun stayConnected() {
        while (true) {
            try {
                val link = connect()
                if (link != null) coroutineScope {
                    this@TvControl.link = link
                    _state.update { it.copy(connection = Connection.There) }
                    val sent = launch { sendWaiting() }
                    val asked = launch {
                        // SmartTube doesn't tell it anew after a phone that was cut off. Asked, it also shows it on the TV.
                        delay(VOLUME_TOLD_MS.milliseconds)
                        if (tv.isSmartTube && state.value.volume == null) tell { it.changeVolume(0) }
                    }
                    link.events.collect(::take)
                    sent.cancel()
                    asked.cancel()
                }
            } catch (e: IOException) {
                Log.w(TAG, "Lost: ${e.safeDescription}")
            } finally {
                val left = link
                link = null
                // While it's being cancelled as well.
                withContext(NonCancellable) { left?.close() }
            }
            _state.update { it.copy(connection = Connection.Absent, playing = null, isAdOn = false) }
            delay(AGAIN_MS.milliseconds)
        }
    }

    /** @return null if the app on the TV isn't open, and can't be opened from here */
    private suspend fun connect(): TvLink? {
        tv.lounge?.let { lounge ->
            val link = ways.connect(Tv(lounge, tv.name))
            if (link?.isTvThere == true) return link
            link?.close()
        }
        // Not by itself once it's known: the TV may be busy with something else.
        val near = near() ?: return null
        if (toSend == null && !isToOpen && tv.lounge != null) return null
        isToOpen = false
        val opened = ways.open(near) ?: return null
        change { it.copy(lounge = opened.id) }
        return ways.connect(opened)
    }

    private fun take(event: TvEvent) {
        when (event) {
            is TvEvent.NowPlaying -> takeVideo(event)
            is TvEvent.Progress -> _state.update { state ->
                // An ad has a time of its own.
                if (event.progress.state == TvProgress.State.Ad) state else state.copy(playing = state.playing?.copy(progress = event.progress, atMs = now()))
            }
            is TvEvent.Volume -> _state.update { if (it.full.let { full -> full != null && full.maxVolume > 0 }) it else it.copy(volume = event.percent / 100f, isMuted = event.isMuted) }
            is TvEvent.Neighbours -> _state.update { it.copy(hasPrevious = event.hasPrevious, hasNext = event.hasNext) }
            is TvEvent.Ad -> {
                _state.update { it.copy(isAdOn = event.isOn) }
                if (event.isOn && event.canSkip) tell { it.skipAd() }
            }
            TvEvent.Gone -> Unit
        }
    }

    private fun takeVideo(event: TvEvent.NowPlaying) {
        val id = event.videoId ?: return _state.update { it.copy(playing = null) }
        val progress = event.progress ?: TvProgress(TvProgress.State.Loading, 0, 0)
        val old = _state.value.playing?.video?.takeIf { it.id == id } ?: toSend?.first?.takeIf { it.id == id }
        _state.update { it.copy(playing = Playing(old ?: Video(id, title = ""), progress, now())) }
        if (id == toSend?.first?.id) {
            toSend = null
            _state.update { it.copy(isSending = false) }
            // It stays paused if it was, with the same video there.
            if (progress.state == TvProgress.State.Paused) tell { it.play() }
        }
        if (old?.title.isNullOrBlank()) job.child {
            val video = about(id) ?: return@child
            _state.update { if (it.playing?.video?.id == id) it.copy(playing = it.playing.copy(video = video)) else it }
        }
    }

    /** Opens SmartTube, or YouTube, on the TV. */
    fun openApp() {
        isToOpen = true
        if (_state.value.full?.isOn == false) press(TvKey.WakeUp)
        // It's connected even with another app over it.
        val near = near()
        if (link != null && near != null) job.child { quietly { ways.open(near) } } else hurry()
    }

    /** Rather than to wait until it's tried again. */
    private fun hurry() {
        if (_state.value.connection != Connection.Absent) return
        _state.update { it.copy(connection = Connection.Coming) }
        connecting?.cancel()
        connecting = job.child { stayConnected() }
    }

    private suspend fun sendWaiting() {
        val (video, positionMs) = toSend ?: return
        try {
            link?.play(video.id, positionMs)
        } catch (e: IOException) {
            Log.w(TAG, "Not told: ${e.safeDescription}")
        }
    }

    internal fun send(video: Video, positionMs: Long) {
        toSend = video to positionMs
        _state.update { it.copy(isSending = true) }
        sending?.cancel()
        sending = job.child {
            if (fullLink?.state?.value?.isOn == false) press(TvKey.WakeUp)
            hurry()
            launch { sendWaiting() }
            val isTaken = withTimeoutOrNull(TAKEN_MS.milliseconds) { state.first { !it.isSending } } != null
            if (isTaken) return@child
            toSend = null
            _state.update { it.copy(isSending = false) }
            _problems.trySend(Problem.NotSent)
        }
    }

    /** Leaves once there's nothing more to send. */
    internal fun leave() {
        isWanted = false
        leaving?.cancel()
        leaving = scope.launch {
            state.first { !it.isSending }
            // A pause right before the end still has to arrive.
            withTimeoutOrNull(TOLD_MS.milliseconds) { telling?.join() }
            job.cancelAndJoin()
        }
    }

    private suspend fun stayFull() {
        val address = tv.inetAddress ?: return
        while (true) {
            val fingerprint = tv.fingerprint
            if (fingerprint == null) {
                val canLink = ways.takesFull(address)
                _state.update { it.copy(canLinkFull = canLink) }
                return
            }
            try {
                val full = ways.connectFull(address, fingerprint)
                if (full == null) {
                    // It has been forgotten there.
                    change { it.copy(fingerprint = null) }
                    continue
                }
                fullLink = full
                coroutineScope {
                    launch { full.state.collect(::takeFull) }
                    if (toSend != null && !full.state.value.isOn) launch { full.press(TvKey.WakeUp) }
                    full.stay()
                }
            } catch (e: IOException) {
                Log.w(TAG, "Lost Android: ${e.safeDescription}")
            } finally {
                fullLink = null
                _state.update { it.copy(full = null) }
            }
            delay(AGAIN_MS.milliseconds)
        }
    }

    private fun takeFull(full: FullState) {
        _state.update {
            if (full.maxVolume > 0) it.copy(full = full, volume = full.volume.toFloat() / full.maxVolume, isMuted = full.isMuted) else it.copy(full = full)
        }
        val app = full.app ?: return
        if (tv.apps.firstOrNull() != app) change { known -> known.copy(apps = (listOf(app) + known.apps.filter { it != app }).take(MAX_APPS)) }
    }

    /** Has the TV show a code. Fails with an [IOException] if it doesn't answer. */
    suspend fun linkFull(): FullRemote.Linking = ways.linkFull(tv.inetAddress ?: throw IOException("Not at home"))

    /** @param fingerprint what [FullRemote.Linking.finish] gave */
    fun onFullLinked(fingerprint: String) {
        change { it.copy(fingerprint = fingerprint) }
        linkingFull?.cancel()
        linkingFull = job.child { stayFull() }
    }

    fun press(key: TvKey) {
        val full = fullLink
        if (full != null) job.child { quietly { full.press(key) } } else tell { it.press(key) }
    }

    fun playPause() {
        val playing = _state.value.playing ?: return press(TvKey.PlayPause)
        val isPlaying = playing.progress.state.let { it == TvProgress.State.Playing || it == TvProgress.State.Loading }
        // Not to wait for the TV to say so.
        become(playing, playing.progress.copy(state = if (isPlaying) TvProgress.State.Paused else TvProgress.State.Playing, positionMs = playing.positionMs(now())))
        tell { if (isPlaying) it.pause() else it.play() }
    }

    fun seekTo(positionMs: Long) {
        val playing = _state.value.playing ?: return
        val to = positionMs.coerceIn(0, playing.progress.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE)
        become(playing, playing.progress.copy(positionMs = to))
        tell { it.seekTo(to) }
    }

    fun seekBy(ms: Long) {
        seekTo((_state.value.playing ?: return).positionMs(now()) + ms)
    }

    private fun become(playing: Playing, progress: TvProgress) = _state.update { it.copy(playing = playing.copy(progress = progress, atMs = now())) }

    fun next() = tell { it.next() }

    fun previous() = tell { it.previous() }

    /** @param language like "en", null for none */
    fun setSubtitles(language: String?) {
        val videoId = _state.value.playing?.video?.id ?: return
        tell { it.setSubtitles(videoId, language) }
    }

    /** @param volume from 0 to 1 */
    fun setVolume(volume: Float) {
        val full = fullLink
        val told = _state.value.full
        _state.update { it.copy(volume = volume) }
        if (link != null) return tell { it.setVolume((volume * 100).roundToInt()) }
        if (full == null || told == null || told.maxVolume <= 0) return
        // There are only the buttons.
        val steps = (volume * told.maxVolume).roundToInt() - told.volume
        job.child { quietly { repeat(kotlin.math.abs(steps)) { full.press(if (steps > 0) TvKey.VolumeUp else TvKey.VolumeDown) } } }
    }

    /** The buttons at the side of the phone. */
    fun stepVolume(isUp: Boolean) {
        if (fullLink != null) return press(if (isUp) TvKey.VolumeUp else TvKey.VolumeDown)
        val volume = _state.value.volume ?: return tell { it.changeVolume(if (isUp) 5 else -5) }
        setVolume((volume + if (isUp) VOLUME_STEP else -VOLUME_STEP).coerceIn(0f, 1f))
    }

    fun toggleMute() {
        if (fullLink != null) return press(TvKey.Mute)
        val volume = _state.value.volume ?: return
        val id = _state.value.tv.id
        if (volume > 0) beforeMute[id] = volume
        setVolume(if (volume > 0) 0f else beforeMute[id] ?: SOME_VOLUME)
    }

    /** @return whether the TV has listened, see [FullLink.speak] */
    suspend fun speak(sound: Flow<ByteArray>): Boolean = try {
        fullLink?.speak(sound) == true
    } catch (e: IOException) {
        Log.w(TAG, "Not heard: ${e.safeDescription}")
        false
    }

    fun write(text: String) {
        val full = fullLink ?: return
        job.child { quietly { full.write(text) } }
    }

    /** See [FullLink.open]. */
    fun openThere(link: String) {
        val full = fullLink ?: return
        job.child { quietly { full.open(link) } }
    }

    /** What's on, and where it is now, for the phone to go on with. The TV stops. */
    fun takeBack(): Pair<Video, Long>? {
        val playing = _state.value.playing ?: return null
        val position = playing.positionMs(now())
        tell { it.pause() }
        become(playing, playing.progress.copy(state = TvProgress.State.Paused, positionMs = position))
        return playing.video to position
    }

    /** The last one. They go in order. */
    private var telling: Job? = null

    private fun tell(command: suspend (TvLink) -> Unit) {
        val link = link ?: return
        telling = job.child { quietly { command(link) } }
    }

    /** If it's been lost, the state tells it soon. */
    private suspend fun quietly(command: suspend () -> Unit) = try {
        command()
    } catch (e: IOException) {
        Log.w(TAG, "Not told: ${e.safeDescription}")
        Unit
    }

    private fun change(change: (KnownTv) -> KnownTv) {
        _state.update { it.copy(tv = change(it.tv)) }
        onChange(change)
    }

    /** Runs as long as this at most. */
    private fun Job.child(block: suspend CoroutineScope.() -> Unit): Job = CoroutineScope(scope.coroutineContext + this).launch(block = block)

    private companion object {
        const val SOME_VOLUME = 0.2f
        const val TAG = "Tv"
        const val AGAIN_MS = 2_000L
        const val VOLUME_TOLD_MS = 1_500L
        const val TOLD_MS = 3_000L

        /** One that's asleep has to wake up first. */
        const val TAKEN_MS = 25_000L
        const val VOLUME_STEP = 0.05f
        const val MAX_APPS = 12
    }
}
