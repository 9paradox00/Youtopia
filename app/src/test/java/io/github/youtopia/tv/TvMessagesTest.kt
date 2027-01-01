package io.github.youtopia.tv

import android.app.Application
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TvMessagesTest {
    private val here = InetAddress.getLoopbackAddress()

    private fun read(event: String) = TvEvent.read(JSONArray(event))

    @Test
    fun `reads what a TV tells`() {
        assertEquals(
            TvEvent.NowPlaying("abc", TvProgress(TvProgress.State.Playing, 61_500, 120_000)),
            read("""["nowPlaying",{"videoId":"abc","state":"1","currentTime":"61.5","duration":"120"}]"""),
        )
        assertEquals(TvEvent.NowPlaying(null, null), read("""["nowPlaying",{}]"""))
        assertEquals(TvEvent.Volume(40, isMuted = true), read("""["onVolumeChanged",{"volume":"40","muted":"true"}]"""))
        assertEquals(TvEvent.Neighbours(hasPrevious = false, hasNext = true), read("""["onHasPreviousNextChanged",{"hasPrevious":"false","hasNext":"true"}]"""))
        assertEquals(TvEvent.Gone, read("""["loungeScreenDisconnected",{}]"""))
        assertNull(read("""["noop"]"""))
    }

    /** Answers as a TV does to what's asked by its path. */
    private fun serve(answers: (port: Int) -> Map<String, String>, test: (port: Int) -> Unit) = ServerSocket(0, 10, here).use { server ->
        thread(isDaemon = true) {
            while (!server.isClosed) try {
                server.accept().use { socket ->
                    val path = socket.getInputStream().bufferedReader().readLine().split(' ')[1]
                    val answer = answers(server.localPort)[path] ?: "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n"
                    socket.getOutputStream().write(answer.toByteArray())
                }
            } catch (_: Exception) {
                break
            }
        }
        test(server.localPort)
    }

    private fun description(port: Int, name: String, maker: String): String {
        val text = "<root><device><friendlyName>$name</friendlyName><manufacturer>$maker</manufacturer><UDN>uuid:one</UDN></device></root>"
        return "HTTP/1.1 200 OK\r\nApplication-URL: http://127.0.0.1:$port/apps\r\nContent-Length: ${text.length}\r\n\r\n$text"
    }

    private fun answer(port: Int) = "HTTP/1.1 200 OK\r\nLOCATION: http://127.0.0.1:$port/dd.xml\r\nSERVER: Linux/12 UPnP/1.0 SmartTube/1.0\r\n\r\n"

    @Test
    fun `knows SmartTube from YouTube`() {
        val youTube = "/apps/YouTube" to "HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n"
        serve({ mapOf("/dd.xml" to description(it, "A &amp; B (SmartTube)", "SmartTube"), youTube) }) { port ->
            assertEquals(NearTv("one", "A & B", here, "http://127.0.0.1:$port/apps", isSmartTube = true, android = 12), TvFinder().describe(here, answer(port)))
        }
        serve({ mapOf("/dd.xml" to description(it, "TV (2024)", "LG"), youTube) }) { port ->
            assertEquals(NearTv("one", "TV (2024)", here, "http://127.0.0.1:$port/apps", isSmartTube = false), TvFinder().describe(here, answer(port)))
        }
        serve({ mapOf("/dd.xml" to description(it, "A printer", "Someone")) }) { port -> assertNull(TvFinder().describe(here, answer(port))) }
    }

    @Test
    fun `SmartTube is found at its address without a question to all`() {
        val youTube = "/apps/YouTube" to "HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n"
        // Nobody listens there.
        val other = InetAddress.getByName("127.0.0.2")
        serve({ mapOf("/dd.xml" to description(it, "TV (SmartTube)", "SmartTube"), youTube) }) { port ->
            val found = runBlocking { TvFinder(port = port).direct(listOf(other, here)) }
            assertEquals(listOf(NearTv("one", "TV", here, "http://127.0.0.1:$port/apps", isSmartTube = true)), found)
        }
        serve({ mapOf("/dd.xml" to description(it, "TV", "LG"), youTube) }) { port ->
            assertEquals(emptyList<NearTv>(), runBlocking { TvFinder(port = port).direct(listOf(here)) })
        }
    }

    @Test
    fun `the neighbours are those of the same network`() {
        fun of(address: String, prefix: Int) = neighbours(InetAddress.getByName(address), prefix).map { it.hostAddress }
        assertEquals((1..254).filter { it != 14 }.map { "192.168.1.$it" }, of("192.168.1.14", 24))
        assertEquals("not thousands of them", 253, of("10.0.7.200", 16).size)
        assertEquals(listOf("192.168.1.129"), of("192.168.1.130", 30))
        assertEquals(emptyList<String>(), of("192.168.1.130", 32))
    }

    @Test
    fun `an address elsewhere isn't asked`() {
        val elsewhere = "HTTP/1.1 200 OK\r\nLOCATION: http://192.0.2.1/dd.xml\r\n\r\n"
        assertTrue(runCatching { TvFinder().describe(here, elsewhere) }.let { it.isFailure || it.getOrNull() == null })
    }

    @Test
    fun `what's written can be read`() {
        val bytes = ProtoWriter().number(1, 300).text(2, "Привет").message(3) { number(1, 7) }.delimited()
        val message = ProtoMessage.readDelimited(bytes.inputStream())
        assertEquals(300, message.number(1))
        assertArrayEquals("Привет".toByteArray(), message.bytes(2))
        assertNull(message.bytes(9))
    }

    @Test
    fun `the phone vouches for itself`() {
        val folder = kotlin.io.path.createTempDirectory().toFile()
        try {
            val identity = RemoteIdentity.of(folder)
            identity.certificate.verify(identity.certificate.publicKey)
            identity.certificate.checkValidity()
            assertEquals(identity.certificate, RemoteIdentity.of(folder).certificate)
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test
    fun `no two phones have the same name for a TV`() {
        val folders = List(2) { kotlin.io.path.createTempDirectory().toFile() }
        try {
            assertEquals(2, folders.map { RemoteIdentity.of(it).certificate.subjectX500Principal.name }.toSet().size)
        } finally {
            folders.forEach { it.deleteRecursively() }
        }
    }
}
