package com.example.casting_receiver.presentation.home

import com.example.casting_receiver.domain.model.ConnectionPhase
import com.example.casting_receiver.domain.model.ReceiverState
import com.example.casting_receiver.domain.model.ServerRunState
import com.example.casting_receiver.media.model.CastState
import com.example.casting_receiver.media.model.MediaKind

sealed interface HomeStatus {
    data class Receiving(val title: String, val kind: MediaKind, val deviceName: String?) : HomeStatus
    data class Failed(val message: String) : HomeStatus
    data object Stopped : HomeStatus
    data object Starting : HomeStatus
    data object NoNetwork : HomeStatus
    data class Connected(val deviceName: String, val otherDevices: Int) : HomeStatus
    data class Connecting(val deviceName: String?) : HomeStatus
    data object Waiting : HomeStatus

    companion object {
        fun derive(receiver: ReceiverState, cast: CastState, playerVisible: Boolean): HomeStatus {
            val current = cast.current
            val primary = receiver.connections.primaryClient
            return when {
                current != null && !playerVisible -> Receiving(current.title, current.kind, primary?.deviceName)
                receiver.runState == ServerRunState.FAILED -> Failed(receiver.failureMessage ?: "The receiver could not start.")
                receiver.runState == ServerRunState.STOPPED -> Stopped
                receiver.runState == ServerRunState.STARTING -> Starting
                !receiver.network.isConnected -> NoNetwork
                receiver.connections.phase == ConnectionPhase.CONNECTED ->
                    Connected(primary?.deviceName ?: "Phone", receiver.connections.authenticatedClients.size - 1)
                receiver.connections.phase == ConnectionPhase.CONNECTING ->
                    Connecting(receiver.connections.clients.lastOrNull()?.deviceName)
                else -> Waiting
            }
        }
    }
}
