package dev.herdr.core.transport

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * Native Android mDNS / Bonjour `_ssh._tcp.` discovery for local Herdr/SSH servers.
 */
data class DiscoveredSshServer(
    val serviceName: String,
    val hostAddress: String,
    val port: Int = 22,
)

class BonjourSshDiscovery(private val context: Context) {

    companion object {
        const val SERVICE_TYPE = "_ssh._tcp."
        const val MULTICAST_LOCK_TAG = "HcAndroidBonjourSshDiscovery"
    }

    fun discover(): Flow<List<DiscoveredSshServer>> = callbackFlow {
        val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
        if (nsdManager == null) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }

        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicastLock = runCatching {
            wifiManager?.createMulticastLock(MULTICAST_LOCK_TAG)?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()

        val discovered = ConcurrentHashMap<String, DiscoveredSshServer>()

        val discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (!serviceInfo.serviceType.contains("_ssh._tcp")) return
                @Suppress("DEPRECATION")
                runCatching {
                    nsdManager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(si: NsdServiceInfo, errorCode: Int) {}
                        override fun onServiceResolved(resolved: NsdServiceInfo) {
                            @Suppress("DEPRECATION")
                            val ip = resolved.host?.hostAddress ?: return
                            val port = if (resolved.port > 0) resolved.port else 22
                            val key = "$ip:$port"
                            discovered[key] = DiscoveredSshServer(
                                serviceName = resolved.serviceName.trim(),
                                hostAddress = ip,
                                port = port,
                            )
                            trySend(discovered.values.sortedBy { it.serviceName.lowercase() })
                        }
                    })
                }
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                val removed = discovered.entries.filter { it.value.serviceName == serviceInfo.serviceName }
                removed.forEach { discovered.remove(it.key) }
                trySend(discovered.values.sortedBy { it.serviceName.lowercase() })
            }

            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                runCatching { nsdManager.stopServiceDiscovery(this) }
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }

        runCatching {
            nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
        }

        awaitClose {
            runCatching { nsdManager.stopServiceDiscovery(discoveryListener) }
            runCatching { if (multicastLock?.isHeld == true) multicastLock.release() }
        }
    }
}
