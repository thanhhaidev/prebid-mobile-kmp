package org.prebid.mobile.api.rendering

import org.prebid.mobile.AdPosition
import org.prebid.mobile.AdSize
import org.prebid.mobile.AdUnitFormat
import org.prebid.mobile.BannerVideoListener
import org.prebid.mobile.BannerViewListener
import org.prebid.mobile.BidResponse
import org.prebid.mobile.InterstitialAdUnitListener
import org.prebid.mobile.PlatformContext
import org.prebid.mobile.PlatformView
import org.prebid.mobile.Position
import org.prebid.mobile.RewardedAdUnitListener
import org.prebid.mobile.VideoParameters

// The Rendering API, usable from shared Kotlin (a KMP or Compose Multiplatform app). Each platform's class is the
// actual: Android's BannerView is a View, iOS's has a UIView (`view`); both have `adView`. The members here are the
// ones both platforms have; each class has more of its own (Android setters, iOS `supportSKOverlay`...). Create them
// with [RenderingAds] from shared code, or with each platform's constructors.

/** A banner: HTML, MRAID or video, with its own refresh. Show [adView] in the app's layout, then call [loadAd]. */
public expect class BannerView {
    /** The view to add to the app's layout: the banner itself on Android, its `view` on iOS. */
    public val adView: PlatformView
    public var listener: BannerViewListener?
    public var videoListener: BannerVideoListener?
    public var isMuted: Boolean
    public var isSoundButtonVisible: Boolean

    /** Seconds between refreshes, 30 to 120; 0 turns refresh off. */
    public var refreshIntervalSeconds: Int
    public var adUnitFormats: Set<AdUnitFormat>
    public var videoParameters: VideoParameters?
    public var adPosition: AdPosition
    public var gpid: String?
    public var pbAdSlot: String?
    public var impOrtbConfig: String?
    public var globalOrtbConfig: String?
    public val bidResponse: BidResponse?
    public val creativeSize: AdSize?
    public fun loadAd()
    public fun stopRefresh()
    public fun destroy()
}

/**
 * An interstitial: HTML, MRAID or video, full screen. Android's class is `InterstitialAdUnit` (in this package);
 * this name works on both platforms.
 */
@kotlin.native.ObjCName("InterstitialRenderingAdUnit", exact = true)
public expect class InterstitialRenderingAdUnit {
    public var listener: InterstitialAdUnitListener?
    public var adUnitFormats: Set<AdUnitFormat>
    public var skipDelay: Int
    public var isMuted: Boolean
    public var isSoundButtonVisible: Boolean
    public var isAutoCloseOnCompletionEnabled: Boolean
    public var isVideoProgressIndicatorVisible: Boolean
    public var closeButtonArea: Double
    public var closeButtonPosition: Position
    public var skipButtonArea: Double
    public var skipButtonPosition: Position
    public var maxVideoDuration: Int
    public var videoParameters: VideoParameters?
    public var minSizePercentage: AdSize?
    public var pbAdSlot: String?
    public var impOrtbConfig: String?
    public var globalOrtbConfig: String?
    public val isLoaded: Boolean
    public val bidResponse: BidResponse?
    public fun loadAd()

    /** Shows the loaded ad: over the current activity on Android, from the top view controller on iOS. */
    public fun show()
    public fun destroy()
}

/** A rewarded ad: HTML, MRAID or video, full screen, with the reward rules of its bid. */
@kotlin.native.ObjCName("RewardedAdUnit", exact = true)
public expect class RewardedAdUnit {
    public var listener: RewardedAdUnitListener?
    public var skipDelay: Int
    public var isMuted: Boolean
    public var isSoundButtonVisible: Boolean
    public var isVideoProgressIndicatorVisible: Boolean
    public var closeButtonArea: Double
    public var closeButtonPosition: Position
    public var skipButtonArea: Double
    public var skipButtonPosition: Position
    public var maxVideoDuration: Int
    public var videoParameters: VideoParameters?
    public var pbAdSlot: String?
    public var impOrtbConfig: String?
    public var globalOrtbConfig: String?
    public val isLoaded: Boolean
    public val bidResponse: BidResponse?
    public fun loadAd()

    /** Shows the loaded ad: over the current activity on Android, from the top view controller on iOS. */
    public fun show()
    public fun destroy()
}

/**
 * Creates the Rendering API's ad units from shared Kotlin. [context] is an Android `Context` (an activity, for MRAID
 * expand and the full-screen screens); on iOS it is not used: pass null.
 */
public object RenderingAds {
    public fun banner(context: PlatformContext?, configId: String, adSize: AdSize): BannerView =
        newBannerView(context, configId, adSize)

    public fun interstitial(
        context: PlatformContext?,
        configId: String,
        adUnitFormats: Set<AdUnitFormat> = setOf(AdUnitFormat.BANNER, AdUnitFormat.VIDEO),
    ): InterstitialRenderingAdUnit = newInterstitial(context, configId, adUnitFormats)

    public fun rewarded(context: PlatformContext?, configId: String): RewardedAdUnit = newRewarded(context, configId)
}

internal expect fun newBannerView(context: PlatformContext?, configId: String, adSize: AdSize): BannerView
internal expect fun newInterstitial(context: PlatformContext?, configId: String, adUnitFormats: Set<AdUnitFormat>): InterstitialRenderingAdUnit
internal expect fun newRewarded(context: PlatformContext?, configId: String): RewardedAdUnit
