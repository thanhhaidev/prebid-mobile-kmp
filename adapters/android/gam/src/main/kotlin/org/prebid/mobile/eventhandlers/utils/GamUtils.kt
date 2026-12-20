package org.prebid.mobile.eventhandlers.utils

import android.os.Bundle
import com.google.android.gms.ads.admanager.AdManagerAdRequest
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeCustomFormatAd
import org.prebid.mobile.NativeAdUnit

/**
 * GAM native through the original API, as Android's `GamUtils`: [prepare] puts the keywords `fetchDemand` left in a
 * `Bundle` into the GAM request's custom targeting, and [didPrebidWin] tells whether the native ad GAM returned is
 * Prebid's line item, whose ad the app then reads with `PrebidMediation.nativeAd(extras.getString(NativeAdUnit.BUNDLE_KEY_CACHE_ID))`.
 */
public object GamUtils {
    private const val KEY_IS_PREBID_CREATIVE = "isPrebid"

    /** The keys this object put in a request's custom targeting, removed before the next keywords go in. */
    private val reservedKeys = HashSet<String>()

    /** Puts the string values of [extras], but the native cache id, into [adRequest]'s custom targeting. */
    @JvmStatic
    public fun prepare(adRequest: AdManagerAdRequest, extras: Bundle) {
        val keywords = extras.keySet()
            .filter { it != NativeAdUnit.BUNDLE_KEY_CACHE_ID }
            .mapNotNull { key -> (extras.get(key) as? String)?.let { key to it } }
            .toMap()
        handleGamCustomTargetingUpdate(adRequest, keywords)
    }

    /** Replaces the keywords a previous call put into [adRequest]'s custom targeting with [keywords]. */
    @JvmStatic
    public fun handleGamCustomTargetingUpdate(adRequest: AdManagerAdRequest, keywords: Map<String, String>?) {
        val targeting = adRequest.customTargeting
        synchronized(reservedKeys) { reservedKeys.forEach(targeting::remove) }
        if (keywords.isNullOrEmpty()) return
        synchronized(reservedKeys) {
            keywords.forEach { (key, value) ->
                targeting.putString(key, value)
                reservedKeys += key
            }
        }
    }

    /** True when a unified native ad is Prebid's: its body is `isPrebid`. */
    @JvmStatic
    public fun didPrebidWin(unifiedNativeAd: NativeAd?): Boolean = unifiedNativeAd?.body == KEY_IS_PREBID_CREATIVE

    /** True when a custom-format native ad is Prebid's: its `isPrebid` text is `1`. */
    @JvmStatic
    public fun didPrebidWin(ad: NativeCustomFormatAd?): Boolean = ad?.getText(KEY_IS_PREBID_CREATIVE)?.toString() == "1"
}
