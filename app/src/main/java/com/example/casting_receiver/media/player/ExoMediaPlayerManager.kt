package com.example.casting_receiver.media.player

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.example.casting_receiver.media.model.CastMediaItem
import com.example.casting_receiver.media.model.MediaKind
import com.example.casting_receiver.media.model.PlaybackError
import com.example.casting_receiver.media.model.PlaybackErrorType
import com.example.casting_receiver.media.model.PlaybackSnapshot
import com.example.casting_receiver.media.model.PlaybackStatus
import com.example.casting_receiver.media.model.StreamFormat
import com.example.casting_receiver.media.model.TrackKind
import com.example.casting_receiver.media.model.TrackOption
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale



@OptIn(UnstableApi::class)
class ExoMediaPlayerManager(
    private val context: Context,
    private val mainScope: CoroutineScope,
) : MediaPlayerManager {

    private val _snapshot = MutableStateFlow(PlaybackSnapshot())
    override val snapshot: StateFlow<PlaybackSnapshot> = _snapshot.asStateFlow()

    private val _player = MutableStateFlow<Player?>(null)
    override val player: StateFlow<Player?> = _player.asStateFlow()

    private val _events = MutableSharedFlow<PlayerEvent>(extraBufferCapacity = 8)
    override val events: SharedFlow<PlayerEvent> = _events.asSharedFlow()

    private var exo: ExoPlayer? = null
    private var currentItem: CastMediaItem? = null
    private var hasBeenReady = false
    private var error: PlaybackError? = null
    private var retryAttempt = 0
    private var volume = 1f
    private var muted = false
    private var speed = 1f

    private var tickerJob: Job? = null
    private var timeoutJob: Job? = null
    private var retryJob: Job? = null
    private var releaseJob: Job? = null

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                hasBeenReady = true
                retryAttempt = 0
                timeoutJob?.cancel()
            }
            if (playbackState == Player.STATE_ENDED) {
                _events.tryEmit(PlayerEvent.MediaEnded)
            }
            publish()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) startTicker()
            publish()
        }

        override fun onPlayerError(e: PlaybackException) = handleError(e)

        override fun onTracksChanged(tracks: Tracks) = publish()

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) = publish()

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) = publish()
    }

    private fun obtainPlayer(): ExoPlayer {
        releaseJob?.cancel()
        exo?.let { return it }

        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setConnectTimeoutMs(CONNECT_TIMEOUT_MS)
            .setReadTimeoutMs(READ_TIMEOUT_MS)
            // Only http <-> https redirects; HttpDataSource can never open file:// or content://.
            .setAllowCrossProtocolRedirects(true)

        val mediaSourceFactory = DefaultMediaSourceFactory(httpFactory)
            .setLoadErrorHandlingPolicy(ReceiverLoadErrorPolicy(LOAD_RETRY_COUNT))

        val renderersFactory = DefaultRenderersFactory(context)
            .setEnableDecoderFallback(true)

        val player = ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(SEEK_INCREMENT_MS)
            .setSeekForwardIncrementMs(SEEK_INCREMENT_MS)
            .build()
        player.addListener(listener)
        player.volume = if (muted) 0f else volume
        player.setPlaybackSpeed(speed)
        exo = player
        _player.value = player
        return player
    }

    override fun load(item: CastMediaItem) {
        require(item.kind != MediaKind.IMAGE) { "Images are not played through ExoPlayer" }
        val player = obtainPlayer()
        cancelJobs()
        currentItem = item
        hasBeenReady = false
        error = null
        retryAttempt = 0

        player.setMediaItem(item.toMediaItem(), item.startPositionMs.coerceAtLeast(0))
        player.playWhenReady = item.autoPlay
        player.prepare()
        publish()

        timeoutJob = mainScope.launch {
            delay(LOAD_TIMEOUT_MS)
            if (!hasBeenReady && currentItem?.id == item.id && error == null) {
                Log.w(TAG, "Media load timed out")
                exo?.stop()
                error = PlaybackError(PlaybackErrorType.TIMEOUT, "The media took too long to load.", true)
                publish()
            }
        }
    }

    override fun play() {
        val p = exo ?: return
        if (error != null) {
            retry()
            return
        }
        if (p.playbackState == Player.STATE_ENDED) p.seekTo(0)
        if (p.playbackState == Player.STATE_IDLE) p.prepare()
        p.play()
        publish()
    }

    override fun pause() {
        exo?.pause()
        publish()
    }

    override fun stop() {
        cancelJobs()
        currentItem = null
        error = null
        hasBeenReady = false
        exo?.let {
            it.stop()
            it.clearMediaItems()
        }
        publish()
        scheduleRelease()
    }

    override fun seekTo(positionMs: Long) {
        val p = exo ?: return
        val duration = p.duration.takeIf { it != C.TIME_UNSET && it > 0 }
        val target = if (duration != null) positionMs.coerceIn(0, duration) else positionMs.coerceAtLeast(0)
        p.seekTo(target)
        publish()
    }

    override fun seekBy(deltaMs: Long) {
        val p = exo ?: return
        seekTo(p.currentPosition + deltaMs)
    }

    override fun setVolume(volume: Float) {
        this.volume = volume.coerceIn(0f, 1f)
        exo?.volume = if (muted) 0f else this.volume
        publish()
    }

    override fun setMuted(muted: Boolean) {
        this.muted = muted
        exo?.volume = if (muted) 0f else volume
        publish()
    }

    override fun setSpeed(speed: Float) {
        this.speed = speed.coerceIn(MIN_SPEED, MAX_SPEED)
        exo?.setPlaybackSpeed(this.speed)
        publish()
    }

    override fun selectTrack(kind: TrackKind, trackId: String?): Boolean {
        val p = exo ?: return false
        val type = if (kind == TrackKind.AUDIO) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT
        if (trackId == null) {
            if (kind != TrackKind.TEXT) return false
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
            publish()
            return true
        }
        val (groupIndex, trackIndex) = trackId.split(':').mapNotNull { it.toIntOrNull() }
            .takeIf { it.size == 2 }?.let { it[0] to it[1] } ?: return false
        val group = p.currentTracks.groups.getOrNull(groupIndex) ?: return false
        if (group.type != type || trackIndex !in 0 until group.length || !group.isTrackSupported(trackIndex)) return false
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(type, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, trackIndex))
            .build()
        publish()
        return true
    }

    override fun retry() {
        val p = exo ?: return
        val item = currentItem ?: return
        retryJob?.cancel()
        if (!hasBeenReady) {
            load(item)
            return
        }
        error = null
        p.prepare()
        p.play()
        publish()
    }

    override fun release() {
        cancelJobs()
        releaseJob?.cancel()
        exo?.let {
            it.removeListener(listener)
            it.release()
        }
        exo = null
        currentItem = null
        _player.value = null
        _snapshot.value = PlaybackSnapshot(volume = volume, muted = muted, speed = speed)
    }

    private fun handleError(e: PlaybackException) {
        val p = exo ?: return
        Log.w(TAG, "Playback error ${e.errorCodeName}", e)
        if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            p.seekToDefaultPosition()
            p.prepare()
            return
        }
        val mapped = PlaybackStatusMapper.mapError(e.errorCode)
        if (mapped.recoverable && retryAttempt < MAX_RETRIES) {
            val attempt = retryAttempt++
            val backoff = RETRY_BASE_DELAY_MS shl attempt
            Log.i(TAG, "Retrying playback in ${backoff}ms (attempt ${attempt + 1}/$MAX_RETRIES)")
            retryJob?.cancel()
            retryJob = mainScope.launch {
                delay(backoff)
                if (exo === p && currentItem != null) {
                    p.prepare()
                    if (currentItem?.autoPlay != false) p.play()
                }
            }
            publish(bufferingOverride = true)
            return
        }
        timeoutJob?.cancel()
        error = mapped
        publish()
    }

    private fun publish(bufferingOverride: Boolean = false) {
        val p = exo
        if (p == null) {
            _snapshot.value = PlaybackSnapshot(volume = volume, muted = muted, speed = speed)
            return
        }
        val hasMedia = currentItem != null
        var status = PlaybackStatusMapper.map(
            playbackState = p.playbackState,
            isPlaying = p.isPlaying,
            hasMedia = hasMedia,
            hasBeenReady = hasBeenReady,
            hasError = error != null,
        )
        if (bufferingOverride && error == null && hasMedia) {
            status = if (hasBeenReady) PlaybackStatus.BUFFERING
            else PlaybackStatus.LOADING
        }
        _snapshot.value = PlaybackSnapshot(
            status = status,
            positionMs = if (hasMedia) p.currentPosition.coerceAtLeast(0) else 0,
            durationMs = if (hasMedia) p.duration.takeIf { it != C.TIME_UNSET }?.coerceAtLeast(0) ?: 0 else 0,
            bufferedMs = if (hasMedia) p.bufferedPosition.coerceAtLeast(0) else 0,
            isBuffering = bufferingOverride || p.playbackState == Player.STATE_BUFFERING,
            volume = volume,
            muted = muted,
            speed = speed,
            tracks = if (hasMedia) collectTracks(p.currentTracks) else emptyList(),
            error = error,
        )
    }

    private fun collectTracks(tracks: Tracks): List<TrackOption> {
        val result = mutableListOf<TrackOption>()
        tracks.groups.forEachIndexed { groupIndex, group ->
            val kind = when (group.type) {
                C.TRACK_TYPE_AUDIO -> TrackKind.AUDIO
                C.TRACK_TYPE_TEXT -> TrackKind.TEXT
                else -> return@forEachIndexed
            }
            for (trackIndex in 0 until group.length) {
                if (!group.isTrackSupported(trackIndex)) continue
                val format = group.getTrackFormat(trackIndex)
                val language = format.language?.takeIf { it != C.LANGUAGE_UNDETERMINED }
                val label = format.label
                    ?: language?.let { Locale.forLanguageTag(it).displayLanguage.takeIf(String::isNotBlank) }
                    ?: "${if (kind == TrackKind.AUDIO) "Audio" else "Subtitle"} ${trackIndex + 1}"
                result += TrackOption(
                    id = "$groupIndex:$trackIndex",
                    kind = kind,
                    label = label,
                    language = language,
                    selected = group.isTrackSelected(trackIndex),
                )
            }
        }
        return result
    }

    private fun startTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = mainScope.launch {
            while (isActive) {
                val p = exo ?: break
                if (!p.isPlaying && p.playbackState != Player.STATE_BUFFERING) break
                publish()
                delay(TICK_INTERVAL_MS)
            }
        }
    }

    private fun scheduleRelease() {
        releaseJob?.cancel()
        releaseJob = mainScope.launch {
            delay(IDLE_RELEASE_DELAY_MS)
            if (currentItem == null) release()
        }
    }

    private fun cancelJobs() {
        tickerJob?.cancel()
        timeoutJob?.cancel()
        retryJob?.cancel()
    }

    private fun CastMediaItem.toMediaItem(): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setArtworkUri(artworkUrl?.let(Uri::parse))
            .setMediaType(if (kind == MediaKind.AUDIO) MediaMetadata.MEDIA_TYPE_MUSIC else MediaMetadata.MEDIA_TYPE_VIDEO)
            .build()
        val subtitleConfigs = subtitles.map { sub ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                .setMimeType(sub.mimeType)
                .setLanguage(sub.language)
                .setLabel(sub.label)
                .build()
        }
        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(url)
            .setMimeType(
                when (format) {
                    StreamFormat.HLS -> MimeTypes.APPLICATION_M3U8
                    StreamFormat.DASH -> MimeTypes.APPLICATION_MPD
                    StreamFormat.PROGRESSIVE -> null
                },
            )
            .setSubtitleConfigurations(subtitleConfigs)
            .setMediaMetadata(metadata)
            .build()
    }

    companion object {
        private const val TAG = "ExoMediaPlayerManager"
        const val USER_AGENT = "CastReceiverTV/1.0 (Android TV; Media3)"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 20_000
        private const val LOAD_RETRY_COUNT = 6
        const val LOAD_TIMEOUT_MS = 45_000L
        private const val MAX_RETRIES = 3
        private const val RETRY_BASE_DELAY_MS = 2_000L
        private const val TICK_INTERVAL_MS = 500L
        private const val IDLE_RELEASE_DELAY_MS = 30_000L
        const val SEEK_INCREMENT_MS = 10_000L
        const val MIN_SPEED = 0.25f
        const val MAX_SPEED = 4f
    }
}
