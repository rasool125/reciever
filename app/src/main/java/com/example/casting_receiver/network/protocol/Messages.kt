package com.example.casting_receiver.network.protocol

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement


@Serializable
data class Envelope(
    val version: Int = ProtocolConstants.PROTOCOL_VERSION,
    val type: String,
    val requestId: String? = null,
    val payload: JsonElement? = null,
)

enum class CommandType(val requiresAuth: Boolean) {
    CONNECT(false),
    PAIR(false),
    PING(false),
    DISCONNECT(false),
    PLAY(true),
    LOAD_QUEUE(true),
    PAUSE(true),
    RESUME(true),
    STOP(true),
    SEEK(true),
    SET_VOLUME(true),
    SET_SPEED(true),
    NEXT(true),
    PREVIOUS(true),
    SELECT_TRACK(true),
    GET_STATUS(true),
    GET_POSITION(true);

    companion object {
        fun fromWire(value: String): CommandType? = entries.firstOrNull { it.name == value }
    }
}
object ResponseType {
    const val CONNECTED = "CONNECTED"
    const val PAIRED = "PAIRED"
    const val ACK = "ACK"
    const val STATUS = "STATUS"
    const val POSITION = "POSITION"
    const val PONG = "PONG"
    const val ERROR = "ERROR"
    const val DISCONNECTED = "DISCONNECTED"
    const val PAIRING_REQUIRED = "PAIRING_REQUIRED"
}

enum class ErrorCode {
    INVALID_JSON,
    INVALID_MESSAGE,
    UNSUPPORTED_VERSION,
    UNSUPPORTED_COMMAND,
    INVALID_PAYLOAD,
    NOT_AUTHENTICATED,
    PAIRING_FAILED,
    PAIRING_CODE_EXPIRED,
    TOO_MANY_ATTEMPTS,
    INVALID_TOKEN,
    INVALID_URL,
    UNSUPPORTED_MEDIA,
    NO_ACTIVE_MEDIA,
    MESSAGE_TOO_LARGE,
    RATE_LIMITED,
    RECEIVER_BUSY,
    PLAYBACK_ERROR,
    MEDIA_TIMEOUT,
    NETWORK_ERROR,
    INTERNAL_ERROR,
}


@Serializable
data class ConnectPayload(
    val clientId: String,
    val deviceName: String = "Phone",
    val appVersion: String? = null,
    val token: String? = null,
)

@Serializable
data class PairPayload(
    val clientId: String,
    val deviceName: String = "Phone",
    val code: String,
)

@Serializable
data class MediaPayload(
    val mediaUrl: String,
    val title: String? = null,
    val mimeType: String? = null,
    val mediaType: String? = null,
    val position: Long = 0,
    val artist: String? = null,
    val album: String? = null,
    val artworkUrl: String? = null,
    val subtitles: List<SubtitlePayload> = emptyList(),
    val autoPlay: Boolean = true,
)

@Serializable
data class SubtitlePayload(
    val url: String,
    val mimeType: String = "text/vtt",
    val language: String? = null,
    val label: String? = null,
)

@Serializable
data class QueuePayload(
    val items: List<MediaPayload>,
    val startIndex: Int = 0,
    val slideshowIntervalMs: Long = 0,
    val repeat: Boolean = false,
)

@Serializable
data class SeekPayload(val position: Long)

@Serializable
data class VolumePayload(
    val volume: Float,
    val muted: Boolean? = null,
)

@Serializable
data class SpeedPayload(val speed: Float)

@Serializable
data class SelectTrackPayload(
    val trackType: String,
    val trackId: String? = null,
)


@Serializable
data class ReceiverInfoPayload(
    val receiverId: String,
    val receiverName: String,
    val protocolVersion: Int = ProtocolConstants.PROTOCOL_VERSION,
    val capabilities: List<String> = ProtocolConstants.CAPABILITIES,
)

@Serializable
data class ConnectedPayload(
    val authenticated: Boolean,
    val receiver: ReceiverInfoPayload,
    val pairingRequired: Boolean,
)

@Serializable
data class PairedPayload(
    val token: String,
    val receiver: ReceiverInfoPayload,
)

@Serializable
data class AckPayload(
    val command: String,
    val accepted: Boolean = true,
    val message: String? = null,
)

@Serializable
data class ErrorPayload(
    val code: ErrorCode,
    val message: String,
    val command: String? = null,
)

@Serializable
data class PositionPayload(
    val position: Long,
    val duration: Long,
    val buffered: Long,
)

@Serializable
data class TrackPayload(
    val id: String,
    val type: String,
    val label: String,
    val language: String? = null,
    val selected: Boolean,
)

@Serializable
data class StatusPayload(
    val receiverId: String,
    val connectionState: String,
    val playbackState: String,
    val mediaUrl: String? = null,
    val mediaTitle: String? = null,
    val mediaType: String? = null,
    val position: Long = 0,
    val duration: Long = 0,
    val buffered: Long = 0,
    val isBuffering: Boolean = false,
    val volume: Float = 1f,
    val muted: Boolean = false,
    val speed: Float = 1f,
    val queueIndex: Int = 0,
    val queueSize: Int = 0,
    val tracks: List<TrackPayload> = emptyList(),
    val error: ErrorPayload? = null,
)

@Serializable
data class DisconnectedPayload(val reason: String)
