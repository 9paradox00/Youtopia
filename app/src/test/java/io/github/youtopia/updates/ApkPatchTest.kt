package io.github.youtopia.updates

import io.github.youtopia.release.MakePatch
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** What tools/release/MakePatch.java makes, as the app reads it. */
class ApkPatchTest {
    private val random = Random(1)
    private val old = random.nextBytes(300_000)

    private fun apply(old: ByteArray, patch: ByteArray, size: Int): ByteArray =
        ByteArrayOutputStream().also { applyPatch(ByteBuffer.wrap(old), patch.inputStream(), size.toLong(), it) }.toByteArray()

    private fun assertRestored(old: ByteArray, new: ByteArray): ByteArray {
        val patch = MakePatch.make(old, new)
        assertArrayEquals(new, apply(old, patch, new.size))
        return patch
    }

    @Test
    fun movedAndSlightlyChangedPiecesAreNotDownloaded() {
        val moved = old.copyOfRange(200_000, 300_000) + random.nextBytes(500) + old.copyOfRange(0, 150_000)
        // As the addresses in the code.
        for (i in moved.indices step 40) moved[i] = (moved[i] + 3).toByte()
        val patch = assertRestored(old, moved)
        assertTrue("${patch.size} bytes", patch.size < 10_000)
    }

    @Test
    fun anythingIsRestored() {
        assertRestored(old, old)
        assertRestored(old, random.nextBytes(100_000))
        assertRestored(old, ByteArray(0))
        assertRestored(old, byteArrayOf(1))
        assertRestored(ByteArray(0), old)
        assertRestored(ByteArray(200_000), ByteArray(300_000))
        repeat(200) {
            // Few different bytes, so that there's a lot to be mistaken about.
            val a = ByteArray(random.nextInt(2_000)) { random.nextInt(3).toByte() }
            val b = List(random.nextInt(6)) {
                val from = random.nextInt(a.size + 1)
                a.copyOfRange(from, random.nextInt(from, a.size + 1)) + ByteArray(random.nextInt(30)) { random.nextInt(3).toByte() }
            }.fold(ByteArray(0), ByteArray::plus)
            assertRestored(a, b)
        }
    }

    @Test
    fun patchForAnotherApkIsRefused() {
        val new = old.copyOf().also { it[1000] = 1; it[1001] = 2 }
        val patch = MakePatch.make(old, new)
        val other = old.copyOf().also { it[5000]++ }
        assertThrows(BadPatchException::class.java) { apply(other, patch, new.size) }
        assertThrows(BadPatchException::class.java) { apply(old.copyOf(1000), patch, new.size) }
        assertThrows(BadPatchException::class.java) { apply(old, patch, new.size + 1) }
    }

    @Test
    fun brokenConnectionIsNotABadPatch() {
        val new = random.nextBytes(100_000)
        val patch = MakePatch.make(old, new)
        assertThrows(IOException::class.java) { apply(old, patch.copyOf(patch.size / 2), new.size) }
    }
}
