package com.example.casting_receiver.presentation.player

import androidx.lifecycle.ViewModel
import androidx.media3.common.Player
import com.example.casting_receiver.media.controller.CastController
import com.example.casting_receiver.media.model.CastState
import com.example.casting_receiver.media.model.LoadedImage
import com.example.casting_receiver.media.model.TrackKind
import com.example.casting_receiver.media.player.ExoMediaPlayerManager
import com.example.casting_receiver.media.player.MediaPlayerManager
import com.example.casting_receiver.network.http.ImageLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow

class PlayerViewModel(
    private val castController: CastController,
    playerManager: MediaPlayerManager,
    private val imageLoader: ImageLoader,
) : ViewModel() {

    val castState: StateFlow<CastState> = castController.state

    val player: StateFlow<Player?> = playerManager.player

    fun togglePlayPause() = castController.togglePlayPause()
    fun play() = castController.resume()
    fun pause() = castController.pause()
    fun seekForward() = castController.seekBy(ExoMediaPlayerManager.SEEK_INCREMENT_MS)
    fun seekBackward() = castController.seekBy(-ExoMediaPlayerManager.SEEK_INCREMENT_MS)
    fun seekTo(positionMs: Long) = castController.seekTo(positionMs)
    fun next() = castController.next()
    fun previous() = castController.previous()
    fun stop() = castController.stop()
    fun retry() = castController.retry()
    fun selectTrack(kind: TrackKind, id: String?) = castController.selectTrack(kind, id)

    fun toggleSlideshow() {
        val s = castState.value
        if (s.slideshowRunning) castController.pause()
        else {
            if (s.slideshowIntervalMs <= 0) castController.setSlideshow(DEFAULT_SLIDESHOW_MS)
            castController.resume()
        }
    }

    suspend fun loadArtwork(url: String): LoadedImage? = try {
        imageLoader.load(url, 800, 800)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private companion object {
        const val DEFAULT_SLIDESHOW_MS = 5_000L
    }
}
