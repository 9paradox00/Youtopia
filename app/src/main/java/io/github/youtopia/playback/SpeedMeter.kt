package io.github.youtopia.playback

import android.content.Context
import android.os.Handler
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.core.content.edit
import androidx.media3.common.C
import androidx.media3.common.util.BackgroundExecutor
import androidx.media3.common.util.NetworkTypeObserver
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.upstream.BandwidthMeter
import androidx.media3.exoplayer.upstream.BandwidthMeter.EventListener.EventDispatcher
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter

/**
 * How fast the network is, by what the player has loaded lately. Unlike Media3's own meter it counts what's still being
 * loaded, so a network that has become slow is known at once, and not when the piece is through at last.
 *
 * It's used on many threads.
 *
 * @param expected what to begin with on a network of this type, in bits per second
 * @param onMeasured called now and then with what to begin with next time
 * @param now in milliseconds
 */
@OptIn(UnstableApi::class)
class SpeedMeter(
    private val expected: (networkType: Int) -> Long,
    private val onMeasured: (networkType: Int, bitsPerSecond: Long) -> Unit = { _, _ -> },
    private val now: () -> Long = SystemClock::elapsedRealtime,
) : BandwidthMeter, TransferListener {
    /** What has been loaded in [ms] of loading; the time in between doesn't count. */
    private class Piece(var bytes: Long = 0, var ms: Long = 0)

    /** The observer holds it weakly. */
    private val networkListener = NetworkTypeObserver.Listener(::setNetworkType)
    private val events = EventDispatcher()
    private val pieces = ArrayDeque<Piece>()
    private var transfers = 0
    private var countedAtMs = 0L
    private var networkType = C.NETWORK_TYPE_UNKNOWN
    private var expectedSpeed = expected(networkType)
    private var toldAtMs = Long.MIN_VALUE / 2

    /** On another network all begins anew. */
    @Synchronized
    fun setNetworkType(type: Int) {
        // It may be the same one after a moment without any.
        if (type == networkType || type == C.NETWORK_TYPE_OFFLINE || type == C.NETWORK_TYPE_UNKNOWN) return
        networkType = type
        expectedSpeed = expected(type)
        pieces.clear()
        countedAtMs = now()
    }

    @Synchronized
    override fun getBitrateEstimate(): Long {
        count(0)
        // The first tells of a network that has just become slow, the second evens out short bursts.
        return minOf(speed(SHORT_MS, SHORT_BYTES) ?: return expectedSpeed, speed(LONG_MS, LONG_BYTES) ?: expectedSpeed)
    }

    /** By the last of what was loaded, null if it's too little to tell. */
    private fun speed(ms: Long, bytes: Long): Long? {
        var lastMs = 0L
        var lastBytes = 0L
        for (piece in pieces.asReversed()) {
            lastMs += piece.ms
            lastBytes += piece.bytes
            if (lastMs >= ms || lastBytes >= bytes) break
        }
        if (lastMs < SHORT_MS && lastBytes < SHORT_BYTES) return null
        return lastBytes * 8000 / lastMs.coerceAtLeast(1)
    }

    private fun count(bytes: Int) {
        val time = now()
        val ms = if (transfers > 0) time - countedAtMs else 0
        countedAtMs = time
        if (ms == 0L && bytes == 0) return
        val piece = pieces.lastOrNull()?.takeIf { it.ms < PIECE_MS && it.bytes < PIECE_BYTES } ?: Piece().also(pieces::addLast)
        piece.ms += ms
        piece.bytes += bytes
        if (pieces.size > MAX_PIECES) pieces.removeFirst()
    }

    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit

    @Synchronized
    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        if (!isCounted(dataSpec, isNetwork)) return
        count(0)
        transfers++
    }

    @Synchronized
    override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
        if (isCounted(dataSpec, isNetwork)) count(bytesTransferred)
    }

    @Synchronized
    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        if (!isCounted(dataSpec, isNetwork)) return
        count(0)
        transfers--
        val speed = speed(LONG_MS, LONG_BYTES) ?: return
        events.bandwidthSample(0, 0, speed)
        if (now() - toldAtMs < TELL_EVERY_MS) return
        toldAtMs = now()
        onMeasured(networkType, speed)
    }

    private fun isCounted(dataSpec: DataSpec, isNetwork: Boolean) =
        isNetwork && !dataSpec.isFlagSet(DataSpec.FLAG_MIGHT_NOT_USE_FULL_NETWORK_SPEED)

    override fun getTransferListener(): TransferListener = this

    override fun addEventListener(eventHandler: Handler, eventListener: BandwidthMeter.EventListener) =
        events.addListener(eventHandler, eventListener)

    override fun removeEventListener(eventListener: BandwidthMeter.EventListener) = events.removeListener(eventListener)

    companion object {
        private const val SHORT_MS = 1_500L
        private const val SHORT_BYTES = 512 * 1024L
        private const val LONG_MS = 8_000L
        private const val LONG_BYTES = 4 * 1024 * 1024L
        private const val PIECE_MS = 100L
        private const val PIECE_BYTES = 64 * 1024L
        /** Any piece but the last is of 100 ms or 64 KB at least: enough for the longer look back. */
        private const val MAX_PIECES = 160
        private const val TELL_EVERY_MS = 15_000L

        /** Enough for Full HD. */
        private const val FAST = 7_000_000L

        /** Enough for 480p. */
        private const val FAIR = 1_500_000L
        private const val REMEMBERED_FOR_MS = 12 * 60 * 60_000L

        /** Remembers the speed of each type of network for half a day. */
        fun create(context: Context): SpeedMeter {
            // Another name than in 1.7.0, which took the network for much slower than it is.
            context.deleteSharedPreferences("network_speed")
            val kept = context.getSharedPreferences("speeds", Context.MODE_PRIVATE)
            return SpeedMeter(
                expected = { type ->
                    val isRecent = System.currentTimeMillis() - kept.getLong("at_$type", 0) in 0..REMEMBERED_FOR_MS
                    when {
                        // It may have been a bad moment, and it soon shows if it wasn't.
                        isRecent -> kept.getLong("speed_$type", FAST).coerceAtLeast(if (type in FAST_TYPES) FAIR else 0)
                        type in FAST_TYPES -> FAST
                        else -> DefaultBandwidthMeter.DEFAULT_INITIAL_BITRATE_ESTIMATE
                    }
                },
                onMeasured = { type, speed ->
                    kept.edit { putLong("speed_$type", speed).putLong("at_$type", System.currentTimeMillis()) }
                },
            ).also { NetworkTypeObserver.getInstance(context).register(it.networkListener, BackgroundExecutor.get()) }
        }

        private val FAST_TYPES = setOf(
            C.NETWORK_TYPE_WIFI, C.NETWORK_TYPE_ETHERNET, C.NETWORK_TYPE_4G, C.NETWORK_TYPE_5G_SA, C.NETWORK_TYPE_5G_NSA,
        )
    }
}
