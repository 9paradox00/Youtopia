package io.github.youtopia.tv

import android.util.Log
import io.github.youtopia.data.Video
import io.github.youtopia.data.safeDescription
import java.io.IOException
import java.net.InetAddress
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A [video] as it was left on a TV. */
@Serializable
data class LastVideo(val video: Video, val positionMs: Long, val durationMs: Long)

/**
 * A connection to a TV that was left open, and how it was there. What was on is the [KnownTv.last] one.
 *
 * @property state null if nothing was on
 * @property atMs when that was, see [TvControl]
 */
@Serializable
data class LeftLink(
    val session: LeftSession,
    val state: TvProgress.State?,
    val atMs: Long,
    val volume: Float?,
    val isMuted: Boolean,
    val hasPrevious: Boolean,
    val hasNext: Boolean,
)

/**
 * A TV this phone knows.
 *
 * @property lounge where YouTube has it, see [Tv.id]. Null until it's been connected to.
 * @property address the last one in the home network, null if it was only linked by its code
 * @property android see [NearTv.android]
 * @property fingerprint for the [FullRemote], null if that isn't linked
 * @property apps those that have been seen open there, the last one first
 * @property ownName what the user calls it, null for the [name] it has given itself
 * @property last what was on the last time it was known
 * @property left what to go on with if nobody else can tell what the TV shows: connecting anew would have SmartTube come to the front
 */
@Serializable
data class KnownTv(
    val id: String,
    val name: String,
    val isSmartTube: Boolean,
    val lounge: String? = null,
    val address: String? = null,
    val android: Int? = null,
    val fingerprint: String? = null,
    val apps: List<String> = emptyList(),
    val ownName: String? = null,
    val last: LastVideo? = null,
    val left: LeftLink? = null,
) {
    /** What to call it on the screen. */
    val title: String get() = ownName ?: name

    /** Whether [app] is the one that videos are sent to there. */
    internal fun isOwnApp(app: String): Boolean = if (isSmartTube) isSmartTubeApp(app) else app == YOUTUBE_APP

    /** Whether the TV shows it. Null if [full] doesn't tell: some TVs never do, and without the full remote there's nobody to. */
    internal fun isOwnAppOpen(full: FullState?): Boolean? = when {
        full == null -> null
        !full.isOn -> false
        full.app != null -> isOwnApp(full.app)
        else -> if (apps.isEmpty()) null else false
    }

    /** YouTube on a TV takes the arrows, SmartTube only where Android still lets it. */
    val takesArrows: Boolean get() = !isSmartTube || android != null && android < NO_ARROWS_SINCE

    /** Nothing is looked up: it's kept in numbers. */
    internal val inetAddress: InetAddress? get() = address?.let(InetAddress::getByName)
}

private const val NO_ARROWS_SINCE = 13
private const val YOUTUBE_APP = "com.google.android.youtube.tv"

/** There are several builds of it. */
fun isSmartTubeApp(id: String): Boolean = "smarttube" in id || "smartyoutubetv" in id || id == "com.teamsmart.videomanager.tv"

/**
 * The TVs there are, and the one that's being controlled.
 *
 * To be used on the main thread, [scope] included, which outlives any screen.
 *
 * @param mayLook whether Android lets the app into the home network, and there's one
 * @param mayAsk whether to ask YouTube of those that were linked by a code: away from home they aren't wanted
 * @param kept what [keep] has been given the last time
 * @param about what's known of a video by its id
 */
