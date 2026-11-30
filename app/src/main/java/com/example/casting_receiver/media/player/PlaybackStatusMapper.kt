package com.example.casting_receiver.media.player

import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.example.casting_receiver.media.model.PlaybackError
import com.example.casting_receiver.media.model.PlaybackErrorType
import com.example.casting_receiver.media.model.PlaybackStatus

object PlaybackStatusMapper {

    fun map(
        playbackState: Int,
        isPlaying: Boolean,
        hasMedia: Boolean,
        hasBeenReady: Boolean,
        hasError: Boolean,
    ): PlaybackStatus = when {
        hasError -> PlaybackStatus.ERROR
        !hasMedia -> PlaybackStatus.IDLE
        playbackState == Player.STATE_IDLE -> if (hasBeenReady) PlaybackStatus.PAUSED else PlaybackStatus.LOADING
        playbackState == Player.STATE_BUFFERING -> if (hasBeenReady) PlaybackStatus.BUFFERING else PlaybackStatus.LOADING
        playbackState == Player.STATE_READY -> if (isPlaying) PlaybackStatus.PLAYING else PlaybackStatus.PAUSED
        playbackState == Player.STATE_ENDED -> PlaybackStatus.ENDED
        else -> PlaybackStatus.IDLE
    }

    fun mapError(errorCode: Int): PlaybackError = when (errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ->
            PlaybackError(PlaybackErrorType.NETWORK, "Can't reach the media server. Check that the phone and TV are on the same Wi-Fi.", true)
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_TIMEOUT ->
            PlaybackError(PlaybackErrorType.TIMEOUT, "The media server took too long to respond.", true)
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED ->
            PlaybackError(PlaybackErrorType.NETWORK, "The connection to the media server was interrupted.", true)
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
            PlaybackError(PlaybackErrorType.INVALID_SOURCE, "The media could not be found on the server.", false)
        PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE ->
            PlaybackError(PlaybackErrorType.INVALID_SOURCE, "The server did not return playable media.", false)
        PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION ->
            PlaybackError(PlaybackErrorType.INVALID_SOURCE, "This media address is not allowed.", false)
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ->
            PlaybackError(PlaybackErrorType.UNSUPPORTED_FORMAT, "The media file appears to be damaged.", false)
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ->
            PlaybackError(PlaybackErrorType.UNSUPPORTED_FORMAT, "This TV can't play this media format.", false)
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED ->
            PlaybackError(PlaybackErrorType.DECODER, "The TV's decoder failed to play this media.", false)
        else -> PlaybackError(PlaybackErrorType.UNKNOWN, "Playback failed.", false)
    }
}
