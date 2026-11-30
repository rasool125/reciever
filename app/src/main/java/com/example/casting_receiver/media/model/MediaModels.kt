package com.example.casting_receiver.media.model

import java.util.UUID

enum class MediaKind {
    VIDEO, AUDIO, IMAGE;

    val wireName: String get() = name.lowercase()

    companion object {
        fun fromWire(value: String?): MediaKind? = when (value?.lowercase()) {
            "video" -> VIDEO
            "audio", "music" -> AUDIO
            "image", "photo", "picture" -> IMAGE
            else -> null
        }
    }
}

enum class StreamFormat { PROGRESSIVE, HLS, DASH }

data class SubtitleTrack(
    val url: String,
    val mimeType: String,
    val language: String?,
    val label: String?,
)

data class CastMediaItem(
    val url: String,
    val title: String,
    val kind: MediaKind,
    val mimeType: String?,
    val format: StreamFormat = StreamFormat.PROGRESSIVE,
    val startPositionMs: Long = 0,
    val artist: String? = null,
    val album: String? = null,
    val artworkUrl: String? = null,
    val subtitles: List<SubtitleTrack> = emptyList(),
    val autoPlay: Boolean = true,
    val id: String = UUID.randomUUID().toString(),
)

enum class PlaybackStatus { IDLE, LOADING, BUFFERING, PLAYING, PAUSED, ENDED, ERROR }

enum class PlaybackErrorType { NETWORK, TIMEOUT, UNSUPPORTED_FORMAT, INVALID_SOURCE, DECODER, UNKNOWN }

data class PlaybackError(
    val type: PlaybackErrorType,
    val message: String,
    val recoverable: Boolean,
)

enum class TrackKind { AUDIO, TEXT }

data class TrackOption(
    val id: String,
    val kind: TrackKind,
    val label: String,
    val language: String?,
    val selected: Boolean,
)

data class PlaybackSnapshot(
    val status: PlaybackStatus = PlaybackStatus.IDLE,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val bufferedMs: Long = 0,
    val isBuffering: Boolean = false,
    val volume: Float = 1f,
    val muted: Boolean = false,
    val speed: Float = 1f,
    val tracks: List<TrackOption> = emptyList(),
    val error: PlaybackError? = null,
)

class LoadedImage(val width: Int, val height: Int, val handle: Any)

sealed interface ImageState {
    data object None : ImageState
    data class Loading(val url: String) : ImageState
    data class Ready(val url: String, val image: LoadedImage) : ImageState
    data class Failed(val url: String, val error: PlaybackError) : ImageState
}

data class CastState(
    val queue: List<CastMediaItem> = emptyList(),
    val index: Int = -1,
    val playback: PlaybackSnapshot = PlaybackSnapshot(),
    val image: ImageState = ImageState.None,
    val slideshowIntervalMs: Long = 0,
    val slideshowRunning: Boolean = false,
    val repeat: Boolean = false,
) {
    val current: CastMediaItem? get() = queue.getOrNull(index)
    val isActive: Boolean get() = current != null
    val hasNext: Boolean get() = queue.isNotEmpty() && (index < queue.lastIndex || repeat)
    val hasPrevious: Boolean get() = queue.isNotEmpty() && (index > 0 || repeat)
}
