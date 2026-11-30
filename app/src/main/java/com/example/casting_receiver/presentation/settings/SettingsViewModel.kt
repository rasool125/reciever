package com.example.casting_receiver.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.casting_receiver.ads.AdConsentStatus
import com.example.casting_receiver.data.model.ReceiverSettings
import com.example.casting_receiver.domain.model.ReceiverState
import com.example.casting_receiver.domain.repository.ReceiverRepository
import com.example.casting_receiver.domain.repository.SettingsRepository
import com.example.casting_receiver.network.protocol.ProtocolConstants
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val receiverRepository: ReceiverRepository,
) : ViewModel() {

    val settings: StateFlow<ReceiverSettings> = settingsRepository.settings
    val receiverState: StateFlow<ReceiverState> = receiverRepository.state

    fun setReceiverName(name: String) = launch { settingsRepository.setReceiverName(name) }

    fun setPort(text: String): String? {
        val port = text.trim().toIntOrNull()
        if (port == null || port !in ProtocolConstants.MIN_PORT..ProtocolConstants.MAX_PORT) {
            return "Enter a number between ${ProtocolConstants.MIN_PORT} and ${ProtocolConstants.MAX_PORT}"
        }
        launch { settingsRepository.setPort(port) }
        return null
    }

    fun setAutoStart(enabled: Boolean) = launch {
        settingsRepository.setAutoStart(enabled)
        if (enabled) receiverRepository.start()
    }

    fun setKeepScreenOn(enabled: Boolean) = launch { settingsRepository.setKeepScreenOn(enabled) }

    fun cyclePairingLifetime() = launch {
        val options = ReceiverSettings.PAIRING_LIFETIME_OPTIONS
        val current = options.indexOf(settings.value.pairingCodeLifetimeMinutes)
        settingsRepository.setPairingCodeLifetime(options[(current + 1) % options.size])
    }

    fun setAdsEnabled(enabled: Boolean) = launch { settingsRepository.setAdsEnabled(enabled) }

    fun cycleAdConsent() = launch {
        val next = when (settings.value.adConsent) {
            AdConsentStatus.UNKNOWN, AdConsentStatus.NOT_REQUIRED -> AdConsentStatus.GRANTED
            AdConsentStatus.GRANTED -> AdConsentStatus.DENIED
            AdConsentStatus.DENIED -> AdConsentStatus.GRANTED
        }
        settingsRepository.setAdConsent(next)
    }

    fun setAllowCleartextInternet(enabled: Boolean) = launch { settingsRepository.setAllowCleartextInternetMedia(enabled) }

    fun refreshPairingCode() = receiverRepository.refreshPairingCode()
    fun disconnectAll() = receiverRepository.disconnectAll()
    fun resetPairing() = launch { receiverRepository.resetPairing() }
    fun startReceiver() = receiverRepository.start()
    fun stopReceiver() = receiverRepository.stop()

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
