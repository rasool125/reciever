package com.example.casting_receiver.media.player

import androidx.media3.common.Player
import com.example.casting_receiver.media.model.CastMediaItem
import com.example.casting_receiver.media.model.PlaybackSnapshot
import com.example.casting_receiver.media.model.TrackKind
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

sealed interface PlayerEvent {
    data object MediaEnded : PlayerEvent
}

interface MediaPlayerManager {
    val snapshot: StateFlow<PlaybackSnapshot>
    val player: StateFlow<Player?>
    val events: SharedFlow<PlayerEvent>

    fun load(item: CastMediaItem)
    fun play()
    fun pause()
    fun stop()
    fun seekTo(positionMs: Long)
    fun seekBy(deltaMs: Long)
    fun setVolume(volume: Float)
    fun setMuted(muted: Boolean)
    fun setSpeed(speed: Float)
    fun selectTrack(kind: TrackKind, trackId: String?): Boolean
    fun retry()
    fun release()
}
