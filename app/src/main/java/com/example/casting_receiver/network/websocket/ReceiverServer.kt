package com.example.casting_receiver.network.websocket

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

sealed interface ServerEvent {
    data class Started(val port: Int) : ServerEvent
    data class StartFailed(val port: Int, val message: String) : ServerEvent
    data class Opened(val connectionId: String, val remoteAddress: String) : ServerEvent
    data class Message(val connectionId: String, val text: String) : ServerEvent
    data class BinaryRejected(val connectionId: String) : ServerEvent
    data class Closed(val connectionId: String, val code: Int, val reason: String) : ServerEvent
    data object Stopped : ServerEvent
}

enum class ServerStatus { STOPPED, STARTING, RUNNING, FAILED }

interface ReceiverServer {
    val status: StateFlow<ServerStatus>
    val events: Flow<ServerEvent>

    fun start(port: Int)
    suspend fun stop()
    fun send(connectionId: String, text: String): Boolean
    fun close(connectionId: String, code: Int, reason: String)
}

object CloseCodes {
    const val NORMAL = 1000
    const val GOING_AWAY = 1001
    const val UNSUPPORTED_DATA = 1003
    const val POLICY_VIOLATION = 1008
    const val MESSAGE_TOO_BIG = 1009
    const val TRY_AGAIN_LATER = 1013
}
