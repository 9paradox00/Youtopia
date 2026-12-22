package io.github.youtopia.updates

import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import java.util.zip.ZipException

/** The patch isn't for this APK, or is damaged. */
class BadPatchException(message: String) : Exception(message)

/**
 * Makes a new APK out of the installed one, as told by a patch from tools/release/MakePatch.java, which describes the
 * format. The result is compared with the checksum of the real one.
 */
fun applyPatch(old: ByteBuffer, patch: InputStream, newSize: Long, output: OutputStream) {
    val header = DataInputStream(patch)
    val magic = ByteArray(4).also(header::readFully).decodeToString()
    val size = header.readLong()
    if (magic != "YTP1" || size != newSize) throw BadPatchException("$magic, $size bytes instead of $newSize")
    val checksum = ByteArray(32).also(header::readFully)

    val result = DigestOutputStream(output, MessageDigest.getInstance("SHA-256"))
    try {
        val body = DataInputStream(InflaterInputStream(patch, Inflater(), BUFFER).buffered(BUFFER))
        val taken = ByteArray(BUFFER)
        val added = ByteArray(BUFFER)
        var written = 0L
        var place = 0
        while (written < newSize) {
            val alike = body.readVarint()
            val fresh = body.readVarint()
            val move = body.readVarint().let { (it ushr 1) xor -(it and 1) }
            if (alike < 0 || fresh < 0 || written + alike + fresh > newSize) throw BadPatchException("Longer than $newSize")
            if (alike > 0 && (place < 0 || place.toLong() + alike > old.capacity())) throw BadPatchException("Out of the old APK")
            inPieces(alike) { done, count ->
                body.readFully(added, 0, count)
                old.position(place + done)
                old.get(taken, 0, count)
                for (i in 0 until count) taken[i] = (taken[i] + added[i]).toByte()
                result.write(taken, 0, count)
            }
            inPieces(fresh) { _, count ->
                body.readFully(added, 0, count)
                result.write(added, 0, count)
            }
            written += alike + fresh
            place += move
        }
    } catch (e: ZipException) {
        throw BadPatchException("Damaged: ${e.message}")
    }
    if (!result.messageDigest.digest().contentEquals(checksum)) throw BadPatchException("Another checksum")
}

private inline fun inPieces(size: Int, write: (done: Int, count: Int) -> Unit) {
    var done = 0
    while (done < size) {
        val count = minOf(size - done, BUFFER)
        write(done, count)
        done += count
    }
}

private fun InputStream.readVarint(): Int {
    var value = 0
    for (shift in 0 until 35 step 7) {
        val byte = read()
        if (byte < 0) throw IOException("The patch has ended early")
        value = value or ((byte and 0x7F) shl shift)
        if (byte and 0x80 == 0) return value
    }
    throw BadPatchException("Not a number")
}

private const val BUFFER = 64 * 1024
