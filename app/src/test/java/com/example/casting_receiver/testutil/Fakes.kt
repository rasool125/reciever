package com.example.casting_receiver.testutil

import androidx.media3.common.Player
import com.example.casting_receiver.ads.AdContent
import com.example.casting_receiver.ads.AdManager
import com.example.casting_receiver.ads.AdPlacement
import com.example.casting_receiver.media.model.CastMediaItem
import com.example.casting_receiver.media.model.LoadedImage
import com.example.casting_receiver.media.model.PlaybackError
import com.example.casting_receiver.media.model.PlaybackErrorType
import com.example.casting_receiver.media.model.PlaybackSnapshot
import com.example.casting_receiver.media.model.PlaybackStatus
import com.example.casting_receiver.media.model.TrackKind
import com.example.casting_receiver.media.player.MediaPlayerManager
import com.example.casting_receiver.media.player.PlayerEvent
import com.example.casting_receiver.network.http.ImageLoadException
import com.example.casting_receiver.network.http.ImageLoader
import com.example.casting_receiver.network.pairing.TrustedDevice
import com.example.casting_receiver.network.pairing.TrustedDeviceStore
import com.example.casting_receiver.network.websocket.ReceiverServer
import com.example.casting_receiver.network.websocket.ServerEvent
import com.example.casting_receiver.network.websocket.ServerStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class InMemoryTrustedDeviceStore : TrustedDeviceStore {
    private val state = MutableStateFlow<List<TrustedDevice>>(emptyList())
    override val devices: Flow<List<TrustedDevice>> = state
    override suspend fun getAll() = state.value
    override suspend fun upsert(device: TrustedDevice) {
        state.value = state.value.filterNot { it.clientId == device.clientId } + device
    }
    override suspend fun remove(clientId: String) {
        state.value = state.value.filterNot { it.clientId == clientId }
    }
    override suspend fun clear() {
        state.value = emptyList()
    }
}

class FakeClock(var now: Long = 1_000_000L) : () -> Long {
    override fun invoke(): Long = now
    fun advance(ms: Long) { now += ms }
}

class FakeMediaPlayerManager : MediaPlayerManager {
    val snapshotFlow = MutableStateFlow(PlaybackSnapshot())
    override val snapshot: StateFlow<PlaybackSnapshot> = snapshotFlow.asStateFlow()
    override val player: StateFlow<Player?> = MutableStateFlow(null)
    val eventsFlow = MutableSharedFlow<PlayerEvent>(extraBufferCapacity = 8)
    override val events: SharedFlow<PlayerEvent> = eventsFlow

    val loaded = mutableListOf<CastMediaItem>()
    val calls = mutableListOf<String>()
    var trackSelectResult = true

    override fun load(item: CastMediaItem) {
        loaded += item
        calls += "load"
        snapshotFlow.value = snapshotFlow.value.copy(status = PlaybackStatus.LOADING, error = null)
    }
    override fun play() { calls += "play"; snapshotFlow.value = snapshotFlow.value.copy(status = PlaybackStatus.PLAYING) }
    override fun pause() { calls += "pause"; snapshotFlow.value = snapshotFlow.value.copy(status = PlaybackStatus.PAUSED) }
    override fun stop() { calls += "stop"; snapshotFlow.value = snapshotFlow.value.copy(status = PlaybackStatus.IDLE) }
    override fun seekTo(positionMs: Long) { calls += "seekTo:$positionMs" }
    override fun seekBy(deltaMs: Long) { calls += "seekBy:$deltaMs" }
    override fun setVolume(volume: Float) { snapshotFlow.value = snapshotFlow.value.copy(volume = volume) }
    override fun setMuted(muted: Boolean) { snapshotFlow.value = snapshotFlow.value.copy(muted = muted) }
    override fun setSpeed(speed: Float) { snapshotFlow.value = snapshotFlow.value.copy(speed = speed) }
    override fun selectTrack(kind: TrackKind, trackId: String?) = trackSelectResult.also { calls += "track:$kind:$trackId" }
    override fun retry() { calls += "retry" }
    override fun release() { calls += "release" }

    fun emit(status: PlaybackStatus, positionMs: Long = 0, durationMs: Long = 60_000) {
        snapshotFlow.value = snapshotFlow.value.copy(status = status, positionMs = positionMs, durationMs = durationMs)
    }
}

class FakeImageLoader(var fail: Boolean = false) : ImageLoader {
    val requested = mutableListOf<String>()
    override suspend fun load(url: String, maxWidth: Int, maxHeight: Int): LoadedImage {
        requested += url
        if (fail) throw ImageLoadException(PlaybackError(PlaybackErrorType.NETWORK, "boom", true))
        return LoadedImage(10, 10, Any())
    }
}

class NoAdsManager : AdManager {
    val videoBreaks = mutableListOf<AdPlacement>()
    override suspend fun loadDisplayAd(placement: AdPlacement): AdContent? = null
    override suspend fun playVideoAdBreak(placement: AdPlacement) { videoBreaks += placement }
}

/** In-memory transport that records outbound frames per connection. */
class FakeReceiverServer : ReceiverServer {
    override val status = MutableStateFlow(ServerStatus.RUNNING)
    val eventFlow = MutableSharedFlow<ServerEvent>(extraBufferCapacity = 64)
    override val events: Flow<ServerEvent> = eventFlow
    val sent = mutableMapOf<String, MutableList<String>>()
    val closed = mutableMapOf<String, Int>()

    override fun start(port: Int) { status.value = ServerStatus.RUNNING }
    override suspend fun stop() { status.value = ServerStatus.STOPPED }
    override fun send(connectionId: String, text: String): Boolean {
        if (closed.containsKey(connectionId)) return false
        sent.getOrPut(connectionId) { mutableListOf() } += text
        return true
    }
    override fun close(connectionId: String, code: Int, reason: String) {
        closed[connectionId] = code
        eventFlow.tryEmit(ServerEvent.Closed(connectionId, code, reason))
    }

    fun messagesFor(connectionId: String): List<String> = sent[connectionId].orEmpty()
}
