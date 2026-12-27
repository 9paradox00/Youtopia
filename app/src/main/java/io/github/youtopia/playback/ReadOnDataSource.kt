package io.github.youtopia.playback

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.dash.manifest.DashManifest
import java.io.IOException

/**
 * Asks for the beginning of a stream along with what stands before it. The player asks for a stream's table of contents
 * first, waits for it, and then for the first piece, which nearly always comes right after. In one request it's there a
 * whole round trip sooner, and that's when the picture appears.
 *
 * Only what stands at the very start of a stream is read on from. If the player then wants something else after all, the
 * rest of it is given up.
 *
 * While what's been read on waits for the player, nothing is being loaded as far as those listening are concerned. Otherwise
 * [SpeedMeter] would take the wait for a network that has nearly stopped.
 *
 * @param bytesOn how much more to ask for of the stream at this address, 0 for nothing. It's only asked the first time: later the
 * player changes to another quality somewhere in the middle.
 */
@OptIn(UnstableApi::class)
class ReadOnDataSource(private val upstream: DataSource, private val bytesOn: (Uri) -> Long) : DataSource {
    /** What's asked for next, if it's the rest of what's open. */
    private var openUri: Uri? = null
    private var openPosition = 0L
    private var openLeft = 0L

    private var isFirst = true
    private var spec: DataSpec? = null

    /** Left of what the player has asked for. */
    private var left = 0L

    /** Nobody will ask for more. */
    @Volatile
    private var isLeft = false
    private var isWaiting = false
    private val transfers = Transfers()

    override fun addTransferListener(transferListener: TransferListener) {
        if (transfers.listeners.isEmpty()) upstream.addTransferListener(transfers)
        transfers.listeners += transferListener
    }

    @Synchronized
    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        isWaiting = false
        if (openUri == dataSpec.uri && openPosition == dataSpec.position && dataSpec.length != C.LENGTH_UNSET.toLong()) {
            left = dataSpec.length
            transfers.goOn()
            return left
        }
        giveUp()
        val more = if (isFirst && dataSpec.position == 0L && dataSpec.length in 1..MOST_CONTENTS) bytesOn(dataSpec.uri) else 0
        isFirst = false
        if (more <= 0) {
            left = upstream.open(dataSpec)
            return left
        }
        // The stream may be shorter than that.
        val opened = upstream.open(dataSpec.buildUpon().setLength(dataSpec.length + more).build())
        openUri = dataSpec.uri
        openPosition = 0
        openLeft = if (opened == C.LENGTH_UNSET.toLong()) dataSpec.length + more else opened
        left = dataSpec.length
        return left
    }

    @Synchronized
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (openUri == null) return upstream.read(buffer, offset, length)
        if (length == 0) return 0
        if (left == 0L) return C.RESULT_END_OF_INPUT
        if (openLeft == 0L) {
            // Its end is still missing.
            val rest = checkNotNull(spec).run { buildUpon().setPosition(openPosition).setLength(left).build() }
            giveUp()
            upstream.open(rest)
            return upstream.read(buffer, offset, length)
        }
        val read = upstream.read(buffer, offset, minOf(length.toLong(), left, openLeft).toInt())
        if (read == C.RESULT_END_OF_INPUT) {
            openLeft = 0
            return read(buffer, offset, length)
        }
        openPosition += read
        openLeft -= read
        left -= read
        return read
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    @Synchronized
    override fun close() {
        // What has been read to its end goes on with the next.
        if (openUri != null && left == 0L && openLeft > 0 && !isLeft) {
            isWaiting = true
            return transfers.pause()
        }
        giveUp()
    }

    /** Closes it if it's still waiting for the next one, which won't come. May wait for what's being read, so not to be called on the player's thread. */
    fun leave() {
        isLeft = true
        synchronized(this) { if (isWaiting) giveUp() }
    }

    @Throws(IOException::class)
    private fun giveUp() {
        openUri = null
        isWaiting = false
        upstream.close()
    }

    /** Tells of the upstream's transfer, but for the time it only waits. */
    private inner class Transfers : TransferListener {
        val listeners = mutableListOf<TransferListener>()
        private var isOn = false
        private var source: DataSource = upstream
        private var spec: DataSpec? = null
        private var isNetwork = false

        fun goOn() {
            val spec = spec ?: return
            if (isOn) return
            isOn = true
            listeners.forEach { it.onTransferStart(source, spec, isNetwork) }
        }

        fun pause() {
            val spec = spec ?: return
            if (!isOn) return
            isOn = false
            listeners.forEach { it.onTransferEnd(source, spec, isNetwork) }
        }

        override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) =
            listeners.forEach { it.onTransferInitializing(source, dataSpec, isNetwork) }

        override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
            this.source = source
            this.spec = dataSpec
            this.isNetwork = isNetwork
            goOn()
        }

        override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) =
            listeners.forEach { it.onBytesTransferred(source, dataSpec, isNetwork, bytesTransferred) }

        override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = pause()
    }

    private companion object {
        /** A table of contents is of a few kilobytes, of a very long video some hundred. */
        const val MOST_CONTENTS = 512 * 1024L
    }
}

/** Of every stream of the video or the sound, by its address, about as much as the player wants before it begins. */
@OptIn(UnstableApi::class)
internal fun DashManifest.firstBytes(): Map<String, Long> = (0..<periodCount).flatMap { getPeriod(it).adaptationSets }
    .filter { it.type == C.TRACK_TYPE_VIDEO || it.type == C.TRACK_TYPE_AUDIO }
    .flatMap { it.representations }
    .filter { it.format.bitrate > 0 }
    .associate { it.baseUrls.first().url to it.format.bitrate / 8L * FIRST_S }

/** YouTube cuts the video into pieces of some five seconds, and at the start they're lighter than the average. */
private const val FIRST_S = 3
