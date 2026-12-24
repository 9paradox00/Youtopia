package io.github.youtopia.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.SystemClock
import android.util.Log
import com.liskovsoft.sharedutils.okhttp.OkHttpManager
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.Dns
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.Protocol

/**
 * What [HttpStack] does for videos and pictures, for the core's requests: an address that's known is used at once, and
 * asked for anew meanwhile. Names are looked up by [system], the way the phone is set to.
 *
 * @param inBackground runs what nobody waits for
 * @param now in milliseconds
 */
class RememberedDns(
    private val system: Dns = Dns.SYSTEM,
    private val inBackground: (() -> Unit) -> Unit,
    private val now: () -> Long = SystemClock::elapsedRealtime,
) : Dns {
    private class Known(val addresses: List<InetAddress>, val atMs: Long)

    private val known = ConcurrentHashMap<String, Known>()
    private val asked = ConcurrentHashMap.newKeySet<String>()

    override fun lookup(hostname: String): List<InetAddress> {
        val found = known[hostname]
        val ageMs = now() - (found?.atMs ?: 0)
        if (found == null || ageMs > REMEMBERED_MS) return ask(hostname)
        if (ageMs > FRESH_MS) prepare(hostname)
        return found.addresses
    }

    /** Asks in advance. */
    fun prepare(hostname: String) {
        if (!asked.add(hostname)) return
        inBackground {
            try {
                ask(hostname)
            } catch (_: UnknownHostException) {
                // Whoever needs it asks again.
            } finally {
                asked.remove(hostname)
            }
        }
    }

    /** For when nothing answers there any more. */
    fun forget(hostname: String) {
        known.remove(hostname)
    }

    /** Another network may have servers of its own. */
    fun forgetAll() = known.clear()

    private fun ask(hostname: String): List<InetAddress> =
        system.lookup(hostname).also { known[hostname] = Known(it, now()) }

    companion object {
        private const val FRESH_MS = 60_000L
        private const val REMEMBERED_MS = 6 * 60 * 60_000L
        private const val YOUTUBE = "www.youtube.com"

        /**
         * Has the core's client use it, before its first request. The core has no way to set it, so it's put where the
         * core keeps its client. Should that place change with an update, the core goes on as it was made.
         */
        fun giveToCore(context: Context, scope: CoroutineScope) {
            val dns = RememberedDns(inBackground = { scope.launch(Dispatchers.IO) { it() } })
            val listener = object : EventListener() {
                override fun connectFailed(call: Call, address: InetSocketAddress, proxy: Proxy, protocol: Protocol?, e: java.io.IOException) =
                    dns.forget(call.request().url().host())
            }
            if (!changeClient { it.dns(dns).eventListener(listener) }) return

            context.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(
                object : ConnectivityManager.NetworkCallback() {
                    private var last: Network? = null

                    override fun onAvailable(network: Network) {
                        if (last != null && last != network) dns.forgetAll()
                        last = network
                        dns.prepare(YOUTUBE)
                    }
                },
            )
        }

        internal fun changeClient(change: (OkHttpClient.Builder) -> OkHttpClient.Builder): Boolean = try {
            val manager = OkHttpManager.instance()
            val client = change(manager.client.newBuilder()).build()
            OkHttpManager::class.java.getDeclaredField("mClient").apply { isAccessible = true }.set(manager, client)
            manager.client === client
        } catch (e: ReflectiveOperationException) {
            Log.w("RememberedDns", "The core keeps its client elsewhere: ${e.javaClass.simpleName}")
            false
        }
    }
}
