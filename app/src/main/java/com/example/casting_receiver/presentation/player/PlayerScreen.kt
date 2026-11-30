package com.example.casting_receiver.presentation.player

import android.os.Build
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.casting_receiver.R
import com.example.casting_receiver.media.model.CastMediaItem
import com.example.casting_receiver.media.model.CastState
import com.example.casting_receiver.media.model.ImageState
import com.example.casting_receiver.media.model.MediaKind
import com.example.casting_receiver.media.model.PlaybackStatus
import com.example.casting_receiver.media.model.TrackKind
import com.example.casting_receiver.presentation.components.DialogAction
import com.example.casting_receiver.presentation.components.TvButton
import com.example.casting_receiver.presentation.components.TvButtonStyle
import com.example.casting_receiver.presentation.components.TvDialog
import com.example.casting_receiver.presentation.components.TvIconButton
import com.example.casting_receiver.presentation.components.requestFocusWhenReady
import com.example.casting_receiver.presentation.theme.ReceiverColors
import com.example.casting_receiver.presentation.theme.TvDimens
import kotlinx.coroutines.delay

private enum class PhotoMode { FIT, FILL, ZOOM }

@Composable
fun PlayerScreen(viewModel: PlayerViewModel) {
    val state by viewModel.castState.collectAsStateWithLifecycle()
    val player by viewModel.player.collectAsStateWithLifecycle()
    val item = state.current ?: return
    val status = state.playback.status

    var controlsVisible by remember { mutableStateOf(true) }
    var interaction by remember { mutableIntStateOf(0) }
    var confirmExit by remember { mutableStateOf(false) }
    var trackDialog by remember { mutableStateOf<TrackKind?>(null) }
    var photoMode by remember { mutableStateOf(PhotoMode.FIT) }
    var pan by remember { mutableStateOf(Offset.Zero) }

    val rootFocus = remember { FocusRequester() }
    val primaryFocus = remember { FocusRequester() }
    val errorFocus = remember { FocusRequester() }

    val isAudio = item.kind == MediaKind.AUDIO
    val isImage = item.kind == MediaKind.IMAGE
    val hasError = status == PlaybackStatus.ERROR
    val dialogOpen = confirmExit || trackDialog != null
    val showControls = (controlsVisible || isAudio) && !hasError

    fun bump() { interaction++ }
    fun reveal() { controlsVisible = true; bump() }

    LaunchedEffect(controlsVisible, interaction, status, dialogOpen) {
        if (controlsVisible && !isAudio && !dialogOpen && (status == PlaybackStatus.PLAYING || status == PlaybackStatus.BUFFERING)) {
            delay(CONTROLS_TIMEOUT_MS)
            controlsVisible = false
        }
    }
    LaunchedEffect(showControls, hasError, item.id) {
        when {
            hasError -> errorFocus
            showControls -> primaryFocus
            else -> rootFocus
        }.requestFocusWhenReady()
    }
    LaunchedEffect(item.id) {
        pan = Offset.Zero
        photoMode = PhotoMode.FIT
    }

    BackHandler(enabled = !dialogOpen) {
        if (controlsVisible && !isAudio && !hasError) controlsVisible = false else confirmExit = true
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown || dialogOpen) return@onPreviewKeyEvent false
                bump()
                when (e.key) {
                    Key.MediaPlayPause -> { viewModel.togglePlayPause(); reveal(); return@onPreviewKeyEvent true }
                    Key.MediaPlay -> { viewModel.play(); reveal(); return@onPreviewKeyEvent true }
                    Key.MediaPause -> { viewModel.pause(); reveal(); return@onPreviewKeyEvent true }
                    Key.MediaFastForward -> { viewModel.seekForward(); reveal(); return@onPreviewKeyEvent true }
                    Key.MediaRewind -> { viewModel.seekBackward(); reveal(); return@onPreviewKeyEvent true }
                    Key.MediaNext -> { viewModel.next(); return@onPreviewKeyEvent true }
                    Key.MediaPrevious -> { viewModel.previous(); return@onPreviewKeyEvent true }
                    Key.MediaStop -> { confirmExit = true; return@onPreviewKeyEvent true }
                }
                if (showControls || hasError) return@onPreviewKeyEvent false
                val zoomed = isImage && photoMode == PhotoMode.ZOOM
                when (e.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { reveal(); true }
                    Key.DirectionLeft -> {
                        when {
                            zoomed -> pan = pan.copy(x = (pan.x + PAN_STEP).coerceAtMost(MAX_PAN))
                            isImage -> viewModel.previous()
                            else -> { viewModel.seekBackward(); reveal() }
                        }
                        true
                    }
                    Key.DirectionRight -> {
                        when {
                            zoomed -> pan = pan.copy(x = (pan.x - PAN_STEP).coerceAtLeast(-MAX_PAN))
                            isImage -> viewModel.next()
                            else -> { viewModel.seekForward(); reveal() }
                        }
                        true
                    }
                    Key.DirectionUp -> { if (zoomed) pan = pan.copy(y = (pan.y + PAN_STEP).coerceAtMost(MAX_PAN)) else reveal(); true }
                    Key.DirectionDown -> { if (zoomed) pan = pan.copy(y = (pan.y - PAN_STEP).coerceAtLeast(-MAX_PAN)) else reveal(); true }
                    else -> false
                }
            },
    ) {
        when (item.kind) {
            MediaKind.VIDEO -> VideoSurface(player)
            MediaKind.AUDIO -> MusicView(item, state, viewModel, primaryFocus, ::bump)
            MediaKind.IMAGE -> PhotoView(state, photoMode, pan)
        }

        if (status == PlaybackStatus.LOADING || (status == PlaybackStatus.BUFFERING && !isAudio)) {
            LoadingOverlay(if (status == PlaybackStatus.LOADING) item.title else null)
        }

        if (!isAudio) {
            AnimatedVisibility(visible = showControls, enter = fadeIn(), exit = fadeOut()) {
                if (isImage) {
                    PhotoControls(item, state, photoMode, viewModel, primaryFocus, ::bump) {
                        photoMode = PhotoMode.entries[(photoMode.ordinal + 1) % PhotoMode.entries.size]
                        pan = Offset.Zero
                    }
                } else {
                    VideoControls(item, state, viewModel, primaryFocus, ::bump, onTracks = { trackDialog = it })
                }
            }
        }

        if (hasError) {
            ErrorOverlay(
                message = state.playback.error?.message ?: "Playback failed.",
                focus = errorFocus,
                onRetry = viewModel::retry,
                onStop = viewModel::stop,
                onNext = if (state.hasNext) ({ viewModel.next() }) else null,
            )
        }
    }

    if (confirmExit) {
        TvDialog(
            title = "Stop casting?",
            message = "Playback will stop and the TV will return to the receiver home screen. Your phone stays connected.",
            onDismiss = { confirmExit = false },
            actions = listOf(
                DialogAction("Keep watching", { confirmExit = false }, TvButtonStyle.Primary),
                DialogAction("Stop casting", { confirmExit = false; viewModel.stop() }, TvButtonStyle.Danger),
            ),
        )
    }

    trackDialog?.let { kind ->
        val tracks = state.playback.tracks.filter { it.kind == kind }
        val firstFocus = remember { FocusRequester() }
        TvDialog(
            title = if (kind == TrackKind.TEXT) "Subtitles" else "Audio track",
            onDismiss = { trackDialog = null },
            actions = listOf(DialogAction("Close", { trackDialog = null })),
            initialFocus = firstFocus,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (kind == TrackKind.TEXT) {
                    TvButton(
                        text = if (tracks.none { it.selected }) "✓  Off" else "Off",
                        onClick = { viewModel.selectTrack(kind, null); trackDialog = null },
                        modifier = Modifier.focusRequester(firstFocus),
                    )
                }
                tracks.forEachIndexed { i, t ->
                    TvButton(
                        text = (if (t.selected) "✓  " else "") + t.label + (t.language?.let { " ($it)" } ?: ""),
                        onClick = { viewModel.selectTrack(kind, t.id); trackDialog = null },
                        modifier = if (i == 0 && kind == TrackKind.AUDIO) Modifier.focusRequester(firstFocus) else Modifier,
                    )
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoSurface(player: Player?) {
    AndroidView(
        factory = { context ->
            PlayerView(context).apply {
                useController = false
                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setKeepContentOnPlayerReset(true)
                isFocusable = false
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
        },
        update = { view -> if (view.player !== player) view.player = player },
        onRelease = { view -> view.player = null },
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun PhotoView(state: CastState, mode: PhotoMode, pan: Offset) {
    Crossfade(targetState = state.image, label = "photo") { image ->
        when (image) {
            is ImageState.Ready -> {
                val bitmap = image.image.handle as ImageBitmap
                Image(
                    bitmap = bitmap,
                    contentDescription = state.current?.title,
                    contentScale = if (mode == PhotoMode.FILL) ContentScale.Crop else ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            if (mode == PhotoMode.ZOOM) {
                                scaleX = 2f
                                scaleY = 2f
                                translationX = pan.x * size.width
                                translationY = pan.y * size.height
                            }
                        },
                )
            }
            else -> Box(Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun MusicView(item: CastMediaItem, state: CastState, viewModel: PlayerViewModel, primaryFocus: FocusRequester, onInteract: () -> Unit) {
    val artwork by produceState<ImageBitmap?>(null, item.artworkUrl) {
        value = item.artworkUrl?.let { viewModel.loadArtwork(it)?.handle as? ImageBitmap }
    }
    Box(Modifier.fillMaxSize()) {
        artwork?.let {
            Image(
                it, null, contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(60.dp) else Modifier)
                    .graphicsLayer { alpha = 0.45f },
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.linearGradient(listOf(Color.Black.copy(alpha = 0.55f), ReceiverColors.Background.copy(alpha = 0.92f))),
            ),
        )
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 96.dp, vertical = 64.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(56.dp),
        ) {
            Box(
                Modifier
                    .size(340.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(ReceiverColors.AccentGradient),
                contentAlignment = Alignment.Center,
            ) {
                val art = artwork
                if (art != null) Image(art, item.album ?: item.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else Icon(painterResource(R.drawable.ic_music), null, tint = Color.White, modifier = Modifier.size(140.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("NOW PLAYING", style = MaterialTheme.typography.labelMedium, color = ReceiverColors.VioletLight)
                Text(item.title, style = MaterialTheme.typography.displayMedium, color = ReceiverColors.TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                item.artist?.let { Text(it, style = MaterialTheme.typography.headlineMedium, color = ReceiverColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                item.album?.let { Text(it, style = MaterialTheme.typography.titleMedium, color = ReceiverColors.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Spacer(Modifier.height(18.dp))
                SeekBar(state, viewModel, onInteract)
                Spacer(Modifier.height(18.dp))
                TransportRow(state, viewModel, primaryFocus, onInteract, showSeek = false)
                if (state.queue.size > 1) {
                    Text("Track ${state.index + 1} of ${state.queue.size}", style = MaterialTheme.typography.labelLarge, color = ReceiverColors.TextTertiary)
                }
            }
        }
    }
}

@Composable
private fun VideoControls(
    item: CastMediaItem,
    state: CastState,
    viewModel: PlayerViewModel,
    primaryFocus: FocusRequester,
    onInteract: () -> Unit,
    onTracks: (TrackKind) -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxWidth().height(160.dp).align(Alignment.TopCenter)
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent))),
        )
        Box(
            Modifier.fillMaxWidth().fillMaxHeight(0.5f).align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))),
        )
        Column(
            Modifier.align(Alignment.TopStart).padding(horizontal = TvDimens.OverscanHorizontal, vertical = TvDimens.OverscanVertical),
        ) {
            Text(item.title, style = MaterialTheme.typography.headlineLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (state.queue.size > 1) {
                Text("${state.index + 1} of ${state.queue.size}", style = MaterialTheme.typography.labelLarge, color = ReceiverColors.TextSecondary)
            }
        }
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = TvDimens.OverscanHorizontal, vertical = TvDimens.OverscanVertical),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            SeekBar(state, viewModel, onInteract)
            Box(Modifier.fillMaxWidth()) {
                Box(Modifier.align(Alignment.Center)) { TransportRow(state, viewModel, primaryFocus, onInteract, showSeek = true) }
                Row(Modifier.align(Alignment.CenterEnd), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    val tracks = state.playback.tracks
                    if (tracks.any { it.kind == TrackKind.TEXT }) {
                        TvIconButton(R.drawable.ic_subtitles, "Subtitles", { onInteract(); onTracks(TrackKind.TEXT) }, size = 52.dp)
                    }
                    if (tracks.count { it.kind == TrackKind.AUDIO } > 1) {
                        TvIconButton(R.drawable.ic_audio_track, "Audio track", { onInteract(); onTracks(TrackKind.AUDIO) }, size = 52.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun TransportRow(state: CastState, viewModel: PlayerViewModel, primaryFocus: FocusRequester, onInteract: () -> Unit, showSeek: Boolean) {
    val playing = state.playback.status == PlaybackStatus.PLAYING || state.playback.status == PlaybackStatus.BUFFERING
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
        if (state.queue.size > 1) {
            TvIconButton(R.drawable.ic_skip_previous, "Previous", { onInteract(); viewModel.previous() }, size = 56.dp, enabled = state.hasPrevious || state.playback.positionMs > 3_000)
        }
        if (showSeek) TvIconButton(R.drawable.ic_fast_rewind, "Back 10 seconds", { onInteract(); viewModel.seekBackward() }, size = 56.dp)
        TvIconButton(
            if (playing) R.drawable.ic_pause else R.drawable.ic_play,
            if (playing) "Pause" else "Play",
            { onInteract(); viewModel.togglePlayPause() },
            size = 76.dp,
            emphasized = true,
            modifier = Modifier.focusRequester(primaryFocus),
        )
        if (showSeek) TvIconButton(R.drawable.ic_fast_forward, "Forward 10 seconds", { onInteract(); viewModel.seekForward() }, size = 56.dp)
        if (state.queue.size > 1) {
            TvIconButton(R.drawable.ic_skip_next, "Next", { onInteract(); viewModel.next() }, size = 56.dp, enabled = state.hasNext)
        }
    }
}

@Composable
private fun SeekBar(state: CastState, viewModel: PlayerViewModel, onInteract: () -> Unit) {
    val p = state.playback
    val duration = p.durationMs.coerceAtLeast(0)
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(if (focused) 12.dp else 6.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.18f))
                .then(if (focused) Modifier.border(1.dp, Color.White, CircleShape) else Modifier)
                .onKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown || duration <= 0) return@onKeyEvent false
                    when (e.key) {
                        Key.DirectionLeft -> { onInteract(); viewModel.seekBackward(); true }
                        Key.DirectionRight -> { onInteract(); viewModel.seekForward(); true }
                        else -> false
                    }
                }
                .focusable(enabled = duration > 0, interactionSource = interaction),
        ) {
            if (duration > 0) {
                Box(Modifier.fillMaxHeight().fillMaxWidth((p.bufferedMs.toFloat() / duration).coerceIn(0f, 1f)).background(Color.White.copy(alpha = 0.3f)))
                Box(Modifier.fillMaxHeight().fillMaxWidth((p.positionMs.toFloat() / duration).coerceIn(0f, 1f)).background(ReceiverColors.AccentGradient))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(formatTime(p.positionMs), style = MaterialTheme.typography.labelLarge, color = Color.White)
            Spacer(Modifier.weight(1f))
            Text(if (duration > 0) formatTime(duration) else "LIVE", style = MaterialTheme.typography.labelLarge, color = ReceiverColors.TextSecondary)
        }
    }
}

@Composable
private fun PhotoControls(
    item: CastMediaItem,
    state: CastState,
    mode: PhotoMode,
    viewModel: PlayerViewModel,
    primaryFocus: FocusRequester,
    onInteract: () -> Unit,
    onCycleMode: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxWidth().height(220.dp).align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))),
        )
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .padding(horizontal = TvDimens.OverscanHorizontal, vertical = TvDimens.OverscanVertical),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text(item.title, style = MaterialTheme.typography.headlineMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (state.queue.size > 1) {
                        Text("${state.index + 1} of ${state.queue.size}", style = MaterialTheme.typography.labelLarge, color = ReceiverColors.TextSecondary)
                    }
                }
                Text(
                    when (mode) {
                        PhotoMode.FIT -> "Fit to screen"
                        PhotoMode.FILL -> "Fill screen"
                        PhotoMode.ZOOM -> "Zoom 2× — hide controls, then use arrows to pan"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = ReceiverColors.TextSecondary,
                )
            }
            val multiple = state.queue.size > 1
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                if (multiple) {
                    TvIconButton(R.drawable.ic_skip_previous, "Previous photo", { onInteract(); viewModel.previous() }, size = 56.dp, enabled = state.hasPrevious)
                    TvIconButton(
                        if (state.slideshowRunning) R.drawable.ic_pause else R.drawable.ic_slideshow,
                        if (state.slideshowRunning) "Pause slideshow" else "Start slideshow",
                        { onInteract(); viewModel.toggleSlideshow() },
                        size = 72.dp,
                        emphasized = true,
                        modifier = Modifier.focusRequester(primaryFocus),
                    )
                    TvIconButton(R.drawable.ic_skip_next, "Next photo", { onInteract(); viewModel.next() }, size = 56.dp, enabled = state.hasNext)
                    Spacer(Modifier.width(24.dp))
                }
                TvIconButton(
                    if (mode == PhotoMode.ZOOM) R.drawable.ic_fit else R.drawable.ic_zoom,
                    "Change zoom",
                    { onInteract(); onCycleMode() },
                    size = 56.dp,
                    modifier = if (multiple) Modifier else Modifier.focusRequester(primaryFocus),
                )
            }
        }
    }
}

@Composable
private fun LoadingOverlay(title: String?) {
    Box(Modifier.fillMaxSize().background(if (title != null) Color.Black.copy(alpha = 0.6f) else Color.Transparent), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
            CircularProgressIndicator(color = ReceiverColors.Violet, strokeWidth = 5.dp, modifier = Modifier.size(72.dp))
            if (title != null) {
                Text("Loading", style = MaterialTheme.typography.labelLarge, color = ReceiverColors.TextSecondary)
                Text(title, style = MaterialTheme.typography.headlineMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun ErrorOverlay(message: String, focus: FocusRequester, onRetry: () -> Unit, onStop: () -> Unit, onNext: (() -> Unit)?) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.8f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .width(640.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(ReceiverColors.SurfaceRaised)
                .border(1.dp, ReceiverColors.Error.copy(alpha = 0.4f), RoundedCornerShape(24.dp))
                .padding(36.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(painterResource(R.drawable.ic_error), null, tint = ReceiverColors.Error, modifier = Modifier.size(56.dp))
            Text("Can't play this media", style = MaterialTheme.typography.headlineMedium, color = ReceiverColors.TextPrimary)
            Text(message, style = MaterialTheme.typography.bodyLarge, color = ReceiverColors.TextSecondary)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                TvButton("Retry", onRetry, icon = R.drawable.ic_refresh, style = TvButtonStyle.Primary, modifier = Modifier.focusRequester(focus))
                if (onNext != null) TvButton("Skip", onNext, icon = R.drawable.ic_skip_next)
                TvButton("Stop casting", onStop, icon = R.drawable.ic_stop, style = TvButtonStyle.Danger)
            }
        }
    }
}

private fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

private const val CONTROLS_TIMEOUT_MS = 5_000L
private const val PAN_STEP = 0.08f
private const val MAX_PAN = 0.25f
