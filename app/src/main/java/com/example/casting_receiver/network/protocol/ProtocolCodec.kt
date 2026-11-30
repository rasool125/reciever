package com.example.casting_receiver.network.protocol

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.serializer

sealed interface DecodeResult {
    data class Command(val envelope: Envelope, val command: CommandType) : DecodeResult
    data class Failure(
        val code: ErrorCode,
        val message: String,
        val requestId: String? = null,
        val rawType: String? = null,
    ) : DecodeResult
}

class ProtocolCodec(
    val json: Json = defaultJson,
) {
    fun decode(text: String): DecodeResult {
        if (text.length > ProtocolConstants.MAX_MESSAGE_BYTES) {
            return DecodeResult.Failure(ErrorCode.MESSAGE_TOO_LARGE, "Message exceeds ${ProtocolConstants.MAX_MESSAGE_BYTES} bytes")
        }
        val envelope = try {
            json.decodeFromString(Envelope.serializer(), text)
        } catch (e: SerializationException) {
            return DecodeResult.Failure(ErrorCode.INVALID_JSON, "Malformed message")
        } catch (e: IllegalArgumentException) {
            return DecodeResult.Failure(ErrorCode.INVALID_JSON, "Malformed message")
        }
        val requestId = envelope.requestId?.take(ProtocolConstants.MAX_TEXT_FIELD_LENGTH)
        if (envelope.version < 1 || envelope.version > ProtocolConstants.PROTOCOL_VERSION) {
            return DecodeResult.Failure(
                ErrorCode.UNSUPPORTED_VERSION,
                "Protocol version ${envelope.version} not supported (receiver supports ${ProtocolConstants.PROTOCOL_VERSION})",
                requestId,
                envelope.type,
            )
        }
        val command = CommandType.fromWire(envelope.type)
            ?: return DecodeResult.Failure(
                ErrorCode.UNSUPPORTED_COMMAND,
                "Unsupported command",
                requestId,
                envelope.type.take(64),
            )
        if (envelope.payload != null && envelope.payload !is JsonObject && envelope.payload !is JsonNull) {
            return DecodeResult.Failure(ErrorCode.INVALID_PAYLOAD, "payload must be an object", requestId, command.name)
        }
        return DecodeResult.Command(envelope.copy(requestId = requestId), command)
    }

    inline fun <reified T> payload(envelope: Envelope): T? = payload(envelope, serializer<T>())

    fun <T> payload(envelope: Envelope, serializer: KSerializer<T>): T? {
        val element = envelope.payload ?: return null
        if (element is JsonNull) return null
        return try {
            json.decodeFromJsonElement(serializer, element)
        } catch (e: SerializationException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    inline fun <reified T> encode(type: String, payload: T?, requestId: String? = null): String =
        encode(type, payload, serializer<T>(), requestId)

    fun <T> encode(type: String, payload: T?, serializer: KSerializer<T>, requestId: String? = null): String {
        val element = payload?.let { json.encodeToJsonElement(serializer, it) }
        return json.encodeToString(Envelope.serializer(), Envelope(type = type, requestId = requestId, payload = element))
    }

    fun error(code: ErrorCode, message: String, requestId: String? = null, command: String? = null): String =
        encode(ResponseType.ERROR, ErrorPayload(code, message, command), requestId)

    companion object {
        val defaultJson = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
            encodeDefaults = true
            isLenient = false
            coerceInputValues = true
        }
    }
}
