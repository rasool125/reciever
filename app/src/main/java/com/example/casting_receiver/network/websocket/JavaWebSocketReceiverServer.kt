package com.example.casting_receiver.network.websocket

import android.util.Log
import com.example.casting_receiver.network.protocol.ProtocolConstants
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.java_websocket.WebSocket
import org.java_websocket.drafts.Draft_6455
import org.java_websocket.handshake.ClientHandshake
import org.java_websocket.server.WebSocketServer
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap


class JavaWebSocketReceiverServer(
    private val ioDispatcher: CoroutineDispatcher,
    private val maxConnections: Int = 4,
    private val connectionLostTimeoutSec: Int = 20,
) : ReceiverServer {

    private val _status = MutableStateFlow(ServerStatus.STOPPED)
    override val status: StateFlow<ServerStatus> = _status.asStateFlow()

    private val _events = MutableSharedFlow<ServerEvent>(
        extraBufferCapacity = 512,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val events: Flow<ServerEvent> = _events.asSharedFlow()

    private val sockets = ConcurrentHashMap<String, WebSocket>()

    @Volatile
    private var server: WebSocketServer? = null

    @Synchronized
    override fun start(port: Int) {
        if (server != null) return
        _status.value = ServerStatus.STARTING
        val draft = Draft_6455(emptyList(), ProtocolConstants.MAX_MESSAGE_BYTES)
        val instance = object : WebSocketServer(InetSocketAddress(port), listOf(draft)) {
            override fun onOpen(conn: WebSocket, handshake: ClientHandshake) {
                val remote = conn.remoteSocketAddress
                if (!isLocalPeer(remote?.address)) {
                    Log.w(TAG, "Rejecting non-local peer")
                    conn.close(CloseCodes.POLICY_VIOLATION, "Local network only")
                    return
                }
                if (sockets.size >= maxConnections) {
                    conn.close(CloseCodes.TRY_AGAIN_LATER, "Receiver busy")
                    return
                }
                val id = UUID.randomUUID().toString()
                conn.setAttachment(id)
                sockets[id] = conn
                _events.tryEmit(ServerEvent.Opened(id, remote?.address?.hostAddress ?: "unknown"))
            }

            override fun onClose(conn: WebSocket, code: Int, reason: String?, remote: Boolean) {
                val id = conn.getAttachment<String>() ?: return
                sockets.remove(id)
                _events.tryEmit(ServerEvent.Closed(id, code, reason.orEmpty()))
            }

            override fun onMessage(conn: WebSocket, message: String) {
                val id = conn.getAttachment<String>() ?: return
                _events.tryEmit(ServerEvent.Message(id, message))
            }

            override fun onMessage(conn: WebSocket, message: ByteBuffer) {
                val id = conn.getAttachment<String>() ?: return
                _events.tryEmit(ServerEvent.BinaryRejected(id))
            }

            override fun onError(conn: WebSocket?, ex: Exception) {
                if (conn == null) {
                    Log.e(TAG, "Server error on port $port", ex)
                    _status.value = ServerStatus.FAILED
                    _events.tryEmit(ServerEvent.StartFailed(port, ex.message ?: ex.javaClass.simpleName))
                    synchronized(this@JavaWebSocketReceiverServer) {
                        if (server === this) server = null
                    }
                } else {
                    Log.w(TAG, "Connection error: ${ex.message}")
                }
            }

            override fun onStart() {
                _status.value = ServerStatus.RUNNING
                _events.tryEmit(ServerEvent.Started(port))
            }
        }.apply {
            isReuseAddr = true
            isTcpNoDelay = true
            connectionLostTimeout = connectionLostTimeoutSec
        }
        server = instance
        instance.start()
    }

    override suspend fun stop() {
        val instance = synchronized(this) { server.also { server = null } } ?: run {
            _status.value = ServerStatus.STOPPED
            return
        }
        withContext(ioDispatcher) {
            try {
                instance.stop(STOP_TIMEOUT_MS, "Receiver stopped")
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (e: Exception) {
                Log.w(TAG, "Error stopping server", e)
            }
        }
        sockets.clear()
        _status.value = ServerStatus.STOPPED
        _events.tryEmit(ServerEvent.Stopped)
    }

    override fun send(connectionId: String, text: String): Boolean {
        val conn = sockets[connectionId] ?: return false
        if (!conn.isOpen) return false
        return try {
            conn.send(text)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Send failed: ${e.message}")
            false
        }
    }

    override fun close(connectionId: String, code: Int, reason: String) {
        sockets[connectionId]?.close(code, reason)
    }

    companion object {
        private const val TAG = "ReceiverServer"
        private const val STOP_TIMEOUT_MS = 1_000

        fun isLocalPeer(address: InetAddress?): Boolean {
            address ?: return false
            if (address.isLoopbackAddress || address.isSiteLocalAddress || address.isLinkLocalAddress) return true
            if (address is Inet6Address) {
                val first = address.address[0].toInt() and 0xff
                if (first == 0xfc || first == 0xfd) return true
            }
            if (address is Inet4Address) {
                val b = address.address
                val o0 = b[0].toInt() and 0xff
                val o1 = b[1].toInt() and 0xff
                if (o0 == 100 && o1 in 64..127) return true
            }
            return false
        }
    }
}
