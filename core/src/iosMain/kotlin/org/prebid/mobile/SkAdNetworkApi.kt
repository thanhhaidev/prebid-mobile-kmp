package org.prebid.mobile

import org.prebid.mobile.api.original.PrebidAdUnit
import platform.UIKit.UIView

// SKAdNetwork and SKOverlay for ads the primary ad server (GAM) renders, with the names of the iOS SDK.
// The bid's SKAdNetwork data (`bid.ext.skadn`) comes when the app's Info.plist lists SKAdNetwork ids and
// `Targeting.shared.sourceapp` is set. The view-through `SKAdImpression` starts with the impression the
// impression tracker (`activatePrebidImpressionTracker`) reports.

/**
 * Opens the App Store product page, with the bid's click attribution, when the user taps the Prebid creative in
 * [adView] (the GAM banner view). Call it once the ad server's ad is received. Not for video.
 */
public fun BannerAdUnit.activatePrebidSKAdNetworkStoreKitAdsFlow(adView: UIView) {
    startStoreKitAdsFlow { startProductPage(adView) }
}

/** Same for the next interstitial the app presents: call it before presenting it. Not for video. */
public fun InterstitialAdUnit.activatePrebidSKAdNetworkStoreKitAdsFlow() {
    startStoreKitAdsFlow { startProductPageOnNextScreen() }
}

/** Asks for bids that can show the App Store overlay of the advertised app (`imp.ext.skadn.skoverlay`). */
public var InterstitialAdUnit.supportSKOverlay: Boolean
    get() = config.supportSKOverlay
    set(value) { config.supportSKOverlay = value }

/** Shows the bid's `SKOverlay` over the next interstitial the app presents, if the bid has one. */
public fun InterstitialAdUnit.activateSKOverlayIfAvailable() {
    storeKitFlow.showOverlayOnNextScreen()
}

public fun InterstitialAdUnit.dismissSKOverlayIfAvailable() {
    storeKitFlow.dismissOverlay()
}

/** See [InterstitialAdUnit.supportSKOverlay]. */
public var RewardedVideoAdUnit.supportSKOverlay: Boolean
    get() = config.supportSKOverlay
    set(value) { config.supportSKOverlay = value }

public fun RewardedVideoAdUnit.activateSKOverlayIfAvailable() {
    storeKitFlow.showOverlayOnNextScreen()
}

public fun RewardedVideoAdUnit.dismissSKOverlayIfAvailable() {
    storeKitFlow.dismissOverlay()
}

/** See [BannerAdUnit.activatePrebidSKAdNetworkStoreKitAdsFlow]. */
public fun PrebidAdUnit.activatePrebidBannerSKAdNetworkStoreKitAdsFlow(adView: UIView) {
    storeKitFlow.startProductPage(adView)
}

/** See [InterstitialAdUnit.activatePrebidSKAdNetworkStoreKitAdsFlow]. */
public fun PrebidAdUnit.activatePrebidInterstitialSKAdNetworkStoreKitAdsFlow() {
    storeKitFlow.startProductPageOnNextScreen()
}

/** Needs [org.prebid.mobile.api.original.PrebidRequest.supportSKOverlayForInterstitial]. */
public fun PrebidAdUnit.activateSKOverlayIfAvailable() {
    storeKitFlow.showOverlayOnNextScreen()
}

public fun PrebidAdUnit.dismissSKOverlayIfAvailable() {
    storeKitFlow.dismissOverlay()
}
