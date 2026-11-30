package com.example.casting_receiver.media.controller

import com.example.casting_receiver.media.model.CastMediaItem
import com.example.casting_receiver.media.model.CastState
import com.example.casting_receiver.media.model.TrackKind
import kotlinx.coroutines.flow.StateFlow


interface CastController {
    val state: StateFlow<CastState>

    fun load(items: List<CastMediaItem>, startIndex: Int = 0, slideshowIntervalMs: Long = 0, repeat: Boolean = false)
    fun pause()
    fun resume()
    fun togglePlayPause()
    fun stop()
    fun seekTo(positionMs: Long): Boolean
    fun seekBy(deltaMs: Long): Boolean
    fun next(): Boolean
    fun previous(): Boolean
    fun setVolume(volume: Float, muted: Boolean? = null)
    fun setSpeed(speed: Float): Boolean
    fun selectTrack(kind: TrackKind, trackId: String?): Boolean
    fun setSlideshow(intervalMs: Long)
    fun retry()

    fun onBackgrounded()
}

fun interface PlaybackServiceStarter {
    fun ensureStarted()
}
