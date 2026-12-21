package io.github.smarttubemobile.data

import io.github.smarttubemobile.data.YouTubeLink.ToChannel
import io.github.smarttubemobile.data.YouTubeLink.ToPlaylist
import io.github.smarttubemobile.data.YouTubeLink.ToVideo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeLinkTest {
    @Test
    fun videos() {
        for (address in listOf(
            "https://www.youtube.com/watch?v=aqz-KE-bpKQ",
            "http://youtube.com/watch?feature=share&v=aqz-KE-bpKQ",
            "https://m.youtube.com/watch?v=aqz-KE-bpKQ&pp=ygU%3D",
            "https://music.youtube.com/watch?v=aqz-KE-bpKQ",
            "https://youtu.be/aqz-KE-bpKQ?si=AbC_123",
            "HTTPS://YouTu.be/aqz-KE-bpKQ",
            "https://www.youtube.com/live/aqz-KE-bpKQ?si=x",
            "https://www.youtube.com/embed/aqz-KE-bpKQ",
            "https://www.youtube.com/v/aqz-KE-bpKQ",
        )) assertEquals(address, ToVideo("aqz-KE-bpKQ"), YouTubeLink.find(address))
        assertEquals(ToVideo("aqz-KE-bpKQ", isShorts = true), YouTubeLink.find("https://youtube.com/shorts/aqz-KE-bpKQ?feature=share"))
    }

    @Test
    fun timeToBeginAt() {
        fun start(time: String) = (YouTubeLink.find("https://youtu.be/aqz-KE-bpKQ$time") as ToVideo).startMs
        assertEquals(90_000L, start("?t=90"))
        assertEquals(90_000L, start("?si=x&t=90s"))
        assertEquals(90_000L, start("?t=1m30s"))
        assertEquals(3_723_000L, start("?t=1h2m3s"))
        assertEquals(120_000L, start("#t=2m"))
        assertEquals(15_000L, start("?start=15"))
        assertNull(start("?t=0"))
        assertNull(start("?t=soon"))
        assertNull(start("?t="))
        assertNull(start("?t=99999999999999999999"))
    }

    @Test
    fun playlists() {
        assertEquals(ToPlaylist("PL-a_1"), YouTubeLink.find("https://www.youtube.com/playlist?list=PL-a_1&si=x"))
        assertEquals(ToPlaylist("PL-a_1"), YouTubeLink.find("https://www.youtube.com/embed/videoseries?list=PL-a_1"))
        assertEquals(ToVideo("aqz-KE-bpKQ", playlistId = "PL-a_1"), YouTubeLink.find("https://www.youtube.com/watch?v=aqz-KE-bpKQ&list=PL-a_1&index=3"))
    }

    @Test
    fun channels() {
        assertEquals(ToChannel("UC4a-Gbdw7vOaccHmFo40b9g"), YouTubeLink.find("https://www.youtube.com/channel/UC4a-Gbdw7vOaccHmFo40b9g/videos"))
        assertEquals(ToChannel("@@khanacademy"), YouTubeLink.find("https://www.youtube.com/@khanacademy?si=x"))
        assertEquals(ToChannel("@@khanacademy"), YouTubeLink.find("https://youtube.com/@khanacademy/playlists"))
        assertEquals(ToChannel("@@Наука"), YouTubeLink.find("https://youtube.com/@%D0%9D%D0%B0%D1%83%D0%BA%D0%B0"))
        assertEquals(ToChannel("@khanacademy"), YouTubeLink.find("https://www.youtube.com/c/khanacademy"))
        assertEquals(ToChannel("@khanacademy"), YouTubeLink.find("https://www.youtube.com/user/khanacademy"))
    }

    @Test
    fun addressAmongOtherText() {
        assertEquals(ToVideo("aqz-KE-bpKQ"), YouTubeLink.find("Посмотри (https://youtu.be/aqz-KE-bpKQ), это весело"))
        assertEquals(ToVideo("aqz-KE-bpKQ"), YouTubeLink.find("https://example.com/a\nhttps://youtu.be/aqz-KE-bpKQ."))
    }

    @Test
    fun othersAreLeftAlone() {
        for (text in listOf(
            "", "watch?v=aqz-KE-bpKQ", "https://example.com/watch?v=aqz-KE-bpKQ", "https://notyoutube.com/watch?v=aqz-KE-bpKQ",
            "https://youtube.com.example.com/watch?v=aqz-KE-bpKQ", "https://www.youtube.com/", "https://www.youtube.com/watch",
            "https://www.youtube.com/watch?v=short", "https://www.youtube.com/feed/history", "https://www.youtube.com/@",
            "https://youtu.be/", "https://www.youtube.com/channel/../../x", "https://[bad/watch?v=aqz-KE-bpKQ",
        )) assertNull(text, YouTubeLink.find(text))
    }
}
