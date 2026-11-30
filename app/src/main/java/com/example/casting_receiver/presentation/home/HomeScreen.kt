package com.example.casting_receiver.presentation.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.casting_receiver.R
import com.example.casting_receiver.ads.AdContent
import com.example.casting_receiver.domain.model.ReceiverState
import com.example.casting_receiver.media.model.MediaKind
import com.example.casting_receiver.network.discovery.NetworkTransport
import com.example.casting_receiver.presentation.components.AppLogo
import com.example.casting_receiver.presentation.components.GlassCard
import com.example.casting_receiver.presentation.components.PulseRings
import com.example.casting_receiver.presentation.components.QrCode
import com.example.casting_receiver.presentation.components.ReceiverBackground
import com.example.casting_receiver.presentation.components.StatusPill
import com.example.casting_receiver.presentation.components.TvButton
import com.example.casting_receiver.presentation.components.TvButtonStyle
import com.example.casting_receiver.presentation.components.requestFocusWhenReady
import com.example.casting_receiver.presentation.theme.ReceiverColors
import com.example.casting_receiver.presentation.theme.TvDimens
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onOpenSettings: () -> Unit,
    onRequestPermission: () -> Unit,
) {
    val receiver by viewModel.receiverState.collectAsStateWithLifecycle()
    val cast by viewModel.castState.collectAsStateWithLifecycle()
    val playerVisible by viewModel.playerVisible.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val ad by viewModel.ad.collectAsStateWithLifecycle()
    val status = HomeStatus.derive(receiver, cast, playerVisible)

    BackHandler(enabled = status is HomeStatus.Receiving) { viewModel.stopCasting() }

    val primaryFocus = remember { FocusRequester() }
    val settingsFocus = remember { FocusRequester() }
    val hasPrimaryAction = status is HomeStatus.Stopped || status is HomeStatus.Failed || status is HomeStatus.Connected || status is HomeStatus.Receiving
    LaunchedEffect(status::class) {
        (if (hasPrimaryAction) primaryFocus else settingsFocus).requestFocusWhenReady()
    }

    Box(Modifier.fillMaxSize()) {
        ReceiverBackground()
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = TvDimens.OverscanHorizontal, vertical = TvDimens.OverscanVertical),
        ) {
            TopBar(receiver, onOpenSettings, settingsFocus)
            if (!receiver.localNetworkPermissionGranted) {
                Spacer(Modifier.height(12.dp))
                PermissionBanner(onRequestPermission)
            }
            Spacer(Modifier.height(TvDimens.GapLarge))
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(36.dp)) {
                Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                    AnimatedContent(
                        targetState = status,
                        contentKey = { it::class },
                        transitionSpec = { (fadeIn() + slideInVertically { it / 12 }) togetherWith fadeOut() },
                        label = "status",
                    ) { s ->
                        StatusPanel(s, receiver, viewModel, primaryFocus)
                    }
                }
                PairingCard(receiver, Modifier.width(300.dp).fillMaxHeight())
            }
            Spacer(Modifier.height(TvDimens.Gap))
            BottomBar(ad)
        }

        AnimatedVisibility(
            visible = notice != null,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 90.dp),
        ) {
            notice?.let { NoticeToast(it) }
        }
    }
}

@Composable
private fun TopBar(receiver: ReceiverState, onOpenSettings: () -> Unit, settingsFocus: FocusRequester) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        AppLogo(48.dp)
        Spacer(Modifier.width(16.dp))
        Column {
            Text("Cast Receiver", style = MaterialTheme.typography.titleLarge, color = ReceiverColors.TextPrimary)
            Text(receiver.receiverName, style = MaterialTheme.typography.labelMedium, color = ReceiverColors.TextSecondary)
        }
        Spacer(Modifier.weight(1f))
        val network = receiver.network
        val (label, color, icon) = when {
            !network.isConnected -> Triple("No network", ReceiverColors.Error, R.drawable.ic_error)
            network.transport == NetworkTransport.ETHERNET -> Triple("Ethernet · ${network.ipAddress}", ReceiverColors.Success, R.drawable.ic_ethernet)
            network.transport == NetworkTransport.WIFI -> Triple("Wi-Fi · ${network.ipAddress}", ReceiverColors.Success, R.drawable.ic_wifi)
            else -> Triple("Connected · ${network.ipAddress}", ReceiverColors.Warning, R.drawable.ic_wifi)
        }
        StatusPill(label, color, icon = icon)
        Spacer(Modifier.width(16.dp))
        TvButton("Settings", onOpenSettings, icon = R.drawable.ic_settings, modifier = Modifier.focusRequester(settingsFocus))
    }
}

