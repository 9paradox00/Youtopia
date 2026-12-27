package io.github.youtopia.playback

import android.app.Application
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ReadOnDataSourceTest {
    private val bytes = ByteArray(1_000) { it.toByte() }
    private val asked = mutableListOf<String>()
    private var closed = 0

    private val upstream = object : DataSource by ByteArrayDataSource(bytes) {
        private val real = ByteArrayDataSource(bytes)
        override fun open(dataSpec: DataSpec): Long {
            asked += "${dataSpec.position}+${dataSpec.length}"
            return real.open(dataSpec.buildUpon().setLength(minOf(dataSpec.length, bytes.size - dataSpec.position)).build())
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int) = real.read(buffer, offset, length)
        override fun close() {
            closed++
            real.close()
        }
    }

    private fun source(more: Long) = ReadOnDataSource(upstream) { more }

    private fun DataSource.piece(position: Long, length: Long, uri: String = "https://a"): ByteArray {
        open(DataSpec(Uri.parse(uri), position, length))
        val found = ByteArray(length.toInt())
        var at = 0
        while (at < found.size) {
            val read = read(found, at, minOf(70, found.size - at))
            if (read == C.RESULT_END_OF_INPUT) break
            at += read
        }
        close()
        return found.copyOf(at)
    }

    private fun assertPiece(from: Int, length: Int, found: ByteArray) = assertArrayEquals(bytes.copyOfRange(from, from + length), found)

    @Test
    fun beginningComesWithTheContents() {
        val source = source(more = 300)
        assertPiece(0, 100, source.piece(0, 100))
        assertPiece(100, 300, source.piece(100, 300))
        assertEquals(listOf("0+400"), asked)
        assertPiece(400, 200, source.piece(400, 200))
        assertEquals(listOf("0+400", "400+200"), asked)
    }

    @Test
    fun whatIsMissingIsAskedForAfterwards() {
        val source = source(more = 300)
        source.piece(0, 100)
        assertPiece(100, 500, source.piece(100, 500))
        assertEquals(listOf("0+400", "400+200"), asked)
    }

    @Test
    fun restIsGivenUpIfSomethingElseIsWanted() {
        val source = source(more = 300)
        source.piece(0, 100)
        val before = closed
        assertPiece(700, 100, source.piece(700, 100))
        assertEquals(listOf("0+400", "700+100"), asked)
        assertEquals("the rest, and this one after it", before + 2, closed)
        assertPiece(0, 100, source.piece(0, 100, uri = "https://b"))
        assertEquals("only the first time", "0+100", asked.last())
    }

    @Test
    fun shortStreamEndsWhereItEnds() {
        val source = source(more = 5_000)
        source.piece(0, 100)
        assertPiece(100, 900, source.piece(100, 900))
        assertEquals(listOf("0+5100"), asked)
    }

    @Test
    fun withoutMoreItIsAsItWas() {
        val source = source(more = 0)
        assertPiece(0, 100, source.piece(0, 100))
        assertPiece(100, 300, source.piece(100, 300))
        assertEquals(listOf("0+100", "100+300"), asked)
    }
}
