package io.github.youtopia.tv

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import androidx.core.content.ContextCompat
import java.io.IOException
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.stateIn

/** The one the phone is in along with the TVs, even if the Internet comes another way. */
class HomeNetwork(private val context: Context, scope: CoroutineScope) {
    val isThere: Boolean get() = network.value != null

    /** Whether Android lets the app talk to devices there. Before Android 17 it always did. */
    val isAllowed: Boolean
        get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

    /** Null while there's none. It has to be listened to for the rest to work. */
    val network: StateFlow<Network?> = callbackFlow {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            private var last: Network? = null

            override fun onAvailable(network: Network) {
                last = network
                trySend(network)
            }

            override fun onLost(network: Network) {
                last = last.takeIf { it != network }
                trySend(last)
            }
        }
        // Any of the transports will do. A VPN isn't one of them.
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            .build()
        connectivity.registerNetworkCallback(request, callback)
        awaitClose { connectivity.unregisterNetworkCallback(callback) }
    }.stateIn(scope, SharingStarted.WhileSubscribed(replayExpirationMillis = 0), null)

    /** The addresses of the others there. In a large network only the ones close to the phone's. */
    fun neighbours(): List<InetAddress> = network.value
        ?.let(context.getSystemService(ConnectivityManager::class.java)::getLinkProperties)
        ?.linkAddresses?.firstOrNull { it.address is Inet4Address && it.address.isSiteLocalAddress }
        ?.let { neighbours(it.address, it.prefixLength) }.orEmpty()

    fun newSocket(): Socket = Socket().also { socket -> bind { it.bindSocket(socket) } }

    fun bind(socket: DatagramSocket) = bind { it.bindSocket(socket) }

    /** Under some VPNs an app can't choose. Those that let the home network through do so by themselves. */
    private fun bind(bind: (Network) -> Unit) {
        try {
            network.value?.let(bind)
        } catch (_: IOException) {
        }
    }
}

/** @param prefix how many bits of the IPv4 address [own] are the network's */
internal fun neighbours(own: InetAddress, prefix: Int): List<InetAddress> {
    val bytes = own.address
    val size = 1 shl (32 - prefix.coerceIn(24, 32))
    val last = bytes[3].toInt() and 0xFF
    val first = last / size * size
    // The first address is the network itself, and the last one is for everybody in it.
    return (first + 1 until first + size - 1).filter { it != last }
        .map { InetAddress.getByAddress(byteArrayOf(bytes[0], bytes[1], bytes[2], it.toByte())) }
}
