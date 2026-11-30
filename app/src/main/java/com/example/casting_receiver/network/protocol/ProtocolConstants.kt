package com.example.casting_receiver.network.protocol

object ProtocolConstants {
    const val PROTOCOL_VERSION = 1

    const val SERVICE_TYPE = "_xcast._tcp"

    const val DEFAULT_PORT = 8088
    const val MIN_PORT = 1024
    const val MAX_PORT = 65535

    const val MAX_MESSAGE_BYTES = 64 * 1024
    const val MAX_URL_LENGTH = 4096
    const val MAX_TEXT_FIELD_LENGTH = 512
    const val MAX_QUEUE_SIZE = 500

    val CAPABILITIES = listOf("video", "audio", "image", "hls", "dash", "queue", "seek", "volume", "speed", "tracks")
}
