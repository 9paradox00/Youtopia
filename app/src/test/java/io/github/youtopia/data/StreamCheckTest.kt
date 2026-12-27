package io.github.youtopia.data

import android.app.Application
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class StreamCheckTest {
    private var range: String? = null

    private fun check(status: Int?) = StreamCheck { url ->
        object : HttpURLConnection(URL(url)) {
            override fun setRequestProperty(key: String, value: String) {
                range = value
            }
            override fun getResponseCode() = status ?: throw IOException("No route")
            override fun getInputStream() = ByteArray(1).inputStream()
            override fun getErrorStream() = null
            override fun connect() = Unit
            override fun disconnect() = Unit
            override fun usingProxy() = false
        }
    }

    @Test
    fun theLastByteIsAskedFor() = runTest {
        assertTrue(check(403).isRefused("https://a.example/v?itag=251&clen=1000"))
        assertEquals("bytes=999-999", range)
        assertFalse(check(206).isRefused("https://a.example/v?itag=251&clen=1000"))
    }

    @Test
    fun withoutAnAnswerItIsUpToThePlayer() = runTest {
        assertFalse(check(null).isRefused("https://a.example/v?clen=1000"))
        assertFalse(check(503).isRefused("https://a.example/v?clen=1000"))
        range = null
        assertFalse(check(403).isRefused("https://a.example/v?itag=251"))
        assertNull(range)
    }
}