@Composable
private fun PermissionBanner(onRequestPermission: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ReceiverColors.Warning.copy(alpha = 0.12f))
            .border(1.dp, ReceiverColors.Warning.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_info), null, tint = ReceiverColors.Warning, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Text(
            "Local network access is off. Phones may not be able to find or connect to this TV.",
            style = MaterialTheme.typography.bodyMedium,
            color = ReceiverColors.TextPrimary,
            modifier = Modifier.weight(1f),
        )
        TvButton("Allow", onRequestPermission, style = TvButtonStyle.Primary)
    }
}

@Composable
private fun StatusPanel(status: HomeStatus, receiver: ReceiverState, viewModel: HomeViewModel, primaryFocus: FocusRequester) {
    when (status) {
        HomeStatus.Waiting -> WaitingPanel(receiver)
        HomeStatus.Starting -> MessagePanel(
            icon = { CircularProgressIndicator(color = ReceiverColors.Violet, strokeWidth = 4.dp, modifier = Modifier.size(64.dp)) },
            title = "Starting receiver…",
            body = "Getting ready to accept connections.",
        )
        HomeStatus.NoNetwork -> MessagePanel(
            icon = { BigIcon(R.drawable.ic_wifi, ReceiverColors.Error) },
            title = "No network connection",
            body = "Connect this TV to the same Wi-Fi or Ethernet network as your phone. The receiver will come back automatically.",
        )
        HomeStatus.Stopped -> MessagePanel(
            icon = { BigIcon(R.drawable.ic_cast, ReceiverColors.TextSecondary) },
            title = "Receiver is paused",
            body = "Start the receiver so phones on your network can find this TV.",
        ) {
            TvButton("Start receiver", viewModel::startReceiver, icon = R.drawable.ic_play, style = TvButtonStyle.Primary, modifier = Modifier.focusRequester(primaryFocus))
        }
        is HomeStatus.Failed -> MessagePanel(
            icon = { BigIcon(R.drawable.ic_error, ReceiverColors.Error) },
            title = "Receiver couldn't start",
            body = status.message,
        ) {
            TvButton("Try again", viewModel::startReceiver, icon = R.drawable.ic_refresh, style = TvButtonStyle.Primary, modifier = Modifier.focusRequester(primaryFocus))
        }
        is HomeStatus.Connecting -> MessagePanel(
            icon = {
                PulseRings(Modifier.size(140.dp), color = ReceiverColors.Blue, durationMs = 1_400) {
                    Icon(painterResource(R.drawable.ic_phone), null, tint = ReceiverColors.TextPrimary, modifier = Modifier.size(44.dp))
                }
            },
            title = "Connecting…",
            body = (status.deviceName?.let { "$it is connecting." } ?: "A phone is connecting.") +
                " Confirm the pairing code on your phone if asked.",
        ) {
            LinearProgressIndicator(
                color = ReceiverColors.Blue,
                trackColor = ReceiverColors.SurfaceFocused,
                modifier = Modifier.width(360.dp).height(6.dp).clip(CircleShape),
            )
        }
        is HomeStatus.Connected -> MessagePanel(
            icon = { BigIcon(R.drawable.ic_check_circle, ReceiverColors.Success) },
            title = "Phone Connected",
            body = buildString {
                append(status.deviceName)
                if (status.otherDevices > 0) append(" and ${status.otherDevices} other device${if (status.otherDevices > 1) "s" else ""}")
                append(" can now cast to this TV. Pick a video, song or photo on your phone.")
            },
        ) {
            TvButton("Disconnect", viewModel::disconnectAll, icon = R.drawable.ic_close, style = TvButtonStyle.Danger, modifier = Modifier.focusRequester(primaryFocus))
        }
        is HomeStatus.Receiving -> MessagePanel(
            icon = {
                PulseRings(Modifier.size(140.dp), color = ReceiverColors.Violet, durationMs = 1_200) {
                    val icon = when (status.kind) {
                        MediaKind.VIDEO -> R.drawable.ic_movie
                        MediaKind.AUDIO -> R.drawable.ic_music
                        MediaKind.IMAGE -> R.drawable.ic_photo
                    }
                    Icon(painterResource(icon), null, tint = ReceiverColors.TextPrimary, modifier = Modifier.size(44.dp))
                }
            },
            title = "Receiving media",
            body = status.title,
        ) {
            LinearProgressIndicator(
                color = ReceiverColors.Violet,
                trackColor = ReceiverColors.SurfaceFocused,
                modifier = Modifier.width(360.dp).height(6.dp).clip(CircleShape),
            )
            Spacer(Modifier.height(20.dp))
            TvButton("Cancel", viewModel::stopCasting, icon = R.drawable.ic_stop, modifier = Modifier.focusRequester(primaryFocus))
        }
    }
}

