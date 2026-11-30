package com.example.casting_receiver.presentation.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.casting_receiver.BuildConfig
import com.example.casting_receiver.R
import com.example.casting_receiver.ads.AdConsentStatus
import com.example.casting_receiver.data.model.ReceiverSettings
import com.example.casting_receiver.domain.model.ServerRunState
import com.example.casting_receiver.network.discovery.NetworkTransport
import com.example.casting_receiver.network.discovery.RegistrationState
import com.example.casting_receiver.network.protocol.ProtocolConstants
import com.example.casting_receiver.presentation.components.DialogAction
import com.example.casting_receiver.presentation.components.ReceiverBackground
import com.example.casting_receiver.presentation.components.TvButton
import com.example.casting_receiver.presentation.components.TvButtonStyle
import com.example.casting_receiver.presentation.components.TvDialog
import com.example.casting_receiver.presentation.components.requestFocusWhenReady
import com.example.casting_receiver.presentation.theme.ReceiverColors
import com.example.casting_receiver.presentation.theme.TvDimens
import kotlinx.coroutines.delay

private enum class SettingsDialog { NAME, PORT, RESET, DISCONNECT, PRIVACY, ABOUT }

@Composable
fun SettingsScreen(viewModel: SettingsViewModel, onBack: () -> Unit) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val receiver by viewModel.receiverState.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<SettingsDialog?>(null) }
    val firstRow = remember { FocusRequester() }

    BackHandler(enabled = dialog == null, onBack = onBack)
    LaunchedEffect(Unit) { firstRow.requestFocusWhenReady() }

    Box(Modifier.fillMaxSize()) {
        ReceiverBackground(animate = false)
        Row(
            Modifier.fillMaxSize().padding(horizontal = TvDimens.OverscanHorizontal, vertical = TvDimens.OverscanVertical),
            horizontalArrangement = Arrangement.spacedBy(48.dp),
        ) {
            Column(Modifier.width(260.dp).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                TvButton("Back", onBack, icon = R.drawable.ic_arrow_back)
                Spacer(Modifier.height(8.dp))
                Text("Settings", style = MaterialTheme.typography.displayMedium, color = ReceiverColors.TextPrimary)
                Text(
                    "Use ▲ ▼ to move and Select to change a setting.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ReceiverColors.TextSecondary,
                )
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                item { Section("Receiver") }
                item {
                    SettingRow("Receiver name", settings.receiverName, onClick = { dialog = SettingsDialog.NAME }, modifier = Modifier.focusRequester(firstRow))
                }
                item { SettingRow("Receiver ID", settings.receiverId.ifEmpty { "—" }, subtitle = "Stable identifier used by phones to recognise this TV") }
                item {
                    val running = receiver.runState == ServerRunState.RUNNING || receiver.runState == ServerRunState.STARTING
                    SettingRow(
                        "Receiver",
                        if (running) "Running" else "Stopped",
                        subtitle = if (running) "Select to stop accepting connections" else "Select to start the receiver",
                        onClick = { if (running) viewModel.stopReceiver() else viewModel.startReceiver() },
                    )
                }
                item { ToggleRow("Auto-start receiver", "Start listening for phones whenever the app opens", settings.autoStart, viewModel::setAutoStart) }
                item { ToggleRow("Keep screen awake while casting", "Prevents the screensaver during playback", settings.keepScreenOn, viewModel::setKeepScreenOn) }

                item { Section("Pairing") }
                item {
                    SettingRow(
                        "Pairing code lifetime",
                        "${settings.pairingCodeLifetimeMinutes} min",
                        subtitle = "Codes are single-use and rotate automatically",
                        onClick = viewModel::cyclePairingLifetime,
                    )
                }
                item { SettingRow("Show a new pairing code", receiver.pairingCode?.code?.chunked(3)?.joinToString(" ") ?: "", onClick = viewModel::refreshPairingCode) }
                item {
                    SettingRow(
                        "Paired phones",
                        "${receiver.trustedDeviceCount} remembered · ${receiver.connections.authenticatedClients.size} connected",
                        subtitle = "Remembered phones reconnect without a code",
                    )
                }
                item { SettingRow("Disconnect all devices", "", subtitle = "Phones can reconnect without pairing again", onClick = { dialog = SettingsDialog.DISCONNECT }) }
                item { SettingRow("Reset pairing", "", subtitle = "Forget every phone; they must pair again with a new code", onClick = { dialog = SettingsDialog.RESET }, danger = true) }

                item { Section("Network") }
                item {
                    val n = receiver.network
                    SettingRow(
                        "Network",
                        when {
                            !n.isConnected -> "Not connected"
                            n.transport == NetworkTransport.ETHERNET -> "Ethernet · ${n.ipAddress}"
                            n.transport == NetworkTransport.WIFI -> "Wi-Fi · ${n.ipAddress}"
                            else -> "Connected · ${n.ipAddress}"
                        },
                    )
                }
                item { SettingRow("Connection port", "${settings.port}", subtitle = "WebSocket port phones connect to", onClick = { dialog = SettingsDialog.PORT }) }
                item {
                    SettingRow(
                        "Network discovery",
                        when (val d = receiver.discovery) {
                            is RegistrationState.Registered -> "Visible as “${d.serviceName}”"
                            RegistrationState.Registering -> "Starting…"
                            is RegistrationState.Failed -> "Failed (code ${d.errorCode})"
                            RegistrationState.Unregistered -> "Not advertising"
                        },
                        subtitle = "DNS-SD service ${ProtocolConstants.SERVICE_TYPE}, protocol v${ProtocolConstants.PROTOCOL_VERSION}",
                    )
                }
                item {
                    ToggleRow(
                        "Allow HTTP internet media",
                        "Off: internet media must use HTTPS. Local phone media over HTTP always works.",
                        settings.allowCleartextInternetMedia,
                        viewModel::setAllowCleartextInternet,
                    )
                }

                item { Section("Advertising") }
                item { ToggleRow("Show promotions on the home screen", "Never shown during playback", settings.adsEnabled, viewModel::setAdsEnabled) }
                item {
                    SettingRow(
                        "Ad personalization consent",
                        when (settings.adConsent) {
                            AdConsentStatus.UNKNOWN -> "Not asked"
                            AdConsentStatus.GRANTED -> "Allowed"
                            AdConsentStatus.DENIED -> "Not allowed"
                            AdConsentStatus.NOT_REQUIRED -> "Not required"
                        },
                        subtitle = "Third-party ad providers are only used after consent",
                        onClick = viewModel::cycleAdConsent,
                    )
                }

                item { Section("About") }
                item { SettingRow("App version", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})") }
                item { SettingRow("Privacy policy", "", onClick = { dialog = SettingsDialog.PRIVACY }) }
                item { SettingRow("About this receiver", "", onClick = { dialog = SettingsDialog.ABOUT }) }
                item { Spacer(Modifier.height(40.dp)) }
            }
        }
    }

    when (dialog) {
        SettingsDialog.NAME -> TextInputDialog(
            title = "Receiver name",
            initial = settings.receiverName,
            maxLength = ReceiverSettings.MAX_NAME_LENGTH,
            keyboardType = KeyboardType.Text,
            onDismiss = { dialog = null },
            onSave = { viewModel.setReceiverName(it); null },
        )
        SettingsDialog.PORT -> TextInputDialog(
            title = "Connection port",
            initial = settings.port.toString(),
            maxLength = 5,
            keyboardType = KeyboardType.Number,
            onDismiss = { dialog = null },
            onSave = viewModel::setPort,
        )
        SettingsDialog.DISCONNECT -> TvDialog(
            title = "Disconnect all devices?",
            message = "Connected phones will be disconnected. Paired phones can reconnect without a code.",
            onDismiss = { dialog = null },
            actions = listOf(
                DialogAction("Cancel", { dialog = null }),
                DialogAction("Disconnect", { viewModel.disconnectAll(); dialog = null }, TvButtonStyle.Danger),
            ),
        )
        SettingsDialog.RESET -> TvDialog(
            title = "Reset pairing?",
            message = "All phones will be disconnected and forgotten. They'll need the new on-screen code to connect again.",
            onDismiss = { dialog = null },
            actions = listOf(
                DialogAction("Cancel", { dialog = null }),
                DialogAction("Reset", { viewModel.resetPairing(); dialog = null }, TvButtonStyle.Danger),
            ),
        )
        SettingsDialog.PRIVACY -> TvDialog(
            title = "Privacy",
            message = PRIVACY_TEXT,
            onDismiss = { dialog = null },
            actions = listOf(DialogAction("Close", { dialog = null }, TvButtonStyle.Primary)),
        )
        SettingsDialog.ABOUT -> TvDialog(
            title = "Cast Receiver",
            message = "Version ${BuildConfig.VERSION_NAME}. Receives videos, music and photos from your phone over your local network " +
                "using the ${ProtocolConstants.SERVICE_TYPE} protocol v${ProtocolConstants.PROTOCOL_VERSION}. " +
                "Playback by AndroidX Media3. This is not a Google Cast receiver.",
            onDismiss = { dialog = null },
            actions = listOf(DialogAction("Close", { dialog = null }, TvButtonStyle.Primary)),
        )
        null -> Unit
    }
}

