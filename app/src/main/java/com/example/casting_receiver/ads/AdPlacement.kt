package com.example.casting_receiver.ads

enum class AdPlacement(val isVideo: Boolean, val allowsOverPlayback: Boolean = false) {
    HOME_BANNER(isVideo = false),
    WAITING_SPONSOR(isVideo = false),
    DISCONNECTED_PROMO(isVideo = false),
    VIDEO_PRE_ROLL(isVideo = true),
    VIDEO_BETWEEN_ITEMS(isVideo = true),
}

enum class AdConsentStatus { UNKNOWN, GRANTED, DENIED, NOT_REQUIRED }

sealed interface AdContent {
    val placement: AdPlacement
    data class HousePromo(
        override val placement: AdPlacement,
        val headline: String,
        val body: String,
    ) : AdContent
    data class Banner(
        override val placement: AdPlacement,
        val imageUrl: String,
        val advertiser: String,
        val clickThroughLabel: String? = null,
    ) : AdContent
    data class VideoAdTag(
        override val placement: AdPlacement,
        val adTagUrl: String,
    ) : AdContent
}
