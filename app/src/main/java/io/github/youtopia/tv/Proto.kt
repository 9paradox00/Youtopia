package io.github.youtopia.tv

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream

/** Writes a Protocol Buffers message: the little of it that a TV's remote control needs. */
internal class ProtoWriter {
    private val out = ByteArrayOutputStream()

    fun number(field: Int, value: Int) = apply {
        varint(field shl 3)
        varint(value)
    }

    fun bytes(field: Int, value: ByteArray) = apply {
        varint(field shl 3 or 2)
        varint(value.size)
        out.write(value)
    }

    fun text(field: Int, value: String) = bytes(field, value.toByteArray())

    fun message(field: Int, write: ProtoWriter.() -> Unit) = bytes(field, ProtoWriter().apply(write).toByteArray())

    /** Not below 0. */
    fun varint(value: Int) {
        var left = value
        while (left > 0x7f) {
            out.write(left and 0x7f or 0x80)
            left = left ushr 7
        }
        out.write(left)
    }

    fun toByteArray(): ByteArray = out.toByteArray()

    /** With the length before it, as they're sent one after another. */
    fun delimited(): ByteArray = toByteArray().let { bytes -> ProtoWriter().apply { varint(bytes.size) }.toByteArray() + bytes }
}

/** What's in one. Of a field that's there more than once only the last is kept. */
internal class ProtoMessage(bytes: ByteArray) {
    private val numbers = HashMap<Int, Long>()
    private val parts = HashMap<Int, ByteArray>()

    init {
        val input = bytes.inputStream()
        while (input.available() > 0) {
            val key = input.varint().toInt()
            when (key and 7) {
                0 -> numbers[key ushr 3] = input.varint()
                1 -> input.exactly(8)
                2 -> parts[key ushr 3] = input.exactly(input.varint().toInt())
                5 -> input.exactly(4)
                else -> throw IOException("Not a message")
            }
        }
    }

    /** 0 if it isn't there, as for whoever wrote it that's the same. */
    fun number(field: Int): Int = numbers[field]?.toInt() ?: 0

    fun text(field: Int): String = parts[field]?.decodeToString().orEmpty()

    fun bytes(field: Int): ByteArray? = parts[field]

    fun message(field: Int): ProtoMessage? = parts[field]?.let(::ProtoMessage)

    companion object {
        private const val MAX_BYTES = 1024 * 1024

        fun readDelimited(input: InputStream): ProtoMessage = ProtoMessage(input.exactly(input.varint().toInt()))

        private fun InputStream.exactly(count: Int): ByteArray {
            if (count !in 0..MAX_BYTES) throw IOException("Too long")
            val bytes = ByteArray(count)
            var at = 0
            while (at < count) at += read(bytes, at, count - at).also { if (it < 0) throw EOFException() }
            return bytes
        }

        private fun InputStream.varint(): Long {
            var value = 0L
            for (shift in 0..<64 step 7) {
                val byte = read().also { if (it < 0) throw EOFException() }
                value = value or ((byte and 0x7f).toLong() shl shift)
                if (byte and 0x80 == 0) return value
            }
            throw IOException("Not a number")
        }
    }
}
