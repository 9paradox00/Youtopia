package io.github.youtopia.tv

import java.io.EOFException
import java.io.IOException
import java.math.BigInteger
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

/** To say goodbye the socket has to write, which the main thread may not do. */
internal fun Socket.closeElsewhere() {
    thread(name = "TvClose") { try { close() } catch (_: IOException) {} }
}

/**
 * The phone as the whole remote control of a TV with Android: also turns it off and on, and works in any app there. The TV
 * itself takes it, the way it does from the Google TV app. Fire TV hasn't got it.
 *
 * The messages are those described by https://github.com/tronikos/androidtvremote2 (Apache-2.0).
 */
class FullRemote(private val identity: () -> RemoteIdentity, private val name: String, private val newSocket: () -> Socket = ::Socket) {
    /** Whether the TV may be linked, or is there at all. It answers even while it's off. */
    suspend fun isThere(address: InetAddress): Boolean = runInterruptible(Dispatchers.IO) {
        try {
            newSocket().use { it.connect(InetSocketAddress(address, CONTROL_PORT), THERE_MS) }
            true
        } catch (_: IOException) {
            false
        }
    }

    /** Has the TV show a code, for [Linking.finish]. */
    suspend fun link(address: InetAddress): Linking = runInterruptible(Dispatchers.IO) {
        val identity = identity()
        val socket = connect(address, LINK_PORT, identity, fingerprint = null)
        try {
            Linking(socket, identity).apply { begin(name) }
        } catch (e: Exception) {
            socket.close()
            throw e
        }
    }

    /** @param fingerprint what [Linking.finish] gave. Null if the TV doesn't know this phone any more. */
    suspend fun connect(address: InetAddress, fingerprint: String): FullSession? = runInterruptible(Dispatchers.IO) {
        try {
            FullSession.begin(connect(address, CONTROL_PORT, identity(), fingerprint))
        } catch (e: SSLException) {
            // Cut off is not refused.
            if (generateSequence<Throwable>(e) { it.cause }.any { it is EOFException }) throw e
            null
        }
    }

    private fun connect(address: InetAddress, port: Int, identity: RemoteIdentity, fingerprint: String?): SSLSocket {
        val context = SSLContext.getInstance("TLS")
        context.init(arrayOf(OwnKey(identity)), arrayOf(OneTv(fingerprint)), null)
        val plain = newSocket()
        try {
            plain.connect(InetSocketAddress(address, port), CONNECT_MS)
            // The TV looks for a sign of life every 5 seconds.
            plain.soTimeout = SILENCE_MS
            plain.tcpNoDelay = true
            val socket = context.socketFactory.createSocket(plain, address.hostAddress, port, true) as SSLSocket
            socket.startHandshake()
            return socket
        } catch (e: Exception) {
            plain.close()
            throw e
        }
    }

    /** While the TV shows a code. */
    class Linking internal constructor(private val socket: SSLSocket, private val identity: RemoteIdentity) {
        internal fun begin(name: String) {
            say { message(10) { text(1, "atvremote").text(2, name) } }
            await(11)
            say { message(20) { message(1, HEX_CODE).number(3, INPUT) } }
            await(20)
            say { message(30) { message(1, HEX_CODE).number(2, INPUT) } }
            await(31)
        }

        /** @return what to know the TV by from now on, null if the [code] is a wrong one: the TV has to show another then */
        suspend fun finish(code: String): String? = runInterruptible(Dispatchers.IO) {
            val bytes = code.takeIf { it.length == CODE_LENGTH }?.chunked(2)?.map { it.toIntOrNull(16) ?: return@runInterruptible null }
                ?: return@runInterruptible null
            val tv = socket.session.peerCertificates.first() as X509Certificate
            val secret = MessageDigest.getInstance("SHA-256").apply {
                for (key in listOf(identity.certificate.publicKey, tv.publicKey)) {
                    update((key as RSAPublicKey).modulus.unsigned())
                    update(key.publicExponent.unsigned())
                }
                bytes.drop(1).forEach { update(it.toByte()) }
            }.digest()
            if (secret[0] != bytes[0].toByte()) return@runInterruptible null
            say { message(40) { bytes(1, secret) } }
            await(41)
            tv.fingerprint()
        }

        fun close() = socket.closeElsewhere()

        private fun say(write: ProtoWriter.() -> Unit) = socket.outputStream.run {
            write(ProtoWriter().number(1, 2).number(2, OK).apply(write).delimited())
            flush()
        }

        private fun await(field: Int) {
            val answer = ProtoMessage.readDelimited(socket.inputStream)
            if (answer.number(2) != OK || answer.bytes(field) == null) throw IOException("The TV refused: ${answer.number(2)}")
        }

        private fun BigInteger.unsigned() = toByteArray().let { if (it[0] == 0.toByte()) it.copyOfRange(1, it.size) else it }

        private companion object {
            const val OK = 200
            const val INPUT = 1

            /** 6 digits, some of them letters. */
            val HEX_CODE: ProtoWriter.() -> Unit = { number(1, 3).number(2, CODE_LENGTH) }
        }
    }

    private class OwnKey(private val identity: RemoteIdentity) : X509ExtendedKeyManager() {
        override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = ALIAS
        override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(ALIAS)
        override fun getCertificateChain(alias: String?): Array<X509Certificate> = arrayOf(identity.certificate)
        override fun getPrivateKey(alias: String?): PrivateKey = identity.key
        override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?) = null
        override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?) = null
    }

    /** Nobody vouches for a TV but itself: it's the one that has been linked, or else one to be linked by the code on it. */
    @Suppress("CustomX509TrustManager")
    private class OneTv(private val fingerprint: String?) : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = throw CertificateException()

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            val tv = chain?.firstOrNull() ?: throw CertificateException()
            if (fingerprint != null && tv.fingerprint() != fingerprint) throw CertificateException("Another TV")
        }

        override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
    }

    companion object {
        const val CODE_LENGTH = 6
        private const val CONTROL_PORT = 6466
        private const val LINK_PORT = 6467
        private const val CONNECT_MS = 5_000
        private const val THERE_MS = 1_500
        private const val SILENCE_MS = 16_000
        private const val ALIAS = "phone"

        private fun X509Certificate.fingerprint() = MessageDigest.getInstance("SHA-256").digest(publicKey.encoded).joinToString("") { "%02x".format(it) }
    }
}
