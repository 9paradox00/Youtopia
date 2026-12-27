package io.github.youtopia.tv

import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.UUID

/** What a TV knows this phone by: a key of its own, and a certificate that only says which key it is. */
class RemoteIdentity(val key: PrivateKey, val certificate: X509Certificate) {
    companion object {
        /** The one in [folder], or a new one. Takes a moment. */
        fun of(folder: File): RemoteIdentity {
            val keyFile = folder.resolve("tv.key")
            val certificateFile = folder.resolve("tv.crt")
            if (keyFile.exists() && certificateFile.exists()) {
                try {
                    return read(keyFile.readBytes(), certificateFile.readBytes())
                } catch (_: Exception) {
                    // Damaged. The TVs have to be linked anew.
                }
            }
            val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val certificate = certificate(pair.public.encoded, pair.private)
            keyFile.writeBytes(pair.private.encoded)
            certificateFile.writeBytes(certificate)
            return read(pair.private.encoded, certificate)
        }

        private fun read(key: ByteArray, certificate: ByteArray) = RemoteIdentity(
            KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(key)),
            CertificateFactory.getInstance("X.509").generateCertificate(certificate.inputStream()) as X509Certificate,
        )

        /** Android can only make one along with a key that never leaves its keystore, and those aren't good for TLS on every phone. */
        private fun certificate(publicKey: ByteArray, key: PrivateKey): ByteArray {
            // SHA-256 with RSA.
            val algorithm = der(0x30, der(0x06, byteArrayOf(0x2a, 0x86.toByte(), 0x48, 0x86.toByte(), 0xf7.toByte(), 0x0d, 1, 1, 11)), der(0x05))
            val name = der(0x30, der(0x31, der(0x30, der(0x06, byteArrayOf(0x55, 4, 3)), der(0x0c, ownName().toByteArray()))))
            // The clock of a TV may be wrong.
            val validity = der(0x30, der(0x17, "200101000000Z".toByteArray()), der(0x18, "20990101000000Z".toByteArray()))
            val version = der(0xa0, der(0x02, byteArrayOf(2)))
            val content = der(0x30, version, der(0x02, BigInteger.valueOf(System.currentTimeMillis()).toByteArray()), algorithm, name, validity, name, publicKey)
            val signature = Signature.getInstance("SHA256withRSA").apply {
                initSign(key)
                update(content)
            }.sign()
            return der(0x30, content, algorithm, der(0x03, byteArrayOf(0) + signature))
        }

        /** A TV knows only the last one of those with the same name: a second phone at home would unlink the first. */
        private fun ownName() = "Youtopia/" + UUID.randomUUID()

        private fun der(tag: Int, vararg parts: ByteArray): ByteArray = ByteArrayOutputStream().apply {
            val size = parts.sumOf { it.size }
            write(tag)
            when {
                size < 0x80 -> write(size)
                size < 0x100 -> { write(0x81); write(size) }
                else -> { write(0x82); write(size shr 8); write(size and 0xff) }
            }
            parts.forEach(::write)
        }.toByteArray()
    }
}
