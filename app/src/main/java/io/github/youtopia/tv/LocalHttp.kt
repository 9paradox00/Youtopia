package io.github.youtopia.tv

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI

internal class LocalAnswer(val status: Int, val headers: Map<String, String>, val text: String)

/**
 * Asks a device in the home network. They only speak plain HTTP, which Android doesn't let an app use to some addresses and
 * not to others: allowed, it'd be allowed for the whole Internet. So it's done by hand, and only to the device itself.
 */
internal object LocalHttp {
    /** @param device where [url] has to be, or else it isn't asked */
    fun ask(url: String, device: InetAddress, form: String? = null, newSocket: () -> Socket = ::Socket, connectMs: Int = TIMEOUT_MS): LocalAnswer {
        val uri = try { URI(url) } catch (e: Exception) { throw IOException("Not an address", e) }
        if (uri.scheme != "http" || uri.host != device.hostAddress) throw IOException("Not on the device")
        return newSocket().use { socket ->
            socket.soTimeout = TIMEOUT_MS
            socket.connect(InetSocketAddress(device, if (uri.port < 0) 80 else uri.port), connectMs)
            val body = form?.toByteArray()
            val head = buildString {
                append(if (body == null) "GET " else "POST ").append(uri.rawPath.ifEmpty { "/" })
                uri.rawQuery?.let { append('?').append(it) }
                append(" HTTP/1.1\r\nHost: ").append(uri.rawAuthority).append("\r\nConnection: close\r\n")
                // Some TVs only let YouTube's own pages in.
                append("Origin: https://www.youtube.com\r\n")
                if (body != null) append("Content-Type: text/plain; charset=utf-8\r\nContent-Length: ").append(body.size).append("\r\n")
                append("\r\n")
            }
            socket.getOutputStream().run {
                write(head.toByteArray() + (body ?: ByteArray(0)))
                flush()
            }
            read(socket.getInputStream().buffered())
        }
    }

    internal fun read(input: InputStream): LocalAnswer {
        val status = input.line().split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("Not HTTP")
        val headers = generateSequence { input.line().ifEmpty { null } }.take(MAX_HEADERS)
            .associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':', "").trim() }
        val body = ByteArrayOutputStream()
        fun take(count: Int) {
            if (body.size() + count > MAX_BYTES) throw IOException("Too long")
            repeat(count) { body.write(input.read().also { if (it < 0) throw IOException("Cut short") }) }
        }
        val length = headers["content-length"]?.toIntOrNull()
        when {
            headers["transfer-encoding"].equals("chunked", ignoreCase = true) -> while (true) {
                val size = input.line().substringBefore(';').trim().toIntOrNull(16)?.takeIf { it >= 0 } ?: throw IOException("Not a length")
                if (size == 0) break
                take(size)
                input.line()
            }
            length != null -> take(length.coerceAtLeast(0))
            else -> while (body.size() < MAX_BYTES) body.write(input.read().also { if (it < 0) return LocalAnswer(status, headers, body.toString("UTF-8")) })
        }
        return LocalAnswer(status, headers, body.toString("UTF-8"))
    }

    private fun InputStream.line(): String {
        val line = StringBuilder()
        while (true) {
            val byte = read()
            if (byte < 0 || byte == '\n'.code) return line.toString().trimEnd('\r')
            if (line.length >= MAX_LINE) throw IOException("Too long")
            line.append(byte.toChar())
        }
    }

    const val TIMEOUT_MS = 3_000
    private const val MAX_HEADERS = 100
    private const val MAX_LINE = 8 * 1024
    private const val MAX_BYTES = 256 * 1024
}
