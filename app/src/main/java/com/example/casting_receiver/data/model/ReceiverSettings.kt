package com.example.casting_receiver.data.model

import com.example.casting_receiver.ads.AdConsentStatus
import com.example.casting_receiver.network.protocol.ProtocolConstants

data class ReceiverSettings(
    val receiverId: String = "",
    val receiverName: String = DEFAULT_NAME,
    val port: Int = ProtocolConstants.DEFAULT_PORT,
    val autoStart: Boolean = true,
    val keepScreenOn: Boolean = true,
    val pairingCodeLifetimeMinutes: Int = 5,
    val adsEnabled: Boolean = true,
    val adConsent: AdConsentStatus = AdConsentStatus.UNKNOWN,
    val allowCleartextInternetMedia: Boolean = false,
) {
    companion object {
        const val DEFAULT_NAME = "My TV Receiver"
        const val MAX_NAME_LENGTH = 40
        val PAIRING_LIFETIME_OPTIONS = listOf(2, 5, 10, 30)
    }
}
