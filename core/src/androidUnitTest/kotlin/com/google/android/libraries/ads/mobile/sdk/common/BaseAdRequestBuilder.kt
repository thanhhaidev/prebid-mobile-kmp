package com.google.android.libraries.ads.mobile.sdk.common

/** A stand-in for the GMA Next-Gen SDK's base request builder, which the SDK finds by name; only what Prebid calls. */
@Suppress("UNCHECKED_CAST")
abstract class BaseAdRequestBuilder<T : BaseAdRequestBuilder<T>>(val adUnitId: String) {
    val customTargeting = LinkedHashMap<String, String>()

    fun putCustomTargeting(key: String, value: String): T {
        customTargeting[key] = value
        return this as T
    }
}

/** As `BannerAdRequest.Builder`: a subclass, matched through its base class. */
class FakeBannerAdRequestBuilder(adUnitId: String) : BaseAdRequestBuilder<FakeBannerAdRequestBuilder>(adUnitId)
