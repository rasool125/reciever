package com.example.casting_receiver.domain.usecase

import com.example.casting_receiver.media.controller.CastController
import com.example.casting_receiver.media.model.CastMediaItem
import com.example.casting_receiver.media.model.TrackKind
import com.example.casting_receiver.media.player.ExoMediaPlayerManager
import com.example.casting_receiver.network.protocol.CommandType
import com.example.casting_receiver.network.protocol.Envelope
import com.example.casting_receiver.network.protocol.ErrorCode
import com.example.casting_receiver.network.protocol.MediaPayload
import com.example.casting_receiver.network.protocol.MediaPayloadMapper
import com.example.casting_receiver.network.protocol.ProtocolCodec
import com.example.casting_receiver.network.protocol.ProtocolConstants
import com.example.casting_receiver.network.protocol.QueuePayload
import com.example.casting_receiver.network.protocol.SeekPayload
import com.example.casting_receiver.network.protocol.SelectTrackPayload
import com.example.casting_receiver.network.protocol.SpeedPayload
import com.example.casting_receiver.network.protocol.VolumePayload

sealed interface CommandReply {
    data class Ack(val message: String? = null) : CommandReply
    data class Error(val code: ErrorCode, val message: String) : CommandReply
    data object Status : CommandReply
    data object Position : CommandReply
}

class ExecuteMediaCommandUseCase(
    private val codec: ProtocolCodec,
    private val mapper: MediaPayloadMapper,
    private val controller: CastController,
) {

    operator fun invoke(command: CommandType, envelope: Envelope): CommandReply = when (command) {
        CommandType.PLAY -> play(envelope)
        CommandType.LOAD_QUEUE -> loadQueue(envelope)
        CommandType.PAUSE -> requireActive { controller.pause(); CommandReply.Ack() }
        CommandType.RESUME -> requireActive { controller.resume(); CommandReply.Ack() }
        CommandType.STOP -> {
            controller.stop()
            CommandReply.Ack()
        }
        CommandType.SEEK -> {
            val p = codec.payload<SeekPayload>(envelope)
            when {
                p == null -> invalid("SEEK requires { position: <ms> }")
                p.position < 0 -> invalid("position must be >= 0")
                else -> requireActive {
                    if (controller.seekTo(p.position)) CommandReply.Ack()
                    else CommandReply.Error(ErrorCode.UNSUPPORTED_MEDIA, "Current media can't seek")
                }
            }
        }
        CommandType.SET_VOLUME -> {
            val p = codec.payload<VolumePayload>(envelope)
            if (p == null || p.volume.isNaN() || p.volume !in 0f..1f) invalid("SET_VOLUME requires { volume: 0.0-1.0 }")
            else {
                controller.setVolume(p.volume, p.muted)
                CommandReply.Ack()
            }
        }
        CommandType.SET_SPEED -> {
            val p = codec.payload<SpeedPayload>(envelope)
            if (p == null || p.speed.isNaN() || p.speed !in ExoMediaPlayerManager.MIN_SPEED..ExoMediaPlayerManager.MAX_SPEED) {
                invalid("SET_SPEED requires { speed: ${ExoMediaPlayerManager.MIN_SPEED}-${ExoMediaPlayerManager.MAX_SPEED} }")
            } else requireActive {
                if (controller.setSpeed(p.speed)) CommandReply.Ack()
                else CommandReply.Error(ErrorCode.UNSUPPORTED_MEDIA, "Current media has no playback speed")
            }
        }
        CommandType.NEXT -> requireActive {
            if (controller.next()) CommandReply.Ack() else CommandReply.Error(ErrorCode.NO_ACTIVE_MEDIA, "No next item")
        }
        CommandType.PREVIOUS -> requireActive {
            if (controller.previous()) CommandReply.Ack() else CommandReply.Error(ErrorCode.NO_ACTIVE_MEDIA, "No previous item")
        }
        CommandType.SELECT_TRACK -> {
            val p = codec.payload<SelectTrackPayload>(envelope)
            val kind = when (p?.trackType?.lowercase()) {
                "audio" -> TrackKind.AUDIO
                "text", "subtitle", "subtitles" -> TrackKind.TEXT
                else -> null
            }
            if (p == null || kind == null) invalid("SELECT_TRACK requires { trackType: audio|text, trackId }")
            else requireActive {
                if (controller.selectTrack(kind, p.trackId?.take(32))) CommandReply.Ack()
                else CommandReply.Error(ErrorCode.INVALID_PAYLOAD, "Unknown track")
            }
        }
        CommandType.GET_STATUS -> CommandReply.Status
        CommandType.GET_POSITION -> CommandReply.Position
        // Session commands are handled by the connection manager.
        CommandType.CONNECT, CommandType.PAIR, CommandType.PING, CommandType.DISCONNECT ->
            CommandReply.Error(ErrorCode.INTERNAL_ERROR, "Not a media command")
    }

    private fun play(envelope: Envelope): CommandReply {
        val payload = codec.payload<MediaPayload>(envelope) ?: return invalid("PLAY requires { mediaUrl, ... }")
        return when (val r = mapper.map(payload)) {
            is MediaPayloadMapper.Result.Rejected -> CommandReply.Error(r.code, r.message)
            is MediaPayloadMapper.Result.Ok -> {
                controller.load(listOf(r.item))
                CommandReply.Ack("Loading ${r.item.kind.wireName}")
            }
        }
    }

    private fun loadQueue(envelope: Envelope): CommandReply {
        val payload = codec.payload<QueuePayload>(envelope) ?: return invalid("LOAD_QUEUE requires { items: [...] }")
        if (payload.items.isEmpty()) return invalid("items must not be empty")
        if (payload.items.size > ProtocolConstants.MAX_QUEUE_SIZE) return invalid("Queue is limited to ${ProtocolConstants.MAX_QUEUE_SIZE} items")
        val items = ArrayList<CastMediaItem>(payload.items.size)
        payload.items.forEachIndexed { i, media ->
            when (val r = mapper.map(media)) {
                is MediaPayloadMapper.Result.Ok -> items += r.item
                is MediaPayloadMapper.Result.Rejected -> return CommandReply.Error(r.code, "Item $i: ${r.message}")
            }
        }
        val interval = payload.slideshowIntervalMs.takeIf { it == 0L || it >= MIN_SLIDESHOW_MS }
            ?: return invalid("slideshowIntervalMs must be 0 or >= $MIN_SLIDESHOW_MS")
        controller.load(items, payload.startIndex.coerceIn(0, items.lastIndex), interval, payload.repeat)
        return CommandReply.Ack("Loaded ${items.size} items")
    }

    private inline fun requireActive(block: () -> CommandReply): CommandReply =
        if (!controller.state.value.isActive) CommandReply.Error(ErrorCode.NO_ACTIVE_MEDIA, "Nothing is playing")
        else block()

    private fun invalid(message: String) = CommandReply.Error(ErrorCode.INVALID_PAYLOAD, message)

    private companion object {
        const val MIN_SLIDESHOW_MS = 2_000L
    }
}
