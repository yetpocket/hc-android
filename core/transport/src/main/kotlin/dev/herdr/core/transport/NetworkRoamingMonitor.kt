package dev.herdr.core.transport

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest

/**
 * Watches Android network transitions (Wi-Fi <-> 5G/LTE, VPN, IP address changes)
 * and invokes [onNetworkChanged] so Mosh UDP sockets rebind seamlessly and
 * SSH / herdr-core transports can auto-reconnect without user intervention.
 */
class NetworkRoamingMonitor(
    context: Context,
    private val onNetworkChanged: (summary: String) -> Unit,
) {
    private val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private var registered = false
    private var lastNetworkKey: String? = null

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            notifyIfChanged(network, "available")
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            val addrs = linkProperties.linkAddresses.joinToString(",") { it.address.hostAddress.orEmpty() }
            notifyIfChanged(network, "ip:$addrs")
        }

        override fun onLost(network: Network) {
            onNetworkChanged("network-lost")
        }
    }

    private fun notifyIfChanged(network: Network, detail: String) {
        val key = "${network.networkHandle}:$detail"
        if (lastNetworkKey != null && lastNetworkKey != key) {
            onNetworkChanged(detail)
        }
        lastNetworkKey = key
    }

    fun start() {
        val manager = cm ?: return
        if (registered) return
        val req = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching {
            manager.registerNetworkCallback(req, callback)
            registered = true
        }
    }

    fun stop() {
        val manager = cm ?: return
        if (!registered) return
        runCatching { manager.unregisterNetworkCallback(callback) }
        registered = false
    }
}