@Composable
private fun WaitingPanel(receiver: ReceiverState) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PulseRings(Modifier.size(124.dp)) { AppLogo(56.dp) }
            Spacer(Modifier.width(20.dp))
            Column {
                Text("Ready to Cast", style = MaterialTheme.typography.displayLarge, color = ReceiverColors.TextPrimary, maxLines = 1)
                Text("Open your casting app and select this TV.", style = MaterialTheme.typography.bodyLarge, color = ReceiverColors.TextSecondary)
            }
        }
        Row(
            Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(ReceiverColors.SurfaceRaised.copy(alpha = 0.8f))
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_tv), null, tint = ReceiverColors.VioletLight, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Text("This TV appears as ", style = MaterialTheme.typography.titleMedium, color = ReceiverColors.TextSecondary)
            Text(
                receiver.advertisedName ?: receiver.receiverName,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = ReceiverColors.TextPrimary,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Step(1, "Join the same Wi-Fi network as this TV.")
            Step(2, "Open your casting app and tap Cast.")
            Step(3, "Choose this TV, or scan the QR code.")
        }
    }
}

@Composable
private fun Step(number: Int, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(30.dp).clip(CircleShape).background(ReceiverColors.Violet.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center,
        ) {
            Text("$number", style = MaterialTheme.typography.labelLarge, color = ReceiverColors.VioletLight)
        }
        Spacer(Modifier.width(14.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = ReceiverColors.TextPrimary)
    }
}

@Composable
private fun MessagePanel(
    icon: @Composable () -> Unit,
    title: String,
    body: String,
    actions: (@Composable () -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        icon()
        Text(title, style = MaterialTheme.typography.displayMedium, color = ReceiverColors.TextPrimary)
        Text(
            body,
            style = MaterialTheme.typography.bodyLarge,
            color = ReceiverColors.TextSecondary,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(0.9f),
        )
        if (actions != null) {
            Spacer(Modifier.height(4.dp))
            Column { actions() }
        }
    }
}

@Composable
private fun BigIcon(icon: Int, tint: Color) {
    Box(
        Modifier.size(96.dp).clip(CircleShape).background(tint.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), null, tint = tint, modifier = Modifier.size(52.dp))
    }
}

