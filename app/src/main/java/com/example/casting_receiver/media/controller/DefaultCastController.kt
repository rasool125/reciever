package com.example.casting_receiver.media.controller

import com.example.casting_receiver.ads.AdManager
import com.example.casting_receiver.ads.AdPlacement
import com.example.casting_receiver.media.model.CastMediaItem
import com.example.casting_receiver.media.model.CastState
import com.example.casting_receiver.media.model.ImageState
import com.example.casting_receiver.media.model.MediaKind
import com.example.casting_receiver.media.model.PlaybackError
import com.example.casting_receiver.media.model.PlaybackErrorType
import com.example.casting_receiver.media.model.PlaybackSnapshot
import com.example.casting_receiver.media.model.PlaybackStatus
import com.example.casting_receiver.media.model.TrackKind
import com.example.casting_receiver.media.player.MediaPlayerManager
import com.example.casting_receiver.media.player.PlayerEvent
import com.example.casting_receiver.network.http.ImageLoadException
import com.example.casting_receiver.network.http.ImageLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class DefaultCastController(
    private val player: MediaPlayerManager,
    private val imageLoader: ImageLoader,
    private val adManager: AdManager,
    private val serviceStarter: PlaybackServiceStarter,
    private val mainScope: CoroutineScope,
    private val maxImageSize: () -> Pair<Int, Int> = { 1920 to 1080 },
) : CastController {

    private val _state = MutableStateFlow(CastState())
    override val state: StateFlow<CastState> = _state.asStateFlow()

    private var loadJob: Job? = null
    private var slideshowJob: Job? = null
    private var hasPlayedFirstItem = false

    init {
        mainScope.launch {
            player.snapshot.collect { snapshot ->
                _state.update { s ->
                    val kind = s.current?.kind
                    if (kind == MediaKind.VIDEO || kind == MediaKind.AUDIO) s.copy(playback = snapshot)
                    else s.copy(playback = s.playback.copy(volume = snapshot.volume, muted = snapshot.muted, speed = snapshot.speed))
                }
            }
        }
        mainScope.launch {
            player.events.collect { event ->
                if (event is PlayerEvent.MediaEnded) onCurrentEnded()
            }
        }
    }

    override fun load(items: List<CastMediaItem>, startIndex: Int, slideshowIntervalMs: Long, repeat: Boolean) {
        if (items.isEmpty()) return
        val index = startIndex.coerceIn(0, items.lastIndex)
        val previous = _state.value.playback
        _state.value = CastState(
            queue = items,
            index = index,
            playback = PlaybackSnapshot(status = PlaybackStatus.LOADING, volume = previous.volume, muted = previous.muted, speed = previous.speed),
            slideshowIntervalMs = slideshowIntervalMs.coerceAtLeast(0),
            repeat = repeat,
        )
        hasPlayedFirstItem = false
        serviceStarter.ensureStarted()
        startCurrent()
    }

    private fun startCurrent(index: Int = _state.value.index) {
        loadJob?.cancel()
        slideshowJob?.cancel()
        val item = _state.value.queue.getOrNull(index) ?: return
        val placement = if (!hasPlayedFirstItem) AdPlacement.VIDEO_PRE_ROLL else AdPlacement.VIDEO_BETWEEN_ITEMS
        hasPlayedFirstItem = true
        _state.update {
            it.copy(
                index = index,
                image = if (item.kind == MediaKind.IMAGE) ImageState.Loading(item.url) else ImageState.None,
                slideshowRunning = false,
                playback = it.playback.copy(status = PlaybackStatus.LOADING, positionMs = 0, durationMs = 0, bufferedMs = 0, error = null, tracks = emptyList()),
            )
        }
        loadJob = mainScope.launch {
            if (item.kind != MediaKind.IMAGE) adManager.playVideoAdBreak(placement)
            when (item.kind) {
                MediaKind.IMAGE -> {
                    player.stop()
                    loadImage(item)
                }
                MediaKind.VIDEO, MediaKind.AUDIO -> player.load(item)
            }
        }
    }

    private suspend fun loadImage(item: CastMediaItem) {
        try {
            val (w, h) = maxImageSize()
            val image = imageLoader.load(item.url, w, h)
            if (_state.value.current?.id != item.id) return
            _state.update {
                it.copy(
                    image = ImageState.Ready(item.url, image),
                    playback = it.playback.copy(status = PlaybackStatus.PLAYING, error = null),
                )
            }
            if (_state.value.slideshowIntervalMs > 0 && _state.value.hasNext) startSlideshowTimer()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ImageLoadException) {
            failImage(item, e.error)
        } catch (e: Exception) {
            failImage(item, PlaybackError(PlaybackErrorType.UNKNOWN, "The image could not be shown.", false))
        }
    }

    private fun failImage(item: CastMediaItem, error: PlaybackError) {
        if (_state.value.current?.id != item.id) return
        _state.update {
            it.copy(image = ImageState.Failed(item.url, error), playback = it.playback.copy(status = PlaybackStatus.ERROR, error = error))
        }
    }

    private fun startSlideshowTimer() {
        slideshowJob?.cancel()
        val interval = _state.value.slideshowIntervalMs
        if (interval <= 0) return
        _state.update { it.copy(slideshowRunning = true, playback = it.playback.copy(status = PlaybackStatus.PLAYING)) }
        slideshowJob = mainScope.launch {
            delay(interval)
            if (!next()) _state.update { it.copy(slideshowRunning = false) }
        }
    }

    private fun onCurrentEnded() {
        val s = _state.value
        if (s.current?.kind == MediaKind.IMAGE) return
        if (s.hasNext) next()
    }

    override fun pause() {
        when (_state.value.current?.kind) {
            MediaKind.IMAGE -> {
                slideshowJob?.cancel()
                _state.update { it.copy(slideshowRunning = false, playback = it.playback.copy(status = PlaybackStatus.PAUSED)) }
            }
            MediaKind.VIDEO, MediaKind.AUDIO -> player.pause()
            null -> Unit
        }
    }

    override fun resume() {
        val s = _state.value
        when (s.current?.kind) {
            MediaKind.IMAGE -> {
                if (s.image is ImageState.Failed) {
                    retry()
                } else if (s.image is ImageState.Ready) {
                    if (s.slideshowIntervalMs > 0 && s.hasNext) startSlideshowTimer()
                    else _state.update { it.copy(playback = it.playback.copy(status = PlaybackStatus.PLAYING)) }
                }
            }
            MediaKind.VIDEO, MediaKind.AUDIO -> player.play()
            null -> Unit
        }
    }

    override fun togglePlayPause() {
        when (_state.value.playback.status) {
            PlaybackStatus.PLAYING, PlaybackStatus.BUFFERING -> pause()
            else -> resume()
        }
    }

    override fun stop() {
        loadJob?.cancel()
        slideshowJob?.cancel()
        player.stop()
        val p = _state.value.playback
        _state.value = CastState(playback = PlaybackSnapshot(volume = p.volume, muted = p.muted, speed = p.speed))
    }

    override fun seekTo(positionMs: Long): Boolean {
        val kind = _state.value.current?.kind ?: return false
        if (kind == MediaKind.IMAGE) return false
        player.seekTo(positionMs)
        return true
    }

    override fun seekBy(deltaMs: Long): Boolean {
        val kind = _state.value.current?.kind ?: return false
        if (kind == MediaKind.IMAGE) return false
        player.seekBy(deltaMs)
        return true
    }

    override fun next(): Boolean {
        val s = _state.value
        if (s.queue.isEmpty()) return false
        val target = when {
            s.index < s.queue.lastIndex -> s.index + 1
            s.repeat -> 0
            else -> return false
        }
        startCurrent(target)
        return true
    }

    override fun previous(): Boolean {
        val s = _state.value
        if (s.queue.isEmpty()) return false
        if (s.current?.kind != MediaKind.IMAGE && s.playback.positionMs > RESTART_THRESHOLD_MS) {
            player.seekTo(0)
            return true
        }
        val target = when {
            s.index > 0 -> s.index - 1
            s.repeat -> s.queue.lastIndex
            else -> return false
        }
        startCurrent(target)
        return true
    }

    override fun setVolume(volume: Float, muted: Boolean?) {
        player.setVolume(volume)
        if (muted != null) player.setMuted(muted)
    }

    override fun setSpeed(speed: Float): Boolean {
        val kind = _state.value.current?.kind ?: return false
        if (kind == MediaKind.IMAGE) return false
        player.setSpeed(speed)
        return true
    }

    override fun selectTrack(kind: TrackKind, trackId: String?): Boolean {
        val current = _state.value.current?.kind ?: return false
        if (current == MediaKind.IMAGE) return false
        return player.selectTrack(kind, trackId)
    }

    override fun setSlideshow(intervalMs: Long) {
        _state.update { it.copy(slideshowIntervalMs = intervalMs.coerceAtLeast(0)) }
        val s = _state.value
        if (s.current?.kind != MediaKind.IMAGE) return
        if (intervalMs > 0 && s.image is ImageState.Ready && s.hasNext) startSlideshowTimer()
        else {
            slideshowJob?.cancel()
            _state.update { it.copy(slideshowRunning = false) }
        }
    }

    override fun retry() {
        val item = _state.value.current ?: return
        if (item.kind == MediaKind.IMAGE) startCurrent() else player.retry()
    }

    override fun onBackgrounded() {
        when (_state.value.current?.kind) {
            MediaKind.VIDEO -> player.pause()
            MediaKind.IMAGE -> pause()
            MediaKind.AUDIO, null -> Unit
        }
    }

    private companion object {
        const val RESTART_THRESHOLD_MS = 3_000L
    }
}
