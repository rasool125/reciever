package com.example.casting_receiver.network.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import com.example.casting_receiver.network.protocol.ProtocolConstants
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import java.net.Inet4Address
import java.util.ArrayDeque
import java.util.concurrent.Executors


class NsdReceiverDiscovery(context: Context) : ReceiverDiscovery {

    private val nsd = context.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager

    private val _registration = MutableStateFlow<RegistrationState>(RegistrationState.Unregistered)
    override val registration: StateFlow<RegistrationState> = _registration.asStateFlow()

    private var activeListener: NsdManager.RegistrationListener? = null
    private var activeAdvertisement: ServiceAdvertisement? = null
    private var pendingAdvertisement: ServiceAdvertisement? = null

    @Synchronized
    override fun register(advertisement: ServiceAdvertisement) {
        if (advertisement == activeAdvertisement && _registration.value is RegistrationState.Registered) return
        if (activeListener != null) {
            pendingAdvertisement = advertisement
            unregisterInternal()
            return
        }
        doRegister(advertisement)
    }

    private fun doRegister(advertisement: ServiceAdvertisement) {
        val info = NsdServiceInfo().apply {
            serviceName = advertisement.receiverName.take(63)
            serviceType = ProtocolConstants.SERVICE_TYPE
            port = advertisement.port
            setAttributeSafe(TxtKeys.ID, advertisement.receiverId)
            setAttributeSafe(TxtKeys.NAME, advertisement.receiverName)
            setAttributeSafe(TxtKeys.VERSION, advertisement.protocolVersion.toString())
            setAttributeSafe(TxtKeys.PORT, advertisement.port.toString())
            advertisement.ipAddress?.let { setAttributeSafe(TxtKeys.IP, it) }
            setAttributeSafe(TxtKeys.CAPABILITIES, advertisement.capabilities.joinToString(","))
            setAttributeSafe(TxtKeys.PAIRING, if (advertisement.pairingRequired) "code" else "none")
            setAttributeSafe(TxtKeys.MODEL, advertisement.model)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                Log.i(TAG, "Registered '${serviceInfo.serviceName}'")
                _registration.value = RegistrationState.Registered(serviceInfo.serviceName)
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "Registration failed: $errorCode")
                synchronized(this@NsdReceiverDiscovery) {
                    if (activeListener === this) {
                        activeListener = null
                        activeAdvertisement = null
                    }
                }
                _registration.value = RegistrationState.Failed(errorCode)
            }

            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
                Log.i(TAG, "Unregistered")
                onUnregistered(this)
            }

            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "Unregistration failed: $errorCode")
                onUnregistered(this)
            }
        }
        activeListener = listener
        activeAdvertisement = advertisement
        _registration.value = RegistrationState.Registering
        try {
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: RuntimeException) {
            Log.e(TAG, "registerService threw", e)
            activeListener = null
            activeAdvertisement = null
            _registration.value = RegistrationState.Failed(NsdManager.FAILURE_INTERNAL_ERROR)
        }
    }

    private fun onUnregistered(listener: NsdManager.RegistrationListener) {
        synchronized(this) {
            if (activeListener === listener) {
                activeListener = null
                activeAdvertisement = null
            }
            val next = pendingAdvertisement
            pendingAdvertisement = null
            if (next != null) {
                doRegister(next)
                return
            }
        }
        _registration.value = RegistrationState.Unregistered
    }

    @Synchronized
    override fun unregister() {
        pendingAdvertisement = null
        unregisterInternal()
    }

    private fun unregisterInternal() {
        val listener = activeListener ?: run {
            _registration.value = RegistrationState.Unregistered
            return
        }
        try {
            nsd.unregisterService(listener)
        } catch (e: IllegalArgumentException) {
            activeListener = null
            activeAdvertisement = null
            pendingAdvertisement?.let {
                pendingAdvertisement = null
                doRegister(it)
            } ?: run { _registration.value = RegistrationState.Unregistered }
        }
    }

    override fun discover(timeoutMs: Long): Flow<List<DiscoveredReceiver>> = callbackFlow {
        val registry = DiscoveredReceiverRegistry()
        val resolveQueue = ArrayDeque<NsdServiceInfo>()
        var resolving = false
        val executor = Executors.newSingleThreadExecutor()

        fun resolveNext() {
            val next = synchronized(resolveQueue) {
                if (resolving) return
                resolveQueue.pollFirst()?.also { resolving = true }
            } ?: return

            fun done(resolved: NsdServiceInfo?) {
                if (resolved != null) {
                    val host = resolved.hostAddress() ?: return run {
                        synchronized(resolveQueue) { resolving = false }
                        resolveNext()
                    }
                    val txt = resolved.attributes.orEmpty().mapValues { (_, v) -> v?.toString(Charsets.UTF_8).orEmpty() }
                    trySend(registry.upsert(DiscoveredReceiverRegistry.fromTxt(resolved.serviceName, host, resolved.port, txt, System.currentTimeMillis())))
                }
                synchronized(resolveQueue) { resolving = false }
                resolveNext()
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val callback = object : NsdManager.ServiceInfoCallback {
                    override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) = done(null)
                    override fun onServiceUpdated(serviceInfo: NsdServiceInfo) {
                        try { nsd.unregisterServiceInfoCallback(this) } catch (_: IllegalArgumentException) {}
                        done(serviceInfo)
                    }
                    override fun onServiceLost() = Unit
                    override fun onServiceInfoCallbackUnregistered() = Unit
                }
                try {
                    nsd.registerServiceInfoCallback(next, executor, callback)
                } catch (e: IllegalArgumentException) {
                    done(null)
                }
            } else {
                @Suppress("DEPRECATION")
                nsd.resolveService(next, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = done(null)
                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) = done(serviceInfo)
                })
            }
        }

        val discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                close(IllegalStateException("Discovery failed: $errorCode"))
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                synchronized(resolveQueue) { resolveQueue.addLast(serviceInfo) }
                resolveNext()
            }
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                trySend(registry.removeByServiceName(serviceInfo.serviceName))
            }
        }

        nsd.discoverServices(ProtocolConstants.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
        trySend(emptyList())
        launch {
            delay(timeoutMs)
            close()
        }
        awaitClose {
            try { nsd.stopServiceDiscovery(discoveryListener) } catch (_: IllegalArgumentException) {}
            executor.shutdown()
        }
    }

    private fun NsdServiceInfo.hostAddress(): String? {
        val addresses = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) hostAddresses
        else @Suppress("DEPRECATION") listOfNotNull(host)
        return (addresses.firstOrNull { it is Inet4Address } ?: addresses.firstOrNull())?.hostAddress
    }

    private fun NsdServiceInfo.setAttributeSafe(key: String, value: String) {
        var v = value
        while ((key.length + 1 + v.toByteArray(Charsets.UTF_8).size) > 255) v = v.dropLast(1)
        try {
            setAttribute(key, v)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Skipping TXT attribute $key")
        }
    }

    private companion object {
        const val TAG = "NsdDiscovery"
    }
}
