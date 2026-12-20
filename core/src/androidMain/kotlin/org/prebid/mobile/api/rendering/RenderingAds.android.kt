package org.prebid.mobile.api.rendering

import org.prebid.mobile.AdSize
import org.prebid.mobile.AdUnitFormat
import org.prebid.mobile.PlatformContext

/** Android's rendering interstitial keeps prebid-mobile-android's name, `InterstitialAdUnit`. */
public actual typealias InterstitialRenderingAdUnit = InterstitialAdUnit

private fun PlatformContext?.required(): PlatformContext =
    requireNotNull(this) { "Android needs a Context (an activity) to create a Rendering API ad unit" }

internal actual fun newBannerView(context: PlatformContext?, configId: String, adSize: AdSize): BannerView =
    BannerView(context.required(), configId, adSize)

internal actual fun newInterstitial(context: PlatformContext?, configId: String, adUnitFormats: Set<AdUnitFormat>): InterstitialRenderingAdUnit =
    InterstitialAdUnit(context.required(), configId, adUnitFormats)

internal actual fun newRewarded(context: PlatformContext?, configId: String): RewardedAdUnit =
    RewardedAdUnit(context.required(), configId)
