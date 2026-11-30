package com.example.casting_receiver.network.discovery

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

data class ServiceAdvertisement(
    val receiverId: String,
    val receiverName: String,
    val port: Int,
    val ipAddress: String?,
    val protocolVersion: Int,
    val capabilities: List<String>,
    val pairingRequired: Boolean,
    val model: String,
)

sealed interface RegistrationState {
    data object Unregistered : RegistrationState
    data object Registering : RegistrationState
    data class Registered(val serviceName: String) : RegistrationState
    data class Failed(val errorCode: Int) : RegistrationState
}

data class DiscoveredReceiver(
    val receiverId: String,
    val serviceName: String,
    val displayName: String,
    val host: String,
    val port: Int,
    val protocolVersion: Int,
    val capabilities: List<String>,
    val lastSeenMs: Long,
)

object TxtKeys {
    const val ID = "id"
    const val NAME = "name"
    const val VERSION = "ver"
    const val IP = "ip"
    const val PORT = "port"
    const val CAPABILITIES = "caps"
    const val PAIRING = "pair"
    const val MODEL = "model"
}

interface ReceiverDiscovery {
    val registration: StateFlow<RegistrationState>

    fun register(advertisement: ServiceAdvertisement)
    fun unregister()

    fun discover(timeoutMs: Long = 15_000): Flow<List<DiscoveredReceiver>>
}
