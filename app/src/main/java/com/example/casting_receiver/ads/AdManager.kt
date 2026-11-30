package com.example.casting_receiver.ads

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow

data class AdPreferences(
    val adsEnabled: Boolean,
    val consent: AdConsentStatus,
)

interface AdManager {
    suspend fun loadDisplayAd(placement: AdPlacement): AdContent?
    suspend fun playVideoAdBreak(placement: AdPlacement)
}

class DefaultAdManager(
    private val provider: AdProvider,
    private val preferences: StateFlow<AdPreferences>,
) : AdManager {

    private fun allowed(): Boolean {
        val prefs = preferences.value
        if (!prefs.adsEnabled) return false
        if (provider.requiresConsent &&
            prefs.consent != AdConsentStatus.GRANTED &&
            prefs.consent != AdConsentStatus.NOT_REQUIRED
        ) return false
        return true
    }

    override suspend fun loadDisplayAd(placement: AdPlacement): AdContent? {
        if (placement.isVideo || !allowed()) return null
        return try {
            provider.load(placement)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Ad load failed for $placement", e)
            null
        }
    }

    override suspend fun playVideoAdBreak(placement: AdPlacement) {
        if (!placement.isVideo || !allowed()) return
        try {
            val ad = provider.load(placement) as? AdContent.VideoAdTag ?: return
            provider.playVideoAd(ad)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Video ad break failed for $placement", e)
        }
    }

    private companion object {
        const val TAG = "AdManager"
    }
}
