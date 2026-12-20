package org.prebid.mobile.api.rendering

import org.prebid.mobile.AdSize
import org.prebid.mobile.AdUnitFormat
import org.prebid.mobile.PlatformContext

internal actual fun newBannerView(context: PlatformContext?, configId: String, adSize: AdSize): BannerView =
    BannerView(configId, adSize)

internal actual fun newInterstitial(context: PlatformContext?, configId: String, adUnitFormats: Set<AdUnitFormat>): InterstitialRenderingAdUnit =
    InterstitialRenderingAdUnit(configId, adUnitFormats)

internal actual fun newRewarded(context: PlatformContext?, configId: String): RewardedAdUnit =
    RewardedAdUnit(configId)
