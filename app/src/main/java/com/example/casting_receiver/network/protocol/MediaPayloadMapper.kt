package com.example.casting_receiver.network.protocol

import com.example.casting_receiver.media.model.CastMediaItem
import com.example.casting_receiver.media.model.MediaKind
import com.example.casting_receiver.media.model.StreamFormat
import com.example.casting_receiver.media.model.SubtitleTrack
import java.net.URI
import java.net.URLDecoder

class MediaPayloadMapper(private val urlValidator: MediaUrlValidator) {

    sealed interface Result {
        data class Ok(val item: CastMediaItem) : Result
        data class Rejected(val code: ErrorCode, val message: String) : Result
    }

    fun map(payload: MediaPayload): Result {
        val uri = when (val v = urlValidator.validate(payload.mediaUrl)) {
            is MediaUrlValidator.Result.Valid -> v.uri
            is MediaUrlValidator.Result.Invalid -> return Result.Rejected(ErrorCode.INVALID_URL, v.reason)
        }
        val mime = payload.mimeType?.trim()?.lowercase()?.take(100)?.takeIf { it.matches(MIME_REGEX) }
        val extension = uri.rawPath.orEmpty().substringAfterLast('/').substringAfterLast('.', "").lowercase()

        val format = detectFormat(mime, extension)
        val declaredKind = payload.mediaType?.let {
            MediaKind.fromWire(it) ?: return Result.Rejected(ErrorCode.UNSUPPORTED_MEDIA, "Unknown mediaType '${it.take(20)}'")
        }
        val kind = declaredKind ?: inferKind(mime, extension, format)
        if (kind == MediaKind.IMAGE && format != StreamFormat.PROGRESSIVE) {
            return Result.Rejected(ErrorCode.UNSUPPORTED_MEDIA, "Streaming manifests can't be shown as images")
        }
        if (kind == MediaKind.IMAGE && extension in UNSUPPORTED_IMAGE_EXT) {
            return Result.Rejected(ErrorCode.UNSUPPORTED_MEDIA, "Image format '$extension' is not supported")
        }

        val title = sanitize(payload.title) ?: titleFromUri(uri) ?: "Untitled"
        val artwork = payload.artworkUrl?.let { (urlValidator.validate(it) as? MediaUrlValidator.Result.Valid)?.uri?.toString() }
        val subtitles = payload.subtitles.take(MAX_SUBTITLES).mapNotNull { sub ->
            val valid = urlValidator.validate(sub.url) as? MediaUrlValidator.Result.Valid ?: return@mapNotNull null
            val subMime = sub.mimeType.lowercase().takeIf { it in SUBTITLE_MIME_TYPES } ?: return@mapNotNull null
            SubtitleTrack(valid.uri.toString(), subMime, sanitize(sub.language)?.take(16), sanitize(sub.label))
        }

        return Result.Ok(
            CastMediaItem(
                url = uri.toString(),
                title = title,
                kind = kind,
                mimeType = mime,
                format = format,
                startPositionMs = payload.position.coerceAtLeast(0),
                artist = sanitize(payload.artist),
                album = sanitize(payload.album),
                artworkUrl = artwork,
                subtitles = if (kind == MediaKind.VIDEO) subtitles else emptyList(),
                autoPlay = payload.autoPlay,
            ),
        )
    }

    companion object {
        private val MIME_REGEX = Regex("^[a-z0-9.+-]+/[a-z0-9.+-]+(;.*)?$")
        private const val MAX_SUBTITLES = 16

        private val VIDEO_EXT = setOf("mp4", "m4v", "webm", "mkv", "mov", "ts", "3gp", "avi", "flv", "mpg", "mpeg")
        private val AUDIO_EXT = setOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "oga", "opus", "amr", "mka")
        private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif")
        private val UNSUPPORTED_IMAGE_EXT = setOf("svg", "tif", "tiff", "raw", "psd")
        val SUBTITLE_MIME_TYPES = setOf("text/vtt", "application/x-subrip", "application/ttml+xml", "text/x-ssa")

        fun detectFormat(mime: String?, extension: String): StreamFormat = when {
            mime != null && (mime.startsWith("application/x-mpegurl") || mime.startsWith("application/vnd.apple.mpegurl") || mime.startsWith("audio/mpegurl")) -> StreamFormat.HLS
            mime != null && mime.startsWith("application/dash+xml") -> StreamFormat.DASH
            extension == "m3u8" -> StreamFormat.HLS
            extension == "mpd" -> StreamFormat.DASH
            else -> StreamFormat.PROGRESSIVE
        }

        fun inferKind(mime: String?, extension: String, format: StreamFormat): MediaKind = when {
            format != StreamFormat.PROGRESSIVE -> MediaKind.VIDEO
            mime?.startsWith("image/") == true -> MediaKind.IMAGE
            mime?.startsWith("audio/") == true -> MediaKind.AUDIO
            mime?.startsWith("video/") == true -> MediaKind.VIDEO
            extension in IMAGE_EXT -> MediaKind.IMAGE
            extension in AUDIO_EXT -> MediaKind.AUDIO
            extension in VIDEO_EXT -> MediaKind.VIDEO
            else -> MediaKind.VIDEO
        }

        fun sanitize(value: String?): String? =
            value?.filterNot { it.isISOControl() }?.trim()?.take(ProtocolConstants.MAX_TEXT_FIELD_LENGTH)?.takeIf { it.isNotEmpty() }

        private fun titleFromUri(uri: URI): String? = try {
            uri.rawPath?.substringAfterLast('/')?.let { URLDecoder.decode(it, "UTF-8") }?.let(::sanitize)
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}
