package io.github.youtopia.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min

/**
 * Makes quiet videos louder. Others go past it untouched, at no cost.
 *
 * What would get too loud isn't cut off, which is heard as a crackle: the gain goes down smoothly before it. For that the
 * sound is held for a block of [BLOCKS_A_SECOND]. The gain is even or changes evenly within a block, and at both ends
 * of it isn't above what the loudest sample there can bear, so none can get over [CEILING].
 *
 * @param boostOf how many times louder to make the video with this media id, asked on the playback thread
 */
@OptIn(UnstableApi::class)
class QuietBoost(private val boostOf: (String) -> Float) : BaseAudioProcessor() {
    private var boost = 1f

    /** Being filled, up to [filled]. */
    private var block = ShortArray(0)
    private var filled = 0

    /** The full one before it, played once it's known how loud the next one is. */
    private var held = ShortArray(0)
    private var isHeld = false

    /** What the held one can bear. */
    private var heldLimit = 1f

    /** What it begins with. */
    private var gain = 1f

    // Only 16 bits get here: the player makes them of anything else first.
    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET

    override fun isActive(): Boolean = super.isActive() && boost > 1f

    /** Called for each video, and after seeking. */
    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        boost = streamMetadata.mediaId?.let(boostOf) ?: 1f
        filled = 0
        isHeld = false
        if (!isActive) return
        val size = inputAudioFormat.sampleRate / BLOCKS_A_SECOND * inputAudioFormat.channelCount
        if (block.size != size) {
            block = ShortArray(size)
            held = ShortArray(size)
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val input = inputBuffer.asShortBuffer()
        val output = replaceOutputBuffer((filled + input.remaining()) / block.size * block.size * Short.SIZE_BYTES)
        while (input.hasRemaining()) {
            val count = min(input.remaining(), block.size - filled)
            input.get(block, filled, count)
            filled += count
            if (filled == block.size) onBlock(output)
        }
        inputBuffer.position(inputBuffer.limit())
        output.flip()
    }

    private fun onBlock(output: ByteBuffer) {
        val limit = limitOf(block, filled)
        if (isHeld) playHeld(limit, output) else gain = limit
        val played = held
        held = block
        heldLimit = limit
        isHeld = true
        block = played
        filled = 0
    }

    private fun playHeld(nextLimit: Float, output: ByteBuffer) {
        val end = min(min(heldLimit, nextLimit), gain * RELEASE)
        play(held, held.size, gain, end, output)
        gain = end
    }

    /** How much louder it can get, never below what it was. */
    private fun limitOf(samples: ShortArray, count: Int): Float {
        var highest = 1
        var lowest = -1
        for (i in 0 until count) {
            val sample = samples[i].toInt()
            if (sample > highest) highest = sample else if (sample < lowest) lowest = sample
        }
        return (CEILING / max(highest, -lowest)).coerceIn(1f, boost)
    }

    private fun play(samples: ShortArray, count: Int, from: Float, to: Float, output: ByteBuffer) {
        if (from == to) amplify(samples, count, from) else amplify(samples, count, from, to)
        output.asShortBuffer().put(samples, 0, count)
        output.position(output.position() + count * Short.SIZE_BYTES)
    }

    /** Nearly all the time it's this one, so it's kept to whole numbers. */
    private fun amplify(samples: ShortArray, count: Int, gain: Float) {
        val times = (gain * ONE).toInt()
        // Can't be over what fits: the gain is within what the block can bear.
        for (i in 0 until count) samples[i] = ((samples[i] * times + ONE / 2) shr ONE_BITS).toShort()
    }

    private fun amplify(samples: ShortArray, count: Int, from: Float, to: Float) {
        val channels = inputAudioFormat.channelCount
        val step = (to - from) * channels / count
        var now = from
        var i = 0
        while (i < count) {
            for (channel in 0 until channels) {
                samples[i] = (samples[i] * now).toInt().coerceIn(-Short.MAX_VALUE, Short.MAX_VALUE.toInt()).toShort()
                i++
            }
            now += step
        }
    }

    /** What's left at the end is given once all before it has been taken. */
    override fun getOutput(): ByteBuffer {
        if (super.isEnded() && hasRest) {
            val output = replaceOutputBuffer(((if (isHeld) held.size else 0) + filled) * Short.SIZE_BYTES)
            val limit = if (filled > 0) limitOf(block, filled) else boost
            if (isHeld) playHeld(limit, output) else gain = limit
            if (filled > 0) play(block, filled, gain, min(limit, gain * RELEASE), output)
            isHeld = false
            filled = 0
            output.flip()
        }
        return super.getOutput()
    }

    override fun isEnded(): Boolean = super.isEnded() && !hasRest

    private val hasRest get() = isHeld || filled > 0

    override fun onReset() {
        boost = 1f
        block = ShortArray(0)
        held = ShortArray(0)
        filled = 0
        isHeld = false
    }

    private val AudioProcessor.StreamMetadata.mediaId: String?
        get() {
            val period = periodUid?.takeIf { !timeline.isEmpty } ?: return null
            val window = timeline.getPeriodByUid(period, Timeline.Period()).windowIndex
            return timeline.getWindow(window, Timeline.Window()).mediaItem.mediaId
        }

    private companion object {
        const val BLOCKS_A_SECOND = 200

        /** 1 dB below the loudest there is: what's between the samples may be a bit louder than them. */
        const val CEILING = 29_204f

        /** Of whole numbers a gain is counted in. */
        const val ONE_BITS = 14
        const val ONE = 1 shl ONE_BITS

        /** How fast the gain comes back, for each block: 6 dB in 0.2 s. */
        const val RELEASE = 1.0175f
    }
}
