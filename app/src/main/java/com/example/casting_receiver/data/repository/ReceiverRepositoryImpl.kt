package com.example.casting_receiver.data.repository

import android.os.Build
import android.util.Log
import com.example.casting_receiver.data.model.ReceiverSettings
import com.example.casting_receiver.domain.model.ConnectionEvent
import com.example.casting_receiver.domain.model.ReceiverState
import com.example.casting_receiver.domain.model.ServerRunState
import com.example.casting_receiver.domain.repository.ReceiverRepository
import com.example.casting_receiver.domain.repository.SettingsRepository
import com.example.casting_receiver.network.discovery.NetworkMonitor
import com.example.casting_receiver.network.discovery.NetworkStatus
import com.example.casting_receiver.network.discovery.ReceiverDiscovery
import com.example.casting_receiver.network.discovery.ServiceAdvertisement
import com.example.casting_receiver.network.pairing.PairingManager
import com.example.casting_receiver.network.pairing.PairingUri
import com.example.casting_receiver.network.protocol.ProtocolConstants
import com.example.casting_receiver.network.websocket.ReceiverConnectionManager
import com.example.casting_receiver.network.websocket.ReceiverServer
import com.example.casting_receiver.network.websocket.ServerEvent
import com.example.casting_receiver.network.websocket.ServerStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@OptIn(FlowPreview::class)
class ReceiverRepositoryImpl(
    private val settingsRepository: SettingsRepository,
    private val server: ReceiverServer,
    private val connectionManager: ReceiverConnectionManager,
    private val pairing: PairingManager,
    private val discovery: ReceiverDiscovery,
    private val networkMonitor: NetworkMonitor,
    private val appScope: CoroutineScope,
) : ReceiverRepository {

    private val wantRunning = MutableStateFlow(false)
    private val permissionGranted = MutableStateFlow(true)
    private val failure = MutableStateFlow<String?>(null)
    private val runningPort = MutableStateFlow<Int?>(null)
    private val lifecycleLock = Mutex()

    override val connectionEvents: SharedFlow<ConnectionEvent> = connectionManager.events

    init {
        networkMonitor.start()
        connectionManager.start(appScope)
        appScope.launch { pairing.runCodeRotation() }

        appScope.launch {
            settingsRepository.settings.map { it.pairingCodeLifetimeMinutes }.distinctUntilChanged().collect {
                pairing.setCodeLifetime(it * 60_000L)
            }
        }

        appScope.launch {
            server.events.collect { event ->
                when (event) {
                    is ServerEvent.StartFailed -> {
                        runningPort.value = null
                        failure.value = "Couldn't open port ${event.port}. Another app may be using it — choose a different port in Settings."
                    }
                    is ServerEvent.Started -> failure.value = null
                    else -> Unit
                }
            }
        }
        appScope.launch {
            settingsRepository.settings.map { it.port }.distinctUntilChanged().collect { port ->
                val current = runningPort.value
                if (wantRunning.value && current != null && current != port) restartServer()
            }
        }
        appScope.launch {
            combine(wantRunning, server.status, networkMonitor.status, settingsRepository.settings) { want, status, network, settings ->
                if (want && status == ServerStatus.RUNNING && network.isConnected) advertisementFor(settings, network) else null
            }
                .distinctUntilChanged()
                .debounce(400)
                .collect { ad ->
                    if (ad != null) discovery.register(ad) else discovery.unregister()
                }
        }
    }

    private fun advertisementFor(settings: ReceiverSettings, network: NetworkStatus) = ServiceAdvertisement(
        receiverId = settings.receiverId,
        receiverName = settings.receiverName,
        port = runningPort.value ?: settings.port,
        ipAddress = network.ipAddress,
        protocolVersion = ProtocolConstants.PROTOCOL_VERSION,
        capabilities = ProtocolConstants.CAPABILITIES,
        pairingRequired = true,
        model = Build.MODEL.orEmpty(),
    )

    override val state: StateFlow<ReceiverState> = combine(
        combine(wantRunning, server.status, failure, runningPort, permissionGranted) { want, status, fail, port, perm ->
            RunInfo(want, status, fail, port, perm)
        },
        settingsRepository.settings,
        networkMonitor.status,
        combine(discovery.registration, connectionManager.connections, ::Pair),
        combine(pairing.currentCode, pairing.trustedDevices, ::Pair),
    ) { run, settings, network, discoveryAndConnections, pairingInfo ->
        val (registration, connections) = discoveryAndConnections
        val (code, trusted) = pairingInfo
        val port = run.port ?: settings.port
        val runState = when (run.status) {
            ServerStatus.STOPPED -> ServerRunState.STOPPED
            ServerStatus.STARTING -> ServerRunState.STARTING
            ServerStatus.RUNNING -> ServerRunState.RUNNING
            ServerStatus.FAILED -> ServerRunState.FAILED
        }
        ReceiverState(
            runState = runState,
            failureMessage = run.failure,
            receiverId = settings.receiverId,
            receiverName = settings.receiverName,
            advertisedName = (registration as? com.example.casting_receiver.network.discovery.RegistrationState.Registered)?.serviceName,
            port = port,
            network = network,
            discovery = registration,
            connections = connections,
            pairingCode = code,
            pairingUri = PairingUri.build(settings.receiverId, settings.receiverName, network.ipAddress, port, code.code),
            trustedDeviceCount = trusted.size,
            localNetworkPermissionGranted = run.permission,
        )
    }.stateIn(appScope, SharingStarted.Eagerly, ReceiverState())

    private data class RunInfo(
        val want: Boolean,
        val status: ServerStatus,
        val failure: String?,
        val port: Int?,
        val permission: Boolean,
    )

    override fun start() {
        wantRunning.value = true
        appScope.launch {
            lifecycleLock.withLock {
                if (!wantRunning.value) return@withLock
                if (server.status.value == ServerStatus.RUNNING || server.status.value == ServerStatus.STARTING) return@withLock
                val settings = settingsRepository.load()
                Log.i(TAG, "Starting receiver on port ${settings.port}")
                failure.value = null
                runningPort.value = settings.port
                server.start(settings.port)
            }
        }
    }

    override fun stop() {
        wantRunning.value = false
        appScope.launch {
            lifecycleLock.withLock {
                if (wantRunning.value) return@withLock
                Log.i(TAG, "Stopping receiver")
                connectionManager.disconnectAll("receiver_stopped")
                discovery.unregister()
                server.stop()
                runningPort.value = null
            }
        }
    }

    private suspend fun restartServer() {
        lifecycleLock.withLock {
            connectionManager.disconnectAll("receiver_restarting")
            server.stop()
            val settings = settingsRepository.load()
            runningPort.value = settings.port
            if (wantRunning.value) server.start(settings.port)
        }
    }

    override fun disconnect(connectionId: String) = connectionManager.disconnect(connectionId)

    override fun disconnectAll() = connectionManager.disconnectAll()

    override suspend fun resetPairing() = connectionManager.resetPairing()

    override fun refreshPairingCode() = pairing.rotateCode()

    override fun setLocalNetworkPermission(granted: Boolean) {
        permissionGranted.value = granted
    }

    private companion object {
        const val TAG = "ReceiverRepository"
    }
}