private const val PRIVACY_TEXT =
    "This receiver works only on your local network. It doesn't create accounts, and it never sends your media anywhere — " +
        "it plays the addresses your phone sends it. Paired phones are remembered with a one-way hash of their session token. " +
        "Home-screen promotions are first-party tips; if a third-party ad provider is enabled it is only used after you give consent. " +
        "Replace this text with your published privacy policy before release."

@Composable
private fun Section(title: String) {
    Text(
        title.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = ReceiverColors.VioletLight,
        modifier = Modifier.padding(top = 18.dp, bottom = 2.dp, start = 4.dp),
    )
}

@Composable
private fun SettingRow(
    title: String,
    value: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    danger: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.02f else 1f, label = "scale")
    val bg by animateColorAsState(if (focused) ReceiverColors.SurfaceFocused else ReceiverColors.SurfaceRaised.copy(alpha = 0.75f), label = "bg")
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier
            .fillMaxWidth()
            .scale(scale)
            .clip(shape)
            .background(bg)
            .border(2.dp, if (focused) Color.White.copy(alpha = 0.85f) else Color.Transparent, shape)
            // Every row is focusable so D-pad scrolling reaches read-only rows too.
            .clickable(interactionSource = interaction, indication = null) { onClick?.invoke() }
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (danger) ReceiverColors.Error else ReceiverColors.TextPrimary)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = ReceiverColors.TextSecondary)
        }
        if (value.isNotEmpty()) {
            Text(value, style = MaterialTheme.typography.titleMedium, color = ReceiverColors.TextSecondary, maxLines = 1)
        }
        trailing?.let {
            Spacer(Modifier.width(16.dp))
            it()
        }
        if (onClick != null && trailing == null && value.isEmpty()) {
            Icon(painterResource(R.drawable.ic_arrow_back), null, tint = ReceiverColors.TextTertiary, modifier = Modifier.size(20.dp).scale(-1f, 1f))
        }
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    SettingRow(title, "", subtitle = subtitle, onClick = { onChange(!checked) }) {
        val track by animateColorAsState(if (checked) ReceiverColors.Violet else ReceiverColors.SurfaceFocused, label = "track")
        Box(
            Modifier.width(56.dp).height(30.dp).clip(CircleShape).background(track).padding(4.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(Modifier.size(22.dp).clip(CircleShape).background(Color.White))
        }
    }
}

