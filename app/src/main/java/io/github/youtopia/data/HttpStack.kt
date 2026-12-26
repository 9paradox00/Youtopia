package io.github.youtopia.data

import android.content.Context
import android.net.http.DnsOptions
import android.net.http.HttpEngine
import android.os.Build
import android.os.ext.SdkExtensions
import android.util.Log
import androidx.annotation.ChecksSdkIntAtLeast
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Duration

/**
 * Android's own HTTP engine, the one from Chrome, for videos and pictures. Its gain is in mobile networks:
 *
 * - YouTube gives every video a server of its own, and to find the address of one takes up to a second where the name
 *   server is far away. This remembers the addresses, uses them at once and checks them meanwhile.
 * - It needs fewer round trips to connect (QUIC), and one connection for all that comes from a server.
 *
 * Names are still looked up the way the phone is set to, private DNS included.
 *
 * @property engine null on Android 11 and older, and on later ones without their updates: there everything goes through the
 * older client
 */
class HttpStack(context: Context) {
    val engine: HttpEngine? = if (hasHttpEngine()) create(context) else null

    fun open(url: String): HttpURLConnection {
        val address = URL(url)
        val isForEngine = address.protocol == "https"
        return (if (isForEngine && hasHttpEngine()) engine?.openConnection(address) else null) as? HttpURLConnection
            ?: address.openConnection() as HttpURLConnection
    }

    @androidx.annotation.RequiresExtension(Build.VERSION_CODES.S, 7)
    private fun create(context: Context): HttpEngine? = try {
        val folder = File(context.cacheDir, "http").apply { mkdirs() }
        HttpEngine.Builder(context)
            .setStoragePath(folder.path)
            // Not for what is loaded, but it's what keeps how to reach a server quicker the next time.
            .setEnableHttpCache(HttpEngine.Builder.HTTP_CACHE_DISK_NO_HTTP, CACHE_BYTES)
            .setDnsOptions(
                DnsOptions.Builder()
                    .setStaleDns(DnsOptions.DNS_OPTION_ENABLED)
                    .setStaleDnsOptions(
                        DnsOptions.StaleDnsOptions.Builder()
                            .setFreshLookupTimeout(FRESH_LOOKUP)
                            .setMaxExpiredDelay(REMEMBERED)
                            // What was kept from the last time counts as another network.
                            .setAllowCrossNetworkUsage(DnsOptions.DNS_OPTION_ENABLED)
                            .build(),
                    )
                    .setPersistHostCache(DnsOptions.DNS_OPTION_ENABLED)
                    // By default once a minute, and the app may be gone by then.
                    .setPersistHostCachePeriod(KEPT_AFTER)
                    .build(),
            )
            .build()
    } catch (e: Exception) {
        // It's a part of the system that's updated on its own.
        Log.w("HttpStack", "No engine: ${e.javaClass.simpleName}")
        null
    }

    private companion object {
        const val CACHE_BYTES = 1024 * 1024L

        /** A near name server answers sooner, and then its answer is used. */
        val FRESH_LOOKUP: Duration = Duration.ofMillis(50)
        val KEPT_AFTER: Duration = Duration.ofSeconds(5)
        val REMEMBERED: Duration = Duration.ofDays(1)
    }
}

/** Whether this Android has the engine: it came with an update of a part of the system. */
@ChecksSdkIntAtLeast(api = 7, extension = Build.VERSION_CODES.S)
internal fun hasHttpEngine(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 7
