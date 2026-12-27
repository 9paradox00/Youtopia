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
import java.net.Socket
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onEach

/** The one the phone is in along with the TVs, even if the Internet comes another way. */
class HomeNetwork(private val context: Context) {
    @Volatile
    private var network: Network? = null

    val isThere: Boolean get() = network != null

    /** Whether Android lets the app talk to devices there. Before Android 17 it always did. */
    val isAllowed: Boolean
        get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

    /** Null while there's none. It has to be listened to for the rest to work. */
    val changes: Flow<Network?> = callbackFlow {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(network)
            }

            override fun onLost(network: Network) {
                if (this@HomeNetwork.network == network) trySend(null)
            }
        }
        trySend(null)
        // Any of the transports will do. A VPN isn't one of them.
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            .build()
        connectivity.registerNetworkCallback(request, callback)
        awaitClose { connectivity.unregisterNetworkCallback(callback) }
    }.onEach { network = it }.distinctUntilChanged().conflate()

    fun newSocket(): Socket = Socket().also { socket -> bind { it.bindSocket(socket) } }

    fun bind(socket: DatagramSocket) = bind { it.bindSocket(socket) }

    /** Under some VPNs an app can't choose. Those that let the home network through do so by themselves. */
    private fun bind(bind: (Network) -> Unit) {
        try {
            network?.let(bind)
        } catch (_: IOException) {
        }
    }
}
