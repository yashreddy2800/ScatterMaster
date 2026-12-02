package com.scattermaster.app.sync

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DiscoveredMacPeer(
    val serviceName: String,
    val endpointUrl: String,
)

/**
 * Discovers ScatterMasterMac instances advertising `_scattermaster._tcp.` on the same Wi-Fi network
 * via Android NsdManager (zero manual IP typing).
 */
class LanSyncDiscovery(context: Context) {
    private val nsdManager = context.getSystemService(NsdManager::class.java)
    private val _peers = MutableStateFlow<List<DiscoveredMacPeer>>(emptyList())
    val peers: StateFlow<List<DiscoveredMacPeer>> = _peers.asStateFlow()

    private var discoveryListener: NsdManager.DiscoveryListener? = null

    fun start() {
        val mgr = nsdManager ?: return
        if (discoveryListener != null) return
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                discoveryListener = null
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                discoveryListener = null
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (!serviceInfo.serviceType.contains("_scattermaster")) return
                @Suppress("DEPRECATION")
                mgr.resolveService(
                    serviceInfo,
                    object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {}
                        override fun onServiceResolved(resolved: NsdServiceInfo) {
                            val host = resolved.host?.hostAddress ?: return
                            val port = resolved.port.takeIf { it > 0 } ?: 8765
                            val peer = DiscoveredMacPeer(
                                serviceName = resolved.serviceName,
                                endpointUrl = "http://$host:$port",
                            )
                            _peers.value = (_peers.value.filterNot { it.endpointUrl == peer.endpointUrl } + peer)
                        }
                    },
                )
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                _peers.value = _peers.value.filterNot { it.serviceName == serviceInfo.serviceName }
            }
        }
        discoveryListener = listener
        runCatching { mgr.discoverServices("_scattermaster._tcp.", NsdManager.PROTOCOL_DNS_SD, listener) }
            .onFailure { discoveryListener = null }
    }

    fun stop() {
        val mgr = nsdManager ?: return
        val listener = discoveryListener ?: return
        discoveryListener = null
        runCatching { mgr.stopServiceDiscovery(listener) }
    }
}
