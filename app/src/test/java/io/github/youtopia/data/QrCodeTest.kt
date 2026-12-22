package io.github.youtopia.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class QrCodeTest {
    private fun web(content: String) = (QrCode.of(content)?.link as? TextLink.Target.Web)?.address

    @Test
    fun `an address leads to its site`() {
        val code = QrCode.of(" https://yatz.ru/vote/yumiliya_nya?n=reactor\n")!!
        assertEquals("yatz.ru", code.site)
        assertEquals("https://yatz.ru/vote/yumiliya_nya?n=reactor", code.text)
        assertEquals(TextLink.Target.Web(code.text), code.link)
        assertEquals("https://EXAMPLE.COM/A", web("HTTPS://EXAMPLE.COM/A"))
        assertEquals("example.com", QrCode.of("HTTPS://EXAMPLE.COM/A")?.site)
        assertEquals("https://www.example.com", web("www.example.com"))
    }

    @Test
    fun `one of YouTube's is opened here`() {
        assertEquals(TextLink.Target.YouTube(YouTubeLink.find("https://youtu.be/dQw4w9WgXcQ")!!), QrCode.of("https://youtu.be/dQw4w9WgXcQ")?.link)
        val other = "https://example.com/?to=https://youtu.be/dQw4w9WgXcQ"
        assertEquals("only has one of YouTube's in it", other, web(other))
    }

    @Test
    fun `an address can't pretend to be another`() {
        assertEquals("evil.com", QrCode.of("https://google.com@evil.com/")?.site)
        assertNull("written backwards", QrCode.of("https://evil.com/\u202Emoc.elgoog")?.link)
        assertEquals("https://evil.com/moc.elgoog", QrCode.of("https://evil.com/\u202Emoc.elgoog")?.text)
    }

    @Test
    fun `all else is only a text`() {
        for (text in listOf("Hello", "WIFI:T:WPA;S:home;P:12345678;;", "intent://scan/#Intent;end", "javascript:alert(1)", "https://", "tel:112")) {
            assertEquals(QrCode(text, null, null), QrCode.of(text))
        }
        assertEquals("a\nb", QrCode.of("a\nb")?.text)
        assertNull(QrCode.of("  \n"))
    }
}
