package com.example.casting_receiver.domain.model

import com.example.casting_receiver.network.discovery.NetworkStatus
import com.example.casting_receiver.network.discovery.RegistrationState
import com.example.casting_receiver.network.pairing.PairingCode

enum class ServerRunState { STOPPED, STARTING, RUNNING, FAILED }

data class ReceiverState(
    val runState: ServerRunState = ServerRunState.STOPPED,
    val failureMessage: String? = null,
    val receiverId: String = "",
    val receiverName: String = "",
    val advertisedName: String? = null,
    val port: Int = 0,
    val network: NetworkStatus = NetworkStatus(),
    val discovery: RegistrationState = RegistrationState.Unregistered,
    val connections: ConnectionsState = ConnectionsState(),
    val pairingCode: PairingCode? = null,
    val pairingUri: String? = null,
    val trustedDeviceCount: Int = 0,
    val localNetworkPermissionGranted: Boolean = true,
)
