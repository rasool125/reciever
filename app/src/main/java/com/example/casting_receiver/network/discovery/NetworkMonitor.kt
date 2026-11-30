package com.example.casting_receiver.network.discovery

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address

enum class NetworkTransport { WIFI, ETHERNET, OTHER, NONE }

data class NetworkStatus(
    val transport: NetworkTransport = NetworkTransport.NONE,
    val ipAddress: String? = null,
) {
    val isConnected: Boolean get() = transport != NetworkTransport.NONE && ipAddress != null
    val isLocalNetwork: Boolean get() = transport == NetworkTransport.WIFI || transport == NetworkTransport.ETHERNET
}

interface NetworkMonitor {
    val status: StateFlow<NetworkStatus>
    fun start()
    fun stop()
}

class AndroidNetworkMonitor(context: Context) : NetworkMonitor {

    private val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val _status = MutableStateFlow(NetworkStatus())
    override val status: StateFlow<NetworkStatus> = _status.asStateFlow()

    private var registered = false
    private var capabilities: NetworkCapabilities? = null
    private var linkProperties: LinkProperties? = null

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            capabilities = networkCapabilities
            publish()
        }

        override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) {
            linkProperties = lp
            publish()
        }

        override fun onLost(network: Network) {
            capabilities = null
            linkProperties = null
            publish()
        }
    }

    @Synchronized
    override fun start() {
        if (registered) return
        val active = cm.activeNetwork
        capabilities = active?.let(cm::getNetworkCapabilities)
        linkProperties = active?.let(cm::getLinkProperties)
        publish()
        cm.registerDefaultNetworkCallback(callback)
        registered = true
    }

    @Synchronized
    override fun stop() {
        if (!registered) return
        try {
            cm.unregisterNetworkCallback(callback)
        } catch (_: IllegalArgumentException) {
        }
        registered = false
    }

    private fun publish() {
        val caps = capabilities
        val transport = when {
            caps == null -> NetworkTransport.NONE
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkTransport.ETHERNET
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkTransport.WIFI
            else -> NetworkTransport.OTHER
        }
        val ip = linkProperties?.linkAddresses
            ?.map { it.address }
            ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
            ?.hostAddress
        _status.value = NetworkStatus(transport, ip)
    }
}
