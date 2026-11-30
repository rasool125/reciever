package com.example.casting_receiver.domain.repository

import com.example.casting_receiver.domain.model.ConnectionEvent
import com.example.casting_receiver.domain.model.ReceiverState
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

interface ReceiverRepository {
    val state: StateFlow<ReceiverState>
    val connectionEvents: SharedFlow<ConnectionEvent>

    fun start()
    fun stop()

    fun disconnect(connectionId: String)
    fun disconnectAll()
    suspend fun resetPairing()
    fun refreshPairingCode()
    fun setLocalNetworkPermission(granted: Boolean)
}
