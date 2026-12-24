package io.github.youtopia.data

import android.app.Application
import com.liskovsoft.sharedutils.okhttp.OkHttpManager
import java.net.InetAddress
import java.net.UnknownHostException
import okhttp3.Dns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RememberedDnsTest {
    private var nowMs = 0L
    private var asked = 0
    private var isDown = false
    private val waiting = mutableListOf<() -> Unit>()
    private val dns = RememberedDns(
        system = Dns { if (isDown) throw UnknownHostException(it) else listOf(address(++asked)) },
        inBackground = { waiting += it },
        now = { nowMs },
    )

    private fun address(n: Int): InetAddress = InetAddress.getByAddress(byteArrayOf(10, 0, 0, n.toByte()))
    private fun lookup() = dns.lookup("a.example").single()
    private fun runWaiting() = waiting.toList().also { waiting.clear() }.forEach { it() }

    @Test
    fun knownAddressIsUsedAtOnceAndCheckedMeanwhile() {
        assertEquals(address(1), lookup())
        nowMs = 30_000
        assertEquals(address(1), lookup())
        assertTrue(waiting.isEmpty())

        nowMs = 10 * 60_000
        assertEquals(address(1), lookup())
        assertEquals(address(1), lookup())
        assertEquals("asked for once at a time", 1, waiting.size)
        runWaiting()
        assertEquals(address(2), lookup())
    }

    @Test
    fun knownAddressServesWhileNamesCannotBeLookedUp() {
        lookup()
        isDown = true
        nowMs = 10 * 60_000
        assertEquals(address(1), lookup())
        runWaiting()
        assertEquals(address(1), lookup())

        nowMs = 24 * 60 * 60_000
        assertThrows(UnknownHostException::class.java) { lookup() }
    }

    @Test
    fun addressIsForgottenWhenNothingAnswersThereOrTheNetworkIsAnother() {
        lookup()
        dns.forget("a.example")
        assertEquals(address(2), lookup())
        dns.forgetAll()
        assertEquals(address(3), lookup())
    }

    /** Fails if an update of the core has moved it. */
    @Test
    fun coreTakesTheClientItIsGiven() {
        assertTrue(RememberedDns.changeClient { it.dns(dns) })
        assertSame(dns, OkHttpManager.instance().client.dns())
    }
}
