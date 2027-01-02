package io.github.youtopia.tv

import android.util.Log
import io.github.youtopia.data.Video
import io.github.youtopia.data.WatchPosition
import io.github.youtopia.data.safeDescription
import java.io.IOException
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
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
    /** By the ids of the TVs as well, see [State.lowestVolume]. */
    private val lowestVolumes: MutableMap<String, Float>,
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

        /** As it was left at the time of [now]. */
        internal fun paused(now: Long) = if (progress.state == TvProgress.State.Paused) this else copy(progress = progress.copy(state = TvProgress.State.Paused, positionMs = positionMs(now)), atMs = now)
    }

    /**
     * @property connection to YouTube or SmartTube
     * @property full what Android there tells, null if it isn't connected
     * @property lastFull the last it has told, also while it's being connected to anew
     * @property canLinkFull whether it could be
     * @property isSending whether a video is on its way
     * @property playing what's on, or while the app there isn't to be seen, what was on before, paused
     * @property volume from 0 to 1, null if it isn't known
     * @property lowestVolume the least the app there can set: Android may keep 0 to itself, see [silence]
     * @property isNothingOpen whether no video was open there when the TV was asked. Then it's the last one that can be played.
     * @property isAsking whether the TV is being asked, and hasn't answered yet
     */
    data class State(
        val tv: KnownTv,
        val connection: Connection = Connection.Coming,
        val full: FullState? = null,
        val lastFull: FullState? = null,
        val canLinkFull: Boolean = false,
        val isSending: Boolean = false,
        val playing: Playing? = null,
        val volume: Float? = null,
        val lowestVolume: Float = 0f,
        val isMuted: Boolean = false,
        val isAdOn: Boolean = false,
        val hasPrevious: Boolean = true,
        val hasNext: Boolean = true,
        val isNothingOpen: Boolean = false,
        val isAsking: Boolean = false,
    ) {
        val isOn: Boolean get() = full?.isOn != false
        val isSilent: Boolean get() = isMuted || volume != null && volume <= lowestVolume

        /**
         * Whether YouTube, or SmartTube, is what the TV shows, as far as that's known: only the full remote tells of other
         * apps. If it isn't, it mustn't be told anything: SmartTube comes to the front for almost all of it.
         */
        val isAppSeen: Boolean get() = connection == Connection.There && tv.isOwnAppOpen(lastFull) != false

        /** Whether it's only connected to once the user wants something of it, as nobody tells if the TV shows something else. */
        val isWaiting: Boolean get() = connection == Connection.Absent && tv.isSmartTube && full == null && tv.isOwnAppOpen(lastFull) == null

        /** Whether the TV has to be asked before anything is paused or played: what's on may be another thing by now, see [ask]. */
        val isUnknown: Boolean get() = isWaiting && !isNothingOpen
        val takesArrows: Boolean get() = full != null || connection == Connection.There && tv.takesArrows
    }

    private val _state = MutableStateFlow(State(tv, lowestVolume = lowestVolumes[tv.id] ?: 0f, playing = tv.last?.let { Playing(it.video, TvProgress(TvProgress.State.Paused, it.positionMs, it.durationMs), atMs = 0) }))
    val state: StateFlow<State> = _state.asStateFlow()
    val tv: KnownTv get() = _state.value.tv
    private val _problems = Channel<Problem>(capacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** For one listener. */
    val problems: Flow<Problem> = _problems.receiveAsFlow()

    /** [Closed] is the app there, or it can't be reached. */
    enum class Problem { NotSent, Closed }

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

    /** Whether the user has asked for it to play, or to pause, before it was connected to. */
    private var isToPlay = false

    /** Whether the user wants to know what's on, see [ask]. */
    private var isToAsk = false
        set(value) {
            field = value
            _state.update { it.copy(isAsking = value) }
        }

    /** Whether it's the connection from before that goes on, see [resume]. */
    private var isResumed = false

    /** Whether the TV has told anything since it was connected to. */
    private var isHeard = false

    /** Whether it has been told anything since then. */
    private var isUsed = false

    /** When it was paused there as it was asked. If it plays a moment later, that's only since SmartTube came to the front. */
    private var foundPausedAtMs: Long? = null

    /** What the TV has told of, also while it shows another app. */
    private var told: Playing? = null
    private var wasAppSeen = false

    private var hasOpenedItself = false
    private var connecting: Job? = null
    private var sending: Job? = null
    private var leaving: Job? = null
    private var linkingFull: Job? = null

    internal val job: Job = scope.launch(start = CoroutineStart.LAZY) {
        connecting = launch { stayConnected() }
        linkingFull = launch { stayFull() }
        // Either may be begun anew, and between the two there would be nothing left to keep it.
        awaitCancellation()
    }

    init {
        // Not before it's known here.
        job.start()
    }

    private suspend fun stayConnected() {
        while (true) {
            untilWelcome()
            var isWished = isToAsk || isToPlay || isToOpen
            var wasThere = false
            var isOver = false
            try {
                val link = connect()
                if (link != null) coroutineScope {
                    this@TvControl.link = link
                    wasThere = true
                    isHeard = false
                    isUsed = false
                    become { it.copy(connection = Connection.There) }
                    // Asked for while it was being connected to.
                    if (isToOpen) openApp()
                    told?.let {
                        isToAsk = false
                        if (isToPlay) playOrPause(it)
                    }
                    val sent = launch { sendWaiting() }
                    val asked = launch {
                        // SmartTube doesn't tell it anew after a phone that was cut off. Asked, it also shows it on the TV.
                        if (!isResumed) delay(VOLUME_TOLD_MS.milliseconds)
                        if (tv.isSmartTube && state.value.isAppSeen && (isResumed || state.value.volume == null)) quietly { link.changeVolume(0) }
                    }
                    val awaited = launch {
                        // With no video open SmartTube may not tell anything.
                        delay(FIRST_TOLD_MS.milliseconds)
                        if (isToPlay || isToAsk && isHeard) takeVideo(TvEvent.NowPlaying(videoId = null, progress = null))
                        delay(SILENT_MS.milliseconds)
                        if (isToAsk && isHeard) takeVideo(TvEvent.NowPlaying(videoId = null, progress = null))
                        if (isHeard || !isToAsk && !isResumed) return@launch
                        // YouTube takes the app there to be open for a while after it was closed.
                        wasThere = false
                        isWished = isWished || isUsed
                        isOver = true
                        throw IOException("It doesn't answer")
                    }
                    link.events.collect(::take)
                    isOver = true
                    sent.cancel()
                    asked.cancel()
                    awaited.cancel()
                }
            } catch (e: IOException) {
                Log.w(TAG, "Lost: ${e.safeDescription}")
            } finally {
                val left = link
                link = null
                if (left != null) {
                    if (!isOver && tv.isSmartTube && tv.isOwnAppOpen(_state.value.lastFull) == null) keepOpen(left)
                    // While it's being cancelled as well.
                    else withContext(NonCancellable) { left.close() }
                }
            }
            if (isWished && !wasThere) {
                // Where it can be opened from here, that's what Play does next.
                _state.update { it.copy(isNothingOpen = isToAsk && near() != null) }
                _problems.trySend(Problem.Closed)
            }
            become { it.copy(connection = Connection.Absent, isAdOn = false) }
            told = null
            isToPlay = false
            isToAsk = false
            delay(AGAIN_MS.milliseconds)
        }
    }

    /**
     * Waits while the TV shows another app, or may show one. YouTube has each TV that's connected to tell what's on, and
     * SmartTube comes to the front for that and plays, in the middle of whatever is watched there.
     */
    private suspend fun untilWelcome() {
        if (tv.fingerprint != null && _state.value.lastFull == null) withTimeoutOrNull(FULL_TOLD_MS.milliseconds) {
            state.first { toSend != null || isToPlay || it.full != null && (!it.full.isOn || it.full.app != null) }
        }
        if (isWelcome()) return
        become { it.copy(connection = Connection.Absent, isAdOn = false) }
        state.first { isWelcome() }
        // Nobody else has to hurry it then.
        become { it.copy(connection = Connection.Coming) }
    }

    private fun isWelcome(): Boolean = toSend != null || isToOpen || isToPlay || isToAsk || (tv.isOwnAppOpen(_state.value.lastFull) ?: (!tv.isSmartTube || tv.left != null))

    /** For the next time, or until there's a network again. */
    private fun keepOpen(link: TvLink) {
        keepLast()
        val state = _state.value
        change { it.copy(left = LeftLink(link.left, told?.progress?.state, now(), state.volume, state.isMuted, state.hasPrevious, state.hasNext)) }
    }

    /** What the TV has told since then comes next. If it hasn't, all is as it was. */
    private suspend fun resume(left: LeftLink): TvLink? {
        val link = ways.resume(left.session)
        change { it.copy(left = null) }
        if (link == null) return null
        isResumed = true
        // The clock begins anew with the phone.
        val atMs = left.atMs.coerceAtMost(now())
        told = tv.last?.let { last -> left.state?.let { Playing(last.video, TvProgress(it, last.positionMs, last.durationMs), atMs) } }
        _state.update { it.copy(volume = left.volume, isMuted = left.isMuted, hasPrevious = left.hasPrevious, hasNext = left.hasNext, isNothingOpen = told == null) }
        return link
    }

    /** The user has the app come to the front. What Android there has told before won't be so then, and it may not tell anew. */
    private fun forgetLastFull() = _state.update { if (it.full == null) it.copy(lastFull = null) else it }

    /** All that decides whether the app is seen goes through here, and so does what the TV has [told]. */
    private fun become(change: (State) -> State) {
        val state = change(_state.value)
        val isSeen = state.isAppSeen
        val told = told
        val last = state.playing
        // What goes on behind another app isn't watched.
        val shown = if ((isToPlay || isToAsk || state.isNothingOpen) && told == null) last else if (isSeen || told != null && (wasAppSeen || told.video.id != last?.video?.id || told.progress.state == TvProgress.State.Paused)) told else last
        wasAppSeen = isSeen
        _state.value = state.copy(playing = if (isSeen) shown else shown?.paused(now()), isNothingOpen = state.isNothingOpen && told == null)
    }

    private fun tellOf(playing: Playing?) {
        told = playing
        become { it }
    }

    /** @return null if the app on the TV isn't open, and can't be opened from here */
    private suspend fun connect(): TvLink? {
        isResumed = false
        val near = near()
        // Connected to anew, the app there also comes to the front if nobody else can open it.
        tv.left?.takeIf { !isToOpen || near != null }?.let { left ->
            resume(left)?.let { return it }
            if (!isWelcome()) return null
        }
        // Connected to, it'd still stay behind another app.
        val isToOpen = isToOpen && near != null
        this.isToOpen = false
        if (!isToOpen) tv.lounge?.let { lounge ->
            val link = ways.connect(Tv(lounge, tv.name))
            if (link?.isTvThere == true) return link
            link?.close()
        }
        // Not by itself: the TV may be busy with something else. Unless it's there already, and only has to tell where to find it.
        if (near == null) return null
        if (toSend == null && !isToOpen && !isToPlay) {
            if (tv.lounge != null || hasOpenedItself || _state.value.full?.let { it.isOn && it.app?.let(tv::isOwnApp) == true } != true) return null
            hasOpenedItself = true
        }
        val opened = ways.open(near) ?: return null
        change { it.copy(lounge = opened.id) }
        return ways.connect(opened)
    }

    private fun take(event: TvEvent) {
        isHeard = true
        when (event) {
            is TvEvent.NowPlaying -> takeVideo(event)
            // An ad has a time of its own.
            is TvEvent.Progress -> if (event.progress.state != TvProgress.State.Ad) {
                tellOf(told?.copy(progress = event.progress, atMs = now()))
                keepPaused()
            }
            is TvEvent.Volume -> heardVolumes?.trySend(event.percent) ?: _state.update { if (it.full.let { full -> full != null && full.maxVolume > 0 }) it else it.copy(volume = event.percent / 100f, isMuted = event.isMuted) }
            is TvEvent.Neighbours -> _state.update { it.copy(hasPrevious = event.hasPrevious, hasNext = event.hasNext) }
            is TvEvent.Ad -> {
                _state.update { it.copy(isAdOn = event.isOn) }
                if (event.isOn && event.canSkip) tell { it.skipAd() }
            }
            TvEvent.Gone -> Unit
        }
    }

    private fun takeVideo(event: TvEvent.NowPlaying) {
        val wasToPlay = isToPlay
        val wasToAsk = isToAsk
        isToPlay = false
        isToAsk = false
        val id = event.videoId
        if (id == null) {
            if (wasToAsk) _state.update { it.copy(isNothingOpen = true) }
            tellOf(null)
            if (wasToPlay) playLast()
            return
        }
        val progress = event.progress ?: TvProgress(TvProgress.State.Loading, 0, 0)
        val old = (told ?: _state.value.playing)?.video?.takeIf { it.id == id } ?: toSend?.first?.takeIf { it.id == id }
        tellOf(Playing(old ?: Video(id, title = ""), progress, now()))
        if (id == toSend?.first?.id) {
            toSend = null
            _state.update { it.copy(isSending = false) }
            // It stays paused if it was, with the same video there.
            if (progress.state == TvProgress.State.Paused) tell { it.play() }
        } else if (wasToPlay) {
            told?.let(::playOrPause)
        } else if (wasToAsk) {
            foundPausedAtMs = now().takeIf { progress.state == TvProgress.State.Paused }
        } else keepPaused()
        if (old?.title.isNullOrBlank()) job.child {
            val video = about(id) ?: return@child
            told?.takeIf { it.video.id == id }?.let { told = it.copy(video = video) }
            _state.update { if (it.playing?.video?.id == id) it.copy(playing = it.playing.copy(video = video)) else it }
        }
    }

    /** From behind another app it comes paused. If it plays it was on the screen, and the button is to pause it. */
    private fun playOrPause(playing: Playing) {
        isToPlay = false
        setPlaying(playing, playing.progress.state != TvProgress.State.Playing)
    }

    /** Nothing is to play only because of having been [ask]ed for. */
    private fun keepPaused() {
        val playing = told?.takeIf { it.progress.state == TvProgress.State.Playing } ?: return
        val atMs = foundPausedAtMs ?: return
        foundPausedAtMs = null
        if (now() - atMs < COMES_MS) setPlaying(playing, isToPlay = false)
    }

    /** Nothing is open there any more. */
    private fun playLast() {
        val last = tv.last ?: return tell { it.play() }
        // One that's over would only end again.
        send(last.video, if (WatchPosition(last.positionMs, last.durationMs, atMs = 0).isFinished) 0 else last.positionMs)
    }

    private fun keepLast() {
        val playing = _state.value.playing ?: return
        change { it.copy(last = LastVideo(playing.video, playing.positionMs(now()), playing.progress.durationMs)) }
    }

    /** Opens SmartTube, or YouTube, on the TV. */
    fun openApp() {
        isToOpen = true
        forgetLastFull()
        if (_state.value.full?.isOn == false) press(TvKey.WakeUp)
        // It's connected even with another app over it.
        val near = near()
        if (link != null && near != null) {
            isToOpen = false
            job.child { quietly { ways.open(near) } }
        } else hurry()
    }

    /** Rather than to wait until it's tried again. */
    private fun hurry() {
        if (_state.value.connection != Connection.Absent) return
        // First, or it'd take what it has waited for, and be cancelled in the middle of it.
        connecting?.cancel()
        become { it.copy(connection = Connection.Coming) }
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
        val wasConnected = link != null
        toSend = video to positionMs
        forgetLastFull()
        _state.update { it.copy(isSending = true) }
        sending?.cancel()
        sending = job.child {
            if (fullLink?.state?.value?.isOn == false) press(TvKey.WakeUp)
            // Otherwise it's sent as soon as it's connected to.
            if (wasConnected) launch { sendWaiting() } else hurry()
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
        keepLast()
        leaving?.cancel()
        leaving = scope.launch {
            state.first { !it.isSending }
            // A pause right before the end still has to arrive.
            withTimeoutOrNull(TOLD_MS.milliseconds) { telling?.join() }
            job.cancelAndJoin()
        }
    }

    /** The TV has answered. It may be at another address than before, or not have been there until now. */
    internal fun onFound(found: KnownTv) {
        val isMoved = found.address != tv.address
        _state.update { it.copy(tv = it.tv.copy(name = found.name, address = found.address, android = found.android)) }
        if (!isMoved && (tv.fingerprint != null || _state.value.canLinkFull)) return
        linkingFull?.cancel()
        linkingFull = job.child { stayFull() }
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
                    become { it.copy(lastFull = null) }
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
                become { it.copy(full = null) }
            }
            delay(AGAIN_MS.milliseconds)
        }
    }

    private fun takeFull(full: FullState) {
        become {
            val state = it.copy(full = full, lastFull = full)
            if (full.maxVolume > 0) state.copy(volume = full.volume.toFloat() / full.maxVolume, isMuted = full.isMuted) else state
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
        if (full != null) job.child { quietly { full.press(key) } } else if (_state.value.isAppSeen) tell { it.press(key) }
    }

    /**
     * Has the TV tell what's on while [State.isUnknown]. What plays goes on, and what's paused stays so. But if SmartTube is
     * behind something else, it comes to the front.
     */
    fun ask() {
        if (!_state.value.isUnknown) return
        keepLast()
        isToAsk = true
        hurry()
    }

    fun playPause() {
        if (_state.value.isWaiting) {
            keepLast()
            isToPlay = true
            return hurry()
        }
        if (_state.value.isNothingOpen) return playLast()
        val playing = _state.value.playing?.takeIf { _state.value.isAppSeen } ?: return press(TvKey.PlayPause)
        setPlaying(playing, playing.progress.state.let { it != TvProgress.State.Playing && it != TvProgress.State.Loading })
    }

    private fun setPlaying(playing: Playing, isToPlay: Boolean) {
        foundPausedAtMs = null
        // Not to wait for the TV to say so.
        tellOf(playing, playing.progress.copy(state = if (isToPlay) TvProgress.State.Playing else TvProgress.State.Paused, positionMs = playing.positionMs(now())))
        tell { if (isToPlay) it.play() else it.pause() }
    }

    fun seekTo(positionMs: Long) {
        val playing = _state.value.playing?.takeIf { _state.value.isAppSeen } ?: return
        val to = positionMs.coerceIn(0, playing.progress.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE)
        tellOf(playing, playing.progress.copy(positionMs = to))
        tell { it.seekTo(to) }
    }

    fun seekBy(ms: Long) {
        seekTo((_state.value.playing ?: return).positionMs(now()) + ms)
    }

    private fun tellOf(playing: Playing, progress: TvProgress) = tellOf(playing.copy(progress = progress, atMs = now()))

    fun next() {
        if (_state.value.isAppSeen) tell { it.next() }
    }

    fun previous() {
        if (_state.value.isAppSeen) tell { it.previous() }
    }

    /** @param language like "en", null for none */
    fun setSubtitles(language: String?) {
        val videoId = _state.value.takeIf { it.isAppSeen }?.playing?.video?.id ?: return
        tell { it.setSubtitles(videoId, language) }
    }

    /** @param volume from 0 to 1 */
    fun setVolume(volume: Float) {
        val full = fullLink
        val told = _state.value.full
        // It's on its way there. Begun anew, it couldn't tell which of the answers is which.
        if (volume == 0f && silencing?.isActive == true) return
        silencing?.cancel()
        if (link != null) {
            val wanted = if (told != null && told.maxVolume > 0) volume else volume.coerceAtLeast(_state.value.lowestVolume)
            _state.update { it.copy(volume = wanted) }
            val percent = (wanted * 100).roundToInt()
            if (percent == 0 && tv.isSmartTube) {
                tell(::silence)
                silencing = telling
            } else tell { it.setVolume(percent) }
            return
        }
        if (full == null || told == null || told.maxVolume <= 0) return
        _state.update { it.copy(volume = volume) }
        // There are only the buttons.
        val steps = (volume * told.maxVolume).roundToInt() - told.volume
        job.child { quietly { repeat(kotlin.math.abs(steps)) { full.press(if (steps > 0) TvKey.VolumeUp else TvKey.VolumeDown) } } }
    }

    private var silencing: Job? = null

    /** What the TV tells while it's being silenced, which isn't shown. */
    private var heardVolumes: Channel<Int>? = null

    /**
     * For Android on a TV no volume is the same as "Do not disturb", which it doesn't let SmartTube turn on. The volume stays
     * what it was then, but SmartTube tells that it's 0. So it's asked for the real one, and for the least it can set.
     */
    private suspend fun silence(link: TvLink) {
        val heard = Channel<Int>(Channel.UNLIMITED)
        heardVolumes = heard
        /** @return how loud it is then, null if that isn't told */
        suspend fun set(percent: Int): Int? {
            link.setVolume(percent)
            link.changeVolume(0)
            return withTimeoutOrNull(TOLD_MS.milliseconds) {
                do { val echo = heard.receive() } while (echo != percent)
                heard.receive()
            }
        }
        try {
            val before = set(0) ?: return
            if (before == 0) return
            val full = _state.value.full
            if (full != null && full.maxVolume > 0) {
                _state.update { it.copy(volume = full.volume.toFloat() / full.maxVolume) }
                if (!full.isMuted) fullLink?.press(TvKey.Mute)
                return
            }
            _state.update { it.copy(volume = before / 100f) }
            val least = LEAST_VOLUMES.filter { it < before }.firstNotNullOfOrNull { percent -> set(percent)?.takeIf { it < before } }
                ?: before.takeIf { it <= LEAST_VOLUMES.last() } ?: return
            lowestVolumes[tv.id] = least / 100f
            _state.update { it.copy(volume = least / 100f, lowestVolume = least / 100f) }
        } finally {
            if (heardVolumes === heard) heardVolumes = null
        }
    }

    /** The buttons at the side of the phone. */
    fun stepVolume(isUp: Boolean) {
        if (fullLink != null) return press(if (isUp) TvKey.VolumeUp else TvKey.VolumeDown)
        val volume = _state.value.volume ?: return tell { it.changeVolume(if (isUp) 5 else -5) }
        setVolume((volume + if (isUp) VOLUME_STEP else -VOLUME_STEP).coerceIn(0f, 1f))
    }

    fun toggleMute() {
        if (fullLink != null) return press(TvKey.Mute)
        val state = _state.value
        val volume = state.volume ?: return
        if (!state.isSilent) {
            beforeMute[tv.id] = volume
            setVolume(0f)
        } else setVolume(beforeMute[tv.id]?.takeIf { it > state.lowestVolume } ?: SOME_VOLUME)
    }

    /** @return whether the TV has listened, see [FullLink.speak] */
    suspend fun speak(sound: Flow<ByteArray>): Boolean = try {
        fullLink?.speak(sound) == true
    } catch (e: IOException) {
        Log.w(TAG, "Not heard: ${e.safeDescription}")
        false
    }

    /**
     * Has the app that's open there search for a [text]. SmartTube's search is opened for that, once more if it hasn't come.
     * In another app that key may be for the assistant, so its search has to be open.
     *
     * @return whether the TV has taken it
     */
    suspend fun write(text: String): Boolean {
        val full = fullLink ?: return false
        return try {
            if (full.write(text)) return true
            if (full.state.value.app?.let(::isSmartTubeApp) != true) return false
            full.press(TvKey.Search)
            delay(SEARCH_OPENS_MS.milliseconds)
            full.write(text)
        } catch (e: IOException) {
            Log.w(TAG, "Not written: ${e.safeDescription}")
            false
        }
    }

    /** See [FullLink.open]. */
    fun openThere(link: String) {
        val full = fullLink ?: return
        job.child { quietly { full.open(link) } }
    }

    /** What's on, and where it is now, for the phone to go on with. The TV stops, unless it's busy with something else already. */
    fun takeBack(): Pair<Video, Long>? {
        val playing = _state.value.playing ?: return null
        val position = playing.positionMs(now())
        if (!_state.value.isAppSeen) return playing.video to position
        tell { it.pause() }
        tellOf(playing, playing.progress.copy(state = TvProgress.State.Paused, positionMs = position))
        return playing.video to position
    }

    /** The last one. They go in order. */
    private var telling: Job? = null

    private fun tell(command: suspend (TvLink) -> Unit) {
        val link = link ?: return
        isUsed = true
        telling = job.child { quietly { command(link) } }
    }

    /** If it's been lost, the state tells it soon. */
    private suspend fun quietly(command: suspend () -> Unit) = try {
        command()
    } catch (e: IOException) {
        Log.w(TAG, "Not told: ${e.safeDescription}")
        Unit
    }

    internal fun change(change: (KnownTv) -> KnownTv) {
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
        const val FIRST_TOLD_MS = 2_500L
        const val TOLD_MS = 3_000L

        /** How long SmartTube may take to come to the front and play. */
        const val COMES_MS = 4_000L

        /** How long it's waited for anything to be told, after what an open video takes. */
        const val SILENT_MS = 1_500L

        /** How long Android there has to tell what's open. */
        const val FULL_TOLD_MS = 4_000L
        const val SEARCH_OPENS_MS = 1_000L

        /** One that's asleep has to wake up first. */
        const val TAKEN_MS = 25_000L
        const val VOLUME_STEP = 0.05f

        /** In percent, the first step of a TV with 100 of them, 60, 30 or 25, and 15. */
        val LEAST_VOLUMES = listOf(1, 2, 4, 7)
        const val MAX_APPS = 12
    }
}
