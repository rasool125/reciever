package com.example.casting_receiver.ads


interface AdProvider {
    val id: String
    val requiresConsent: Boolean

    suspend fun load(placement: AdPlacement): AdContent?
    suspend fun playVideoAd(ad: AdContent.VideoAdTag) {}
}

class HousePromoAdProvider : AdProvider {
    override val id: String = "house"
    override val requiresConsent: Boolean = false

    private val promos = listOf(
        "Pair once, reconnect instantly" to "Your phone remembers this TV. Next time it connects without a code.",
        "Cast whole albums" to "Send a playlist from your phone and control it from the couch.",
        "Photo slideshows" to "Share a photo folder and let the TV advance through it automatically.",
    )
    private var index = 0

    override suspend fun load(placement: AdPlacement): AdContent? {
        if (placement.isVideo) return null
        val (headline, body) = promos[index++ % promos.size]
        return AdContent.HousePromo(placement, headline, body)
    }
}
