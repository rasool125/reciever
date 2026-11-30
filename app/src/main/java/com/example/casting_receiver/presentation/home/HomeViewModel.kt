package com.example.casting_receiver.presentation.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.casting_receiver.ads.AdContent
import com.example.casting_receiver.ads.AdManager
import com.example.casting_receiver.ads.AdPlacement
import com.example.casting_receiver.data.model.ReceiverSettings
import com.example.casting_receiver.domain.model.ConnectionEvent
import com.example.casting_receiver.domain.model.ReceiverState
import com.example.casting_receiver.domain.repository.ReceiverRepository
import com.example.casting_receiver.domain.repository.SettingsRepository
import com.example.casting_receiver.media.controller.CastController
import com.example.casting_receiver.media.model.CastState
import com.example.casting_receiver.media.model.PlaybackStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class HomeNotice(val message: String, val isError: Boolean = false, val id: Long = System.nanoTime())

class HomeViewModel(
    private val repository: ReceiverRepository,
    private val settingsRepository: SettingsRepository,
    private val castController: CastController,
    private val adManager: AdManager,
) : ViewModel() {

    val receiverState: StateFlow<ReceiverState> = repository.state
    val castState: StateFlow<CastState> = castController.state
    val settings: StateFlow<ReceiverSettings> = settingsRepository.settings


    val playerVisible: StateFlow<Boolean> = castController.state
        .scan(false) { visible, s ->
            when {
                !s.isActive -> false
                visible -> true
                else -> s.playback.status != PlaybackStatus.LOADING
            }
        }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _notice = MutableStateFlow<HomeNotice?>(null)
    val notice: StateFlow<HomeNotice?> = _notice.asStateFlow()

    private val _ad = MutableStateFlow<AdContent?>(null)
    val ad: StateFlow<AdContent?> = _ad.asStateFlow()

    init {
        viewModelScope.launch {
            repository.connectionEvents.collect { event ->
                _notice.value = when (event) {
                    is ConnectionEvent.Paired -> HomeNotice("${event.deviceName} paired with this TV")
                    is ConnectionEvent.Reconnected -> HomeNotice("${event.deviceName} reconnected")
                    is ConnectionEvent.Disconnected -> HomeNotice("${event.deviceName} disconnected")
                    is ConnectionEvent.PairingRejected -> HomeNotice("Pairing rejected: ${event.reason}", isError = true)
                }
            }
        }
        viewModelScope.launch {
            _notice.collect { n ->
                if (n != null) {
                    delay(NOTICE_DURATION_MS)
                    if (_notice.value?.id == n.id) _notice.value = null
                }
            }
        }
        viewModelScope.launch {
            settingsRepository.settings.map { it.adsEnabled to it.adConsent }.distinctUntilChanged().collect {
                refreshAd()
            }
        }
        viewModelScope.launch {
            while (isActive) {
                delay(AD_ROTATION_MS)
                if (!castController.state.value.isActive) refreshAd()
            }
        }
    }

    private suspend fun refreshAd() {
        val placement = when (repository.state.value.connections.phase) {
            com.example.casting_receiver.domain.model.ConnectionPhase.WAITING -> AdPlacement.WAITING_SPONSOR
            else -> AdPlacement.HOME_BANNER
        }
        _ad.value = adManager.loadDisplayAd(placement)
    }

    fun startReceiver() = repository.start()
    fun disconnectAll() = repository.disconnectAll()
    fun refreshPairingCode() = repository.refreshPairingCode()
    fun stopCasting() = castController.stop()

    private companion object {
        const val NOTICE_DURATION_MS = 4_000L
        const val AD_ROTATION_MS = 45_000L
    }
}
