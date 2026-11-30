package com.example.casting_receiver.network.websocket

import android.util.Log
import com.example.casting_receiver.domain.model.ClientInfo
import com.example.casting_receiver.domain.model.ConnectionEvent
import com.example.casting_receiver.domain.model.ConnectionsState
import com.example.casting_receiver.domain.usecase.CommandReply
import com.example.casting_receiver.domain.usecase.ExecuteMediaCommandUseCase
import com.example.casting_receiver.media.model.CastState
import com.example.casting_receiver.media.model.PlaybackErrorType
import com.example.casting_receiver.media.model.PlaybackStatus
import com.example.casting_receiver.media.model.TrackKind
import com.example.casting_receiver.network.pairing.CodeCheck
import com.example.casting_receiver.network.pairing.PairingManager
import com.example.casting_receiver.network.protocol.AckPayload
import com.example.casting_receiver.network.protocol.CommandType
import com.example.casting_receiver.network.protocol.ConnectPayload
import com.example.casting_receiver.network.protocol.ConnectedPayload
import com.example.casting_receiver.network.protocol.DecodeResult
import com.example.casting_receiver.network.protocol.DisconnectedPayload
import com.example.casting_receiver.network.protocol.Envelope
import com.example.casting_receiver.network.protocol.ErrorCode
import com.example.casting_receiver.network.protocol.ErrorPayload
import com.example.casting_receiver.network.protocol.MediaPayloadMapper
import com.example.casting_receiver.network.protocol.PairPayload
import com.example.casting_receiver.network.protocol.PairedPayload
import com.example.casting_receiver.network.protocol.PositionPayload
import com.example.casting_receiver.network.protocol.ProtocolCodec
import com.example.casting_receiver.network.protocol.ReceiverInfoPayload
import com.example.casting_receiver.network.protocol.ResponseType
import com.example.casting_receiver.network.protocol.StatusPayload
import com.example.casting_receiver.network.protocol.TrackPayload
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.util.concurrent.ConcurrentHashMap


