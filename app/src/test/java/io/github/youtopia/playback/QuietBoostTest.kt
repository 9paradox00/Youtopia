package io.github.youtopia.playback

import android.app.Application
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.exoplayer.source.SinglePeriodTimeline
import com.google.common.collect.ImmutableList
import io.github.youtopia.data.Video
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class QuietBoostTest {
    private var boost = 2f
    private val pipeline = AudioProcessingPipeline(ImmutableList.of(QuietBoost { if (it == "a") boost else 1f }))

    private fun start(id: String = "a") {
        val timeline = SinglePeriodTimeline(1_000_000, true, false, false, null, VideoItems.create(Video(id, "")))
        pipeline.configure(AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT))
        pipeline.flush(StreamMetadata.Builder().setTimeline(timeline).setPeriodUid(timeline.getUidOfPeriod(0)).build())
    }

    /** In portions of what a decoder gives. */
    private fun play(sound: ShortArray, portion: Int = 2048): ShortArray {
        val result = mutableListOf<Short>()
        fun take() {
            while (true) {
                val output = pipeline.output.takeIf { it.hasRemaining() } ?: break
                while (output.hasRemaining()) result += output.getShort()
            }
        }
        for (from in sound.indices step portion) {
            val part = sound.copyOfRange(from, minOf(from + portion, sound.size))
            val buffer = ByteBuffer.allocateDirect(part.size * 2).order(ByteOrder.nativeOrder())
            part.forEach(buffer::putShort)
            buffer.flip()
            while (buffer.hasRemaining()) {
                pipeline.queueInput(buffer)
                take()
            }
        }
        pipeline.queueEndOfStream()
        take()
        assertTrue(pipeline.isEnded)
        return result.toShortArray()
    }

    /** A second of 440 Hz on both sides, the right one in the opposite phase. */
    private fun tone(loudness: (frame: Int) -> Int) = ShortArray(48_000 * 2 + 14) {
        val frame = it / 2
        (sin(2 * PI * 440 * frame / 48_000) * loudness(frame) * (if (it % 2 == 0) 1 else -1)).toInt().toShort()
    }

    @Test
    fun quietSoundIsMadeLouder() {
        start()
        val sound = tone { 8000 }
        val louder = play(sound)
        assertEquals(sound.size, louder.size)
        sound.indices.forEach { assertEquals(sound[it] * 2f, louder[it].toFloat(), 1f) }
    }

    @Test
    fun loudMomentsAreNotCutOff() {
        start()
        // A drum in the middle of silence.
        val sound = tone { if (it in 20_000..24_000) 30_000 else 8000 }
        val louder = play(sound)
        assertEquals(sound.size, louder.size)
        louder.indices.forEach {
            assertTrue(abs(louder[it].toInt()) <= maxOf(29_204, abs(sound[it].toInt())))
            // Neither quieter than it was, nor in jumps.
            assertTrue(abs(louder[it].toInt()) >= abs(sound[it].toInt()) - 1)
        }
        assertEquals("as loud before", 16_000, louder.take(2 * 19_000).maxOf { abs(it.toInt()) })
        assertEquals("and after", 16_000f, louder.takeLast(2 * 4_000).maxOf { abs(it.toInt()) }.toFloat(), 2f)
    }

    @Test
    fun portionsDoNotMatter() {
        val sound = tone { if (it % 9000 < 3000) 27_000 else 5000 }
        start()
        val whole = play(sound, sound.size)
        listOf(2, 478, 480, 482, 5000).forEach {
            start()
            assertTrue(whole.contentEquals(play(sound, it)))
        }
    }

    @Test
    fun othersGoPast() {
        start("b")
        assertFalse(pipeline.isOperational)
        start()
        assertTrue(pipeline.isOperational)
        boost = 0.5f
        start()
        assertFalse(pipeline.isOperational)
    }

    @Test
    fun shortSoundIsNotLost() {
        start()
        assertEquals(20, play(ShortArray(20) { 100 }).count { it.toInt() == 200 })
    }

    @Test
    fun seekingLeavesNothingBehind() {
        start()
        pipeline.queueInput(ByteBuffer.allocateDirect(1500).order(ByteOrder.nativeOrder()))
        start()
        assertEquals(20, play(ShortArray(20) { 100 }).size)
    }
}
