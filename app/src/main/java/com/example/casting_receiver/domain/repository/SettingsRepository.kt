package com.example.casting_receiver.domain.repository

import com.example.casting_receiver.ads.AdConsentStatus
import com.example.casting_receiver.data.model.ReceiverSettings
import kotlinx.coroutines.flow.StateFlow

interface SettingsRepository {
    val settings: StateFlow<ReceiverSettings>
    suspend fun load(): ReceiverSettings

    suspend fun setReceiverName(name: String)
    suspend fun setPort(port: Int)
    suspend fun setAutoStart(enabled: Boolean)
    suspend fun setKeepScreenOn(enabled: Boolean)
    suspend fun setPairingCodeLifetime(minutes: Int)
    suspend fun setAdsEnabled(enabled: Boolean)
    suspend fun setAdConsent(status: AdConsentStatus)
    suspend fun setAllowCleartextInternetMedia(enabled: Boolean)
}