@Composable
private fun TextInputDialog(
    title: String,
    initial: String,
    maxLength: Int,
    keyboardType: KeyboardType,
    onDismiss: () -> Unit,
    onSave: (String) -> String?,
) {
    var text by remember { mutableStateOf(initial) }
    var error by remember { mutableStateOf<String?>(null) }
    val fieldFocus = remember { FocusRequester() }
    fun save() {
        val result = onSave(text)
        if (result == null) onDismiss() else error = result
    }
    TvDialog(
        title = title,
        onDismiss = onDismiss,
        actions = listOf(
            DialogAction("Save", ::save, TvButtonStyle.Primary),
            DialogAction("Cancel", onDismiss),
        ),
        initialFocus = fieldFocus,
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(maxLength); error = null },
            singleLine = true,
            isError = error != null,
            supportingText = error?.let { { Text(it) } },
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
            textStyle = MaterialTheme.typography.titleLarge,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = ReceiverColors.Violet,
                unfocusedBorderColor = ReceiverColors.Outline,
                focusedTextColor = ReceiverColors.TextPrimary,
                unfocusedTextColor = ReceiverColors.TextPrimary,
                cursorColor = ReceiverColors.VioletLight,
            ),
            modifier = Modifier.fillMaxWidth().focusRequester(fieldFocus),
        )
    }
}
