package com.example.casting_receiver.media.player

import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.example.casting_receiver.media.model.PlaybackErrorType
import com.example.casting_receiver.media.model.PlaybackStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackStatusMapperTest {
    private fun map(state: Int, playing: Boolean = false, media: Boolean = true, ready: Boolean = false, error: Boolean = false) =
        PlaybackStatusMapper.map(state, playing, media, ready, error)

    @Test
    fun `state transitions`() {
        assertEquals(PlaybackStatus.IDLE, map(Player.STATE_IDLE, media = false))
        assertEquals(PlaybackStatus.LOADING, map(Player.STATE_BUFFERING))
        assertEquals(PlaybackStatus.BUFFERING, map(Player.STATE_BUFFERING, ready = true))
        assertEquals(PlaybackStatus.PLAYING, map(Player.STATE_READY, playing = true, ready = true))
        assertEquals(PlaybackStatus.PAUSED, map(Player.STATE_READY, playing = false, ready = true))
        assertEquals(PlaybackStatus.ENDED, map(Player.STATE_ENDED, ready = true))
        assertEquals(PlaybackStatus.ERROR, map(Player.STATE_READY, playing = true, error = true))
    }

    @Test
    fun `permanent http errors are not retried, transient ones are`() {
        assertTrue(ReceiverLoadErrorPolicy.isPermanent(404))
        assertTrue(ReceiverLoadErrorPolicy.isPermanent(403))
        assertFalse(ReceiverLoadErrorPolicy.isPermanent(408))
        assertFalse(ReceiverLoadErrorPolicy.isPermanent(429))
        assertFalse(ReceiverLoadErrorPolicy.isPermanent(503))
    }

    @Test
    fun `errors map to user facing categories`() {
        val net = PlaybackStatusMapper.mapError(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        assertEquals(PlaybackErrorType.NETWORK, net.type)
        assertTrue(net.recoverable)
        val fmt = PlaybackStatusMapper.mapError(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED)
        assertEquals(PlaybackErrorType.UNSUPPORTED_FORMAT, fmt.type)
        assertFalse(fmt.recoverable)
        assertEquals(PlaybackErrorType.INVALID_SOURCE, PlaybackStatusMapper.mapError(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS).type)
        assertEquals(PlaybackErrorType.TIMEOUT, PlaybackStatusMapper.mapError(PlaybackException.ERROR_CODE_TIMEOUT).type)
        assertEquals(PlaybackErrorType.UNKNOWN, PlaybackStatusMapper.mapError(-12345).type)
    }
}