class ReceiverConnectionManager(
    private val server: ReceiverServer,
    private val codec: ProtocolCodec,
    private val pairing: PairingManager,
    private val executeCommand: ExecuteMediaCommandUseCase,
    private val castState: StateFlow<CastState>,
    private val receiverInfo: () -> ReceiverInfoPayload,
    private val mainDispatcher: CoroutineDispatcher,
    private val clock: () -> Long = System::currentTimeMillis,
    private val authTimeoutMs: Long = 30_000,
    private val statusIntervalMs: Long = 1_000,
    private val maxPairFailuresPerConnection: Int = 3,
    private val maxMessagesPerSecond: Int = 30,
) {
    private class Session(
        val connectionId: String,
        val remoteAddress: String,
        val connectedAtMs: Long,
    ) {
        @Volatile var clientId: String? = null
        @Volatile var deviceName: String? = null
        @Volatile var authenticated = false
        @Volatile var pairFailures = 0
        @Volatile var authTimeoutJob: Job? = null
        var windowStartMs = 0L
        var windowCount = 0
        var rateStrikes = 0
    }

    private val sessions = ConcurrentHashMap<String, Session>()

    private val _connections = MutableStateFlow(ConnectionsState())
    val connections: StateFlow<ConnectionsState> = _connections.asStateFlow()

    private val _events = MutableSharedFlow<ConnectionEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<ConnectionEvent> = _events.asSharedFlow()

    private var scope: CoroutineScope? = null


    private val outboundOrder = Mutex()

    fun start(scope: CoroutineScope) {
        if (this.scope != null) return
        this.scope = scope
        scope.launch { server.events.collect { handleServerEvent(it) } }
        scope.launch { runStatusReporter() }
    }

    private suspend fun handleServerEvent(event: ServerEvent) {
        when (event) {
            is ServerEvent.Opened -> {
                val session = Session(event.connectionId, event.remoteAddress, clock())
                sessions[event.connectionId] = session
                session.authTimeoutJob = scope?.launch {
                    delay(authTimeoutMs)
                    if (!session.authenticated && sessions.containsKey(session.connectionId)) {
                        sendError(session, ErrorCode.NOT_AUTHENTICATED, "Pairing timed out")
                        server.close(session.connectionId, CloseCodes.POLICY_VIOLATION, "Authentication timeout")
                    }
                }
                publishConnections()
            }
            is ServerEvent.Message -> sessions[event.connectionId]?.let { outboundOrder.withLock { onMessage(it, event.text) } }
            is ServerEvent.BinaryRejected -> sessions[event.connectionId]?.let {
                sendError(it, ErrorCode.INVALID_MESSAGE, "Binary frames are not supported")
            }
            is ServerEvent.Closed -> {
                val session = sessions.remove(event.connectionId) ?: return
                session.authTimeoutJob?.cancel()
                if (session.authenticated) {
                    _events.tryEmit(ConnectionEvent.Disconnected(session.deviceName ?: "Phone"))
                }
                publishConnections()
            }
            ServerEvent.Stopped -> {
                sessions.values.forEach { it.authTimeoutJob?.cancel() }
                sessions.clear()
                publishConnections()
            }
            is ServerEvent.Started, is ServerEvent.StartFailed -> Unit
        }
    }

    private suspend fun onMessage(session: Session, text: String) {
        if (!checkRate(session)) return
        when (val decoded = codec.decode(text)) {
            is DecodeResult.Failure -> sendError(session, decoded.code, decoded.message, decoded.requestId, decoded.rawType)
            is DecodeResult.Command -> {
                try {
                    handleCommand(session, decoded.command, decoded.envelope)
                } catch (e: Exception) {
                    Log.e(TAG, "Command ${decoded.command} failed", e)
                    sendError(session, ErrorCode.INTERNAL_ERROR, "Internal error", decoded.envelope.requestId, decoded.command.name)
                }
            }
        }
    }

    private fun checkRate(session: Session): Boolean {
        val now = clock()
        if (now - session.windowStartMs >= 1_000) {
            session.windowStartMs = now
            session.windowCount = 0
        }
        session.windowCount++
        if (session.windowCount <= maxMessagesPerSecond) return true
        if (session.windowCount == maxMessagesPerSecond + 1) {
            session.rateStrikes++
            sendError(session, ErrorCode.RATE_LIMITED, "Too many messages")
            if (session.rateStrikes >= 3) server.close(session.connectionId, CloseCodes.POLICY_VIOLATION, "Rate limit exceeded")
        }
        return false
    }

    private suspend fun handleCommand(session: Session, command: CommandType, envelope: Envelope) {
        val requestId = envelope.requestId
        when (command) {
            CommandType.PING -> send(session, codec.encode<JsonObject>(ResponseType.PONG, null, requestId))
            CommandType.CONNECT -> handleConnect(session, envelope)
            CommandType.PAIR -> handlePair(session, envelope)
            CommandType.DISCONNECT -> handleDisconnect(session, envelope)
            else -> {
                if (command.requiresAuth && !session.authenticated) {
                    sendError(session, ErrorCode.NOT_AUTHENTICATED, "Pair with this TV first", requestId, command.name)
                    return
                }
                val reply = withContext(mainDispatcher) { executeCommand(command, envelope) }
                when (reply) {
                    is CommandReply.Ack -> send(session, codec.encode(ResponseType.ACK, AckPayload(command.name, true, reply.message), requestId))
                    is CommandReply.Error -> sendError(session, reply.code, reply.message, requestId, command.name)
                    CommandReply.Status -> send(session, codec.encode(ResponseType.STATUS, buildStatus(), requestId))
                    CommandReply.Position -> {
                        val p = castState.value.playback
                        send(session, codec.encode(ResponseType.POSITION, PositionPayload(p.positionMs, p.durationMs, p.bufferedMs), requestId))
                    }
                }
            }
        }
    }

    private suspend fun handleConnect(session: Session, envelope: Envelope) {
        val payload = codec.payload<ConnectPayload>(envelope)
        if (payload == null || !isValidClientId(payload.clientId)) {
            sendError(session, ErrorCode.INVALID_PAYLOAD, "CONNECT requires a valid clientId", envelope.requestId, CommandType.CONNECT.name)
            return
        }
        session.clientId = payload.clientId
        session.deviceName = MediaPayloadMapper.sanitize(payload.deviceName)?.take(64) ?: "Phone"
        val token = payload.token
        val tokenValid = token != null && pairing.validateToken(payload.clientId, token)
        if (tokenValid) {
            authenticate(session)
            _events.tryEmit(ConnectionEvent.Reconnected(session.deviceName ?: "Phone"))
        }
        send(
            session,
            codec.encode(
                ResponseType.CONNECTED,
                ConnectedPayload(authenticated = tokenValid, receiver = receiverInfo(), pairingRequired = !tokenValid),
                envelope.requestId,
            ),
        )
        if (tokenValid) {
            send(session, codec.encode(ResponseType.STATUS, buildStatus()))
        } else if (token != null) {
            sendError(session, ErrorCode.INVALID_TOKEN, "Session expired or revoked; pair again", envelope.requestId, CommandType.CONNECT.name)
        }
        publishConnections()
    }

    private suspend fun handlePair(session: Session, envelope: Envelope) {
        val payload = codec.payload<PairPayload>(envelope)
        if (payload == null || !isValidClientId(payload.clientId) || payload.code.length > 16) {
            sendError(session, ErrorCode.INVALID_PAYLOAD, "PAIR requires { clientId, code }", envelope.requestId, CommandType.PAIR.name)
            return
        }
        when (pairing.checkCode(payload.code)) {
            CodeCheck.VALID -> {
                session.clientId = payload.clientId
                session.deviceName = MediaPayloadMapper.sanitize(payload.deviceName)?.take(64) ?: "Phone"
                val token = pairing.issueToken(payload.clientId, session.deviceName ?: "Phone")
                authenticate(session)
                send(session, codec.encode(ResponseType.PAIRED, PairedPayload(token, receiverInfo()), envelope.requestId))
                send(session, codec.encode(ResponseType.STATUS, buildStatus()))
                _events.tryEmit(ConnectionEvent.Paired(session.deviceName ?: "Phone"))
                publishConnections()
            }
            CodeCheck.INVALID -> {
                session.pairFailures++
                sendError(session, ErrorCode.PAIRING_FAILED, "Incorrect pairing code", envelope.requestId, CommandType.PAIR.name)
                _events.tryEmit(ConnectionEvent.PairingRejected("Incorrect code"))
                if (session.pairFailures >= maxPairFailuresPerConnection) {
                    server.close(session.connectionId, CloseCodes.POLICY_VIOLATION, "Too many pairing attempts")
                }
            }
            CodeCheck.EXPIRED -> {
                sendError(session, ErrorCode.PAIRING_CODE_EXPIRED, "Pairing code expired; use the new code on the TV", envelope.requestId, CommandType.PAIR.name)
            }
            CodeCheck.LOCKED -> {
                sendError(session, ErrorCode.TOO_MANY_ATTEMPTS, "Too many attempts; a new code is shown on the TV", envelope.requestId, CommandType.PAIR.name)
                _events.tryEmit(ConnectionEvent.PairingRejected("Too many attempts"))
                server.close(session.connectionId, CloseCodes.POLICY_VIOLATION, "Too many pairing attempts")
            }
        }
    }

    private suspend fun handleDisconnect(session: Session, envelope: Envelope) {
        val forget = (envelope.payload as? JsonObject)?.get("forget")?.let { (it as? JsonPrimitive)?.booleanOrNull } == true
        if (forget && session.authenticated) session.clientId?.let { pairing.revoke(it) }
        send(session, codec.encode(ResponseType.DISCONNECTED, DisconnectedPayload("client_request"), envelope.requestId))
        server.close(session.connectionId, CloseCodes.NORMAL, "Bye")
    }

    private fun authenticate(session: Session) {
        session.authTimeoutJob?.cancel()
        sessions.values
            .filter { it !== session && it.clientId == session.clientId && it.clientId != null }
            .forEach { stale ->
                send(stale, codec.encode(ResponseType.DISCONNECTED, DisconnectedPayload("replaced")))
                server.close(stale.connectionId, CloseCodes.NORMAL, "Replaced by new connection")
            }
        session.authenticated = true
        publishConnections()
    }

    fun disconnect(connectionId: String, reason: String = "receiver_request") {
        val session = sessions[connectionId] ?: return
        send(session, codec.encode(ResponseType.DISCONNECTED, DisconnectedPayload(reason)))
        server.close(connectionId, CloseCodes.NORMAL, reason)
    }

    fun disconnectAll(reason: String = "receiver_request") {
        sessions.keys.toList().forEach { disconnect(it, reason) }
    }

    suspend fun resetPairing() {
        pairing.revokeAll()
        disconnectAll("pairing_reset")
    }

    private data class StatusKey(
        val status: PlaybackStatus,
        val itemId: String?,
        val index: Int,
        val queueSize: Int,
        val durationSec: Long,
        val volume: Float,
        val muted: Boolean,
        val speed: Float,
        val error: String?,
        val tracks: Int,
        val phase: String,
    )

    private suspend fun runStatusReporter() {
        var lastKey: StatusKey? = null
        var lastSentAt = 0L
        castState.collect { state ->
            if (sessions.values.none { it.authenticated }) {
                lastKey = null
                return@collect
            }
            val p = state.playback
            val key = StatusKey(
                p.status, state.current?.id, state.index, state.queue.size, p.durationMs / 1000,
                p.volume, p.muted, p.speed, p.error?.message, p.tracks.hashCode(), _connections.value.phase.name,
            )
            val now = clock()
            val progressing = p.status == PlaybackStatus.PLAYING || p.status == PlaybackStatus.BUFFERING
            if (key != lastKey || (progressing && now - lastSentAt >= statusIntervalMs)) {
                lastKey = key
                lastSentAt = now
                outboundOrder.withLock { broadcast(codec.encode(ResponseType.STATUS, buildStatus(castState.value))) }
            }
        }
    }

    fun buildStatus(state: CastState = castState.value): StatusPayload {
        val p = state.playback
        val item = state.current
        return StatusPayload(
            receiverId = receiverInfo().receiverId,
            connectionState = _connections.value.phase.name,
            playbackState = p.status.name,
            mediaUrl = item?.url,
            mediaTitle = item?.title,
            mediaType = item?.kind?.wireName,
            position = p.positionMs,
            duration = p.durationMs,
            buffered = p.bufferedMs,
            isBuffering = p.isBuffering,
            volume = p.volume,
            muted = p.muted,
            speed = p.speed,
            queueIndex = state.index.coerceAtLeast(0),
            queueSize = state.queue.size,
            tracks = p.tracks.map {
                TrackPayload(it.id, if (it.kind == TrackKind.AUDIO) "audio" else "text", it.label, it.language, it.selected)
            },
            error = p.error?.let { ErrorPayload(errorCodeFor(it.type), it.message) },
        )
    }

    private fun errorCodeFor(type: PlaybackErrorType): ErrorCode = when (type) {
        PlaybackErrorType.NETWORK -> ErrorCode.NETWORK_ERROR
        PlaybackErrorType.TIMEOUT -> ErrorCode.MEDIA_TIMEOUT
        PlaybackErrorType.UNSUPPORTED_FORMAT,
        PlaybackErrorType.DECODER -> ErrorCode.UNSUPPORTED_MEDIA
        PlaybackErrorType.INVALID_SOURCE -> ErrorCode.INVALID_URL
        PlaybackErrorType.UNKNOWN -> ErrorCode.PLAYBACK_ERROR
    }

    private fun broadcast(text: String) {
        sessions.values.filter { it.authenticated }.forEach { send(it, text) }
    }

    private fun send(session: Session, text: String) {
        server.send(session.connectionId, text)
    }

    private fun sendError(session: Session, code: ErrorCode, message: String, requestId: String? = null, command: String? = null) {
        send(session, codec.error(code, message, requestId, command))
    }

    private fun publishConnections() {
        _connections.value = ConnectionsState(
            sessions.values.map {
                ClientInfo(it.connectionId, it.remoteAddress, it.clientId, it.deviceName, it.authenticated, it.connectedAtMs)
            }.sortedBy { it.connectedAtMs },
        )
    }

    companion object {
        private const val TAG = "ConnectionManager"
        private val CLIENT_ID_REGEX = Regex("^[A-Za-z0-9._:-]{1,128}$")
        fun isValidClientId(id: String): Boolean = CLIENT_ID_REGEX.matches(id)
    }
}
