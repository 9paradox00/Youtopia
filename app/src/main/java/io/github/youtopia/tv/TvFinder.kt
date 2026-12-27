package io.github.youtopia.tv

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible

/**
 * A TV in the home network that YouTube can be opened on.
 *
 * @property id its own, the same each time
 * @property apps where the apps on it are asked about and opened
 * @property isSmartTube or else it's YouTube's own app
 * @property android its version, null if it isn't told
 */
data class NearTv(val id: String, val name: String, val address: InetAddress, val apps: String, val isSmartTube: Boolean, val android: Int? = null)

/**
 * Looks for TVs the way YouTube does: one question to the whole home network, which those that can be sent videos to answer
 * (DIAL, http://www.dial-multiscreen.org). SmartTube does as well once "Show in YouTube cast list" is on in its settings.
 *
 * @param wifi binds a socket to the home network, for when there's another one as well
 */
class TvFinder(private val newSocket: () -> Socket = ::Socket, private val wifi: (DatagramSocket) -> Unit = {}) {
    suspend fun find(): List<NearTv> = coroutineScope {
        answers().map { (address, answer) ->
            async {
                try {
                    runInterruptible(Dispatchers.IO) { describe(address, answer) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: IOException) {
                    null
                }
            }
        }.awaitAll().filterNotNull().distinctBy { it.id }
    }

    private suspend fun answers(): Map<InetAddress, String> = runInterruptible(Dispatchers.IO) {
        val found = LinkedHashMap<InetAddress, String>()
        DatagramSocket().use { socket ->
            wifi(socket)
            val question = QUESTION.toByteArray()
            val everyone = InetAddress.getByName("239.255.255.250")
            // They get lost now and then.
            for (wait in WAITS_MS) {
                socket.send(DatagramPacket(question, question.size, everyone, 1900))
                val until = System.nanoTime() + wait * 1_000_000L
                while (true) {
                    val left = (until - System.nanoTime()) / 1_000_000
                    if (left <= 0) break
                    socket.soTimeout = left.toInt()
                    val packet = DatagramPacket(ByteArray(2048), 2048)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        break
                    }
                    String(packet.data, 0, packet.length).let { if (it.header("location") != null) found[packet.address] = it }
                }
            }
        }
        found
    }

    /** @param found what it has answered to the question */
    internal fun describe(address: InetAddress, found: String): NearTv? {
        val location = found.header("location") ?: return null
        val answer = LocalHttp.ask(location, address, newSocket = newSocket)
        if (answer.status != 200) return null
        val apps = answer.headers["application-url"]?.trimEnd('/') ?: return null
        val id = answer.text.tag("UDN")?.removePrefix("uuid:")?.ifEmpty { null } ?: return null
        val isSmartTube = answer.text.tag("manufacturer") == "SmartTube"
        // Not everything that answers has YouTube.
        if (LocalHttp.ask("$apps/YouTube", address, newSocket = newSocket).status != 200) return null
        val name = answer.text.tag("friendlyName").orEmpty().let { if (isSmartTube) it.replace(OWN_NAME, "") else it }
        return NearTv(id, name.ifBlank { answer.text.tag("modelName") ?: "TV" }.trim(), address, apps, isSmartTube, ANDROID.find(found.header("server").orEmpty())?.groupValues?.get(1)?.toIntOrNull().takeIf { isSmartTube })
    }

    /** Has YouTube opened there. @param code by which the TV can be found afterwards, see [TvRemote.find] */
    suspend fun open(tv: NearTv, code: String) {
        val status = runInterruptible(Dispatchers.IO) { LocalHttp.ask("${tv.apps}/YouTube", tv.address, "pairingCode=$code&theme=cl", newSocket).status }
        if (status !in 200..299) throw IOException("HTTP status $status")
    }

    internal companion object {
        /** How long they're waited for, each time. */
        val WAITS_MS = listOf(700, 1_300)
        const val QUESTION = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 1\r\nST: urn:dial-multiscreen-org:service:dial:1\r\n\r\n"

        /** SmartTube puts its own name after that of the TV: "Living room (SmartTube)". */
        val OWN_NAME = Regex(""" \([^()]*\)$""")

        /** SmartTube tells it: "Linux/14 UPnP/1.0 SmartTube/1.0". */
        val ANDROID = Regex("""^Linux/(\d+)""")

        private fun String.header(name: String): String? = lineSequence().takeIf { startsWith("HTTP/1.1 200") }
            ?.firstOrNull { it.startsWith("$name:", ignoreCase = true) }?.substringAfter(':')?.trim()

        private fun String.tag(name: String): String? = Regex("<$name>([^<]*)</$name>").find(this)?.groupValues?.get(1)?.trim()
            ?.replace("&lt;", "<")?.replace("&gt;", ">")?.replace("&quot;", "\"")?.replace("&apos;", "'")?.replace("&amp;", "&")
    }
}
