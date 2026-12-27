package io.github.youtopia.data

import android.app.Application
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class StreamServerTest {
    private val asked = mutableListOf<String>()

    private fun server(fails: Boolean = false) = StreamServer { url ->
        asked += url
        object : HttpURLConnection(URL(url)) {
            override fun connect() = Unit
            override fun disconnect() = Unit
            override fun usingProxy() = false
            override fun getResponseCode() = if (fails) throw IOException("No network") else 204
            override fun getInputStream() = ByteArray(0).inputStream()
        }
    }

    @Test
    fun nothingOfTheStreamIsAskedFor() = runTest {
        server().connect("https://r1.googlevideo.com/videoplayback?itag=248&sig=secret")
        assertEquals(listOf("https://r1.googlevideo.com/generate_204"), asked)
    }

    @Test
    fun failureIsLeftToThePlayer() = runTest { server(fails = true).connect("https://r1.googlevideo.com/videoplayback") }
}