class TvRepository(
    private val scope: CoroutineScope,
    private val ways: TvWays,
    private val mayLook: () -> Boolean,
    private val mayAsk: () -> Boolean,
    kept: String?,
    private val keep: (String) -> Unit,
    private val about: suspend (videoId: String) -> Video?,
    private val now: () -> Long,
) {
    /**
     * @property inReach those that can be used now, the last used first
     * @property isLooking whether there may be more in a moment
     * @property saved those that have been used, until they're forgotten, the last used first. They needn't be in reach.
     */
    data class State(val inReach: List<KnownTv> = emptyList(), val isLooking: Boolean = false, val saved: List<KnownTv> = emptyList())

    private val beforeMute = mutableMapOf<String, Float>()
    private val lowestVolumes = mutableMapOf<String, Float>()

    /** All of them, the last used first. */
    private var known: List<KnownTv> = kept?.let {
        try {
            Json.decodeFromString<List<KnownTv>>(it)
        } catch (_: SerializationException) {
            null
        }
    }.orEmpty()
    private val _state = MutableStateFlow(State(saved = toSave()))
    val state: StateFlow<State> = _state.asStateFlow()
    private var near = emptyMap<String, NearTv>()
    private var looking: Job? = null
    private var isEverywhere = false

    /** Whether there was a network to look in when that was begun. */
    private var couldLook = false

    /** How many times they've been looked for. */
    private var looks = 0

    /** The home network the last time it was told. */
    private var network: Any? = null

    private val _control = MutableStateFlow<TvControl?>(null)

    /** Null unless the remote control is open, or a video is on its way. */
    val control: StateFlow<TvControl?> = _control.asStateFlow()

    /**
     * Looks for them anew. Those that are there stay until it's known that they're gone.
     *
     * @param isEverywhere whether to ask at every address of the home network: only for a user who's waiting for a TV
     */
    fun look(isEverywhere: Boolean = false): Job {
        val running = looking?.takeIf { it.isActive }
        val canLook = mayLook()
        if (running != null) {
            // One begun before the network was there finds nothing, however long it takes.
            if ((this.isEverywhere || !isEverywhere) && (couldLook || !canLook)) return running
            running.cancel()
        }
        this.isEverywhere = isEverywhere || running != null && this.isEverywhere
        couldLook = canLook
        return find(this.isEverywhere, ++looks).also { looking = it }
    }

    /** In another [network] there are others. Null while there's none. */
    fun onNetwork(network: Any?) {
        val isNew = network != this.network
        if (isNew && this.network != null) {
            looking?.cancel()
            near = emptyMap()
            _state.update { it.copy(inReach = emptyList()) }
        }
        this.network = network
        if (network == null || !isOpen) return
        // They may also have been looked for before the app was told of the network it has come back to.
        if (isNew || !couldLook) look()
    }

    private fun find(isEverywhere: Boolean, look: Int): Job = scope.launch {
        _state.update { it.copy(isLooking = true) }
        try {
            val found = LinkedHashMap<String, NearTv>()
            for (wait in WAITS_MS) {
                findNear(wait, isEverywhere && wait == WAITS_MS.last()).forEach { found[it.id] = it }
                near = near + found
                learn(found.values)
                // Those that are there already needn't wait for the others.
                _state.update { it.copy(inReach = known.filter { tv -> tv.id in found || it.inReach.any { old -> old.id == tv.id } }) }
            }
            near = found
            keepThem()
            // It may only not be known yet: then they're looked for anew, see [onNetwork].
            if (found.isEmpty() && !mayAsk()) delay(NETWORK_TOLD_MS.milliseconds)
            val reached = coroutineScope { known.map { async { it.id.takeIf { _ -> it.id in found || isThere(it) } } }.awaitAll().filterNotNull().toSet() }
            _state.update { it.copy(inReach = known.filter { tv -> tv.id in reached }) }
        } finally {
            // Unless it's been begun anew.
            if (look == looks) _state.update { it.copy(isLooking = false) }
        }
    }

    private fun learn(found: Collection<NearTv>) = found.forEach { tv ->
        val old = known.find { it.id == tv.id }
        val new = (old ?: KnownTv(tv.id, tv.name, tv.isSmartTube)).copy(name = tv.name, address = tv.address.hostAddress, android = tv.android ?: old?.android)
        // One that's just been seen isn't used yet.
        if (old == null) known += new else change(tv.id) { new }
        _control.value?.takeIf { it.tv.id == tv.id }?.onFound(new)
    }

    private suspend fun findNear(waitMs: Int, isEverywhere: Boolean): List<NearTv> = if (!mayLook()) emptyList() else try {
        ways.near(waitMs, known.mapNotNull { it.inetAddress }, isEverywhere)
    } catch (e: IOException) {
        Log.w(TAG, "Couldn't look: ${e.safeDescription}")
        emptyList()
    }

    /** One that doesn't answer may be asleep, or in another network. */
    private suspend fun isThere(tv: KnownTv): Boolean = try {
        val address = tv.inetAddress
        if (address != null) tv.fingerprint != null && mayLook() && ways.takesFull(address)
        else mayAsk() && tv.lounge != null && ways.isOn(Tv(tv.lounge, tv.name))
    } catch (e: IOException) {
        Log.w(TAG, "Couldn't ask: ${e.safeDescription}")
        false
    }

    /** @return null if the [code] isn't of any TV. Fails with an [IOException] if YouTube can't be reached. */
    suspend fun link(code: String): KnownTv? {
        val linked = ways.link(code) ?: return null
        // It may be one that has been found nearby.
        val old = known.find { it.lounge == linked.id }
        val tv = old ?: KnownTv(linked.id, linked.name.replace(TvFinder.OWN_NAME, ""), isSmartTube = "SmartTube" in linked.name, lounge = linked.id)
        if (old == null) known += tv
        _state.update { it.copy(inReach = (it.inReach + tv).distinctBy(KnownTv::id)) }
        use(tv.id)
        return tv
    }

    /** @param name what to call it from now on. Blank for the name it has given itself. */
    fun rename(tv: KnownTv, name: String) {
        val own = name.trim().takeIf { it.isNotEmpty() && it != tv.name }
        // The remote control has a copy of its own.
        _control.value?.takeIf { it.tv.id == tv.id }?.change { it.copy(ownName = own) } ?: change(tv.id) { it.copy(ownName = own) }
    }

    /** It has to be found anew then, and linked anew if it was. */
    fun forget(tv: KnownTv) {
        known = known.filter { it.id != tv.id }
        _state.update { state -> state.copy(inReach = state.inReach.filter { it.id != tv.id }) }
        keepThem()
        // Also if a video is watched along with it.
        _control.value?.takeIf { it.tv.id == tv.id }?.leave()
    }

    /** Whether the remote control is open or not. Fails with an [IOException] if the TV doesn't answer. */
    suspend fun turnOff(id: String) {
        val tv = known.find { it.id == id } ?: return
        val full = ways.connectFull(tv.inetAddress ?: return, tv.fingerprint ?: return) ?: return
        try {
            if (full.state.value.isOn) full.press(TvKey.Power)
        } finally {
            full.close()
        }
    }

    /** Whether the remote control is open, and not only needed for [along]. */
    private var isOpen = false

    private var along: TvControl? = null

    /** Whether the sound of that is heard on the phone, which its volume keys are for then. */
    var isHeardHere = false

    /**
     * Keeps the phone connected, also once the remote control is closed, for a video to be watched on both.
     *
     * @param control null once that's over
     */
    fun keepAlong(control: TvControl?) {
        along = control
        isHeardHere = false
        if (control == null && !isOpen) _control.value?.leave()
    }

    /**
     * Opens the remote control of the last used TV, whether it's there or not: it can be renamed and forgotten all the same. If
     * it isn't found, but another saved one is, that one's opened instead. Until it's cancelled: the one that's used may be
     * forgotten. Ends with [close].
     */
    suspend fun openSaved(): Nothing {
        isOpen = true
        val before = _control.value?.let { open(it.tv) }
        var guessed = if (before == null) _state.value.saved.firstOrNull()?.let(::open) else null
        look(isEverywhere = _state.value.inReach.isEmpty())
        coroutineScope {
            launch { awaitUsed() }
            combine(_control, _state, ::Pair).collect { (control, state) ->
                if (control == null) (state.toOpen() ?: state.saved.firstOrNull())?.let(::open)
                else if (guessed != null && !state.isLooking) {
                    val isMissing = control === guessed && state.inReach.none { it.id == control.tv.id }
                    guessed = null
                    if (isMissing) state.toOpen()?.let(::open)
                }
            }
        }
        awaitCancellation()
    }

    /** SmartTube only answers while it runs, and the TV may close it by itself: then it's found as soon as it's opened there. */
    private suspend fun awaitUsed(): Nothing {
        while (true) {
            delay(AWAITED_EVERY_MS.milliseconds)
            val control = _control.value ?: continue
            if (control.tv.id in near || control.state.value.connection == TvControl.Connection.There || looking?.isActive == true) continue
            val found = findNear(WAITS_MS.first(), isEverywhere = false)
            if (found.isEmpty() || looking?.isActive == true) continue
            near = near + found.associateBy { it.id }
            learn(found)
            _state.update { it.copy(inReach = known.filter { tv -> tv.id in near || it.inReach.any { old -> old.id == tv.id } }) }
        }
    }

    private fun State.toOpen(): KnownTv? = inReach.firstOrNull { tv -> saved.any { it.id == tv.id } }?.takeIf { it.id == saved.first().id || !isLooking }

    /** Opens the remote control of a [tv]. */
    fun open(tv: KnownTv): TvControl {
        isOpen = true
        _control.value?.let { if (it.tv.id == tv.id && it.job.isActive) return it.apply { isWanted = true } else it.leave() }
        use(tv.id)
        return TvControl(known.first { it.id == tv.id }, scope, ways, { near[tv.id] }, about, now, beforeMute, lowestVolumes, onChange = { change -> change(tv.id, change) }).also { control ->
            _control.value = control
            control.job.invokeOnCompletion { _control.update { if (it === control) null else it } }
        }
    }

    /** Has the [tv] play a [video] from where it was left here. It's then on its own, unless the remote control is open. */
    fun send(tv: KnownTv, video: Video, positionMs: Long): TvControl = open(tv).apply { send(video, positionMs) }

    /** The TV goes on playing. */
    fun close() {
        isOpen = false
        val control = _control.value ?: return
        if (control !== along) control.leave()
    }

    /** Puts it first. */
    private fun use(id: String) {
        fun List<KnownTv>.withFirst() = sortedByDescending { it.id == id }
        known = known.withFirst()
        keepThem()
        _state.update { it.copy(inReach = it.inReach.withFirst()) }
    }

    private fun change(id: String, change: (KnownTv) -> KnownTv) {
        fun List<KnownTv>.changed() = map { if (it.id == id) change(it) else it }
        val changed = known.changed()
        if (changed == known) return
        known = changed
        keepThem()
        _state.update { it.copy(inReach = it.inReach.changed()) }
    }

    /** Those of someone else's network that have never been used aren't worth it. */
    private fun toSave() = known.filter { it.lounge != null || it.fingerprint != null || it.ownName != null }.take(MAX_KEPT)

    private fun keepThem() {
        val saved = toSave()
        _state.update { it.copy(saved = saved) }
        keep(Json.encodeToString(saved))
    }

    private companion object {
        const val TAG = "Tv"
        const val MAX_KEPT = 20
        const val NETWORK_TOLD_MS = 2_000L
        const val AWAITED_EVERY_MS = 3_000L
        val WAITS_MS = listOf(500, 1_500)
    }
}
