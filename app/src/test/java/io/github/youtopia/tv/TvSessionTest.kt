package io.github.youtopia.tv

import android.app.Application
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TvSessionTest {
    private class Asked(val url: String, val status: Int, val answer: String) : HttpURLConnection(URL(url)) {
        val body = ByteArrayOutputStream()
        override fun getOutputStream() = body
        override fun getResponseCode() = status
        override fun getInputStream(): InputStream = answer.byteInputStream()
        override fun getErrorStream(): InputStream = answer.byteInputStream()
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        fun has(field: String) = field in url.substringAfter('?').split('&') || field in body.toString().split('&')
    }

    private val asked = mutableListOf<Asked>()
    private var status = 200
    private fun open(url: String): HttpURLConnection = Asked(url, status, "9\n[1,7,299]").also { asked += it }

    @Test
    fun `goes on where it was left, and only asks whether it's still known`() = runBlocking {
        val session = TvSession(::open, mapOf("loungeIdToken" to "token"), """[[0,["c","first","",8]],[1,["S","second"]],[5,["noop"]]]""")
        session.pause()
        val left = Json.decodeFromString<LeftSession>(Json.encodeToString(session.left))
        val remote = TvRemote(::open, "Phone", "id")
        val again = remote.resume(left)!!
        again.play()
        val (paused, known, played) = asked
        assertTrue(paused.has("RID=2") && paused.has("ofs=0") && paused.has("req0__sc=pause"))
        assertEquals("the TV isn't told anything", "count=0", known.body.toString())
        assertTrue(known.has("RID=3") && known.has("SID=first") && known.has("gsessionid=second") && known.has("AID=5") && known.has("loungeIdToken=token"))
        assertTrue(played.has("RID=4") && played.has("ofs=1") && played.has("req0__sc=play"))
        status = 400
        assertNull(remote.resume(left))
    }
}