@Composable
private fun PairingCard(receiver: ReceiverState, modifier: Modifier = Modifier) {
    GlassCard(modifier) {
        Column(
            Modifier.padding(horizontal = 22.dp, vertical = 18.dp).fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("SCAN OR ENTER CODE TO PAIR", style = MaterialTheme.typography.labelMedium, color = ReceiverColors.VioletLight)
            Box(
                Modifier
                    .weight(1f)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White)
                    .padding(8.dp),
                contentAlignment = Alignment.Center,
            ) {
                receiver.pairingUri?.let { QrCode(it, Modifier.fillMaxSize()) }
            }
            val code = receiver.pairingCode
            Text(
                code?.code?.chunked(3)?.joinToString(" ") ?: "— — —",
                style = MaterialTheme.typography.headlineLarge.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, letterSpacing = 3.sp),
                color = ReceiverColors.TextPrimary,
            )
            if (code != null) {
                val now by produceState(System.currentTimeMillis(), code) {
                    while (true) {
                        value = System.currentTimeMillis()
                        delay(1_000)
                    }
                }
                val total = (code.expiresAtMs - code.issuedAtMs).coerceAtLeast(1)
                val remaining = (code.expiresAtMs - now).coerceAtLeast(0)
                LinearProgressIndicator(
                    progress = { remaining.toFloat() / total },
                    color = ReceiverColors.Violet,
                    trackColor = ReceiverColors.SurfaceFocused,
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                )
                Text(
                    "New code in ${remaining / 60_000}:${"%02d".format((remaining / 1000) % 60)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = ReceiverColors.TextTertiary,
                    maxLines = 1,
                )
            }
            Text(
                "${receiver.network.ipAddress ?: "No IP"}  ·  port ${receiver.port}",
                style = MaterialTheme.typography.labelLarge,
                color = ReceiverColors.TextSecondary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun BottomBar(ad: AdContent?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("SUPPORTS", style = MaterialTheme.typography.labelMedium, color = ReceiverColors.TextTertiary)
        Spacer(Modifier.width(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MediaChip(R.drawable.ic_movie, "Video")
            MediaChip(R.drawable.ic_music, "Music")
            MediaChip(R.drawable.ic_photo, "Photos")
            MediaChip(R.drawable.ic_cast, "HLS · DASH")
        }
        Spacer(Modifier.width(20.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            if (ad != null) AdSlot(ad)
        }
    }
}

@Composable
private fun MediaChip(icon: Int, label: String) {
    Row(
        Modifier
            .clip(CircleShape)
            .background(ReceiverColors.SurfaceRaised.copy(alpha = 0.8f))
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), null, tint = ReceiverColors.TextSecondary, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = ReceiverColors.TextSecondary)
    }
}

@Composable
private fun AdSlot(ad: AdContent) {
    val (headline, body) = when (ad) {
        is AdContent.HousePromo -> ad.headline to ad.body
        is AdContent.Banner -> ad.advertiser to (ad.clickThroughLabel ?: "")
        is AdContent.VideoAdTag -> return
    }
    Row(
        Modifier
            .widthIn(max = 360.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(ReceiverColors.SurfaceRaised.copy(alpha = 0.85f))
            .border(1.dp, ReceiverColors.Outline, RoundedCornerShape(14.dp))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (ad is AdContent.HousePromo) "TIP" else "AD",
            style = MaterialTheme.typography.labelMedium,
            color = ReceiverColors.Warning,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(ReceiverColors.Warning.copy(alpha = 0.14f))
                .padding(horizontal = 8.dp, vertical = 3.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column {
            Text(headline, style = MaterialTheme.typography.labelLarge, color = ReceiverColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(body, style = MaterialTheme.typography.labelMedium, color = ReceiverColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun NoticeToast(notice: HomeNotice) {
    val color = if (notice.isError) ReceiverColors.Error else ReceiverColors.Success
    Row(
        Modifier
            .clip(CircleShape)
            .background(ReceiverColors.SurfaceFocused)
            .border(1.dp, color.copy(alpha = 0.5f), CircleShape)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(if (notice.isError) R.drawable.ic_error else R.drawable.ic_info),
            null,
            tint = color,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(notice.message, style = MaterialTheme.typography.titleMedium, color = ReceiverColors.TextPrimary)
    }
}
