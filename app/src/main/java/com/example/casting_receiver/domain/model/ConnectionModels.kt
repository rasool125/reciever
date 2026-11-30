package com.example.casting_receiver.domain.model

data class ClientInfo(
    val connectionId: String,
    val remoteAddress: String,
    val clientId: String?,
    val deviceName: String?,
    val authenticated: Boolean,
    val connectedAtMs: Long,
)

enum class ConnectionPhase { WAITING, CONNECTING, CONNECTED }

data class ConnectionsState(val clients: List<ClientInfo> = emptyList()) {
    val authenticatedClients: List<ClientInfo> get() = clients.filter { it.authenticated }
    val phase: ConnectionPhase
        get() = when {
            clients.any { it.authenticated } -> ConnectionPhase.CONNECTED
            clients.isNotEmpty() -> ConnectionPhase.CONNECTING
            else -> ConnectionPhase.WAITING
        }

    val primaryClient: ClientInfo? get() = authenticatedClients.maxByOrNull { it.connectedAtMs }
}

sealed interface ConnectionEvent {
    data class Paired(val deviceName: String) : ConnectionEvent
    data class Reconnected(val deviceName: String) : ConnectionEvent
    data class Disconnected(val deviceName: String) : ConnectionEvent
    data class PairingRejected(val reason: String) : ConnectionEvent
}
