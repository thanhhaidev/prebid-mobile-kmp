package org.prebid.mobile.api.rendering.listeners

import org.prebid.mobile.Reward
import org.prebid.mobile.api.exceptions.AdException
import org.prebid.mobile.api.rendering.BannerView
import org.prebid.mobile.api.rendering.InterstitialAdUnit
import org.prebid.mobile.api.rendering.RewardedAdUnit

// The listeners of prebid-mobile-android, with its signatures: each event names its ad unit, failures are
// AdExceptions. They sit beside the cross-platform listeners (`org.prebid.mobile.BannerViewListener`...), which have
// no ad unit argument; an ad unit takes either. The arguments are nullable, as Kotlin reads the unannotated Java
// interfaces of the native SDK, so `override fun onAdLoaded(bannerView: BannerView?)` overrides them; the SDK never
// passes null.

/** Events of a [BannerView], on the main thread. */
public interface BannerViewListener {
    public fun onAdLoaded(bannerView: BannerView?)
    public fun onAdDisplayed(bannerView: BannerView?)
    public fun onAdFailed(bannerView: BannerView?, exception: AdException?)
    public fun onAdClicked(bannerView: BannerView?)
    public fun onAdClosed(bannerView: BannerView?)

    /** The bid of the loaded ad expired (its `exp`). A refreshing banner then loads a new ad. */
    public fun onAdExpired(bannerView: BannerView?) {}
}

/** Events of a video in a [BannerView], on the main thread. */
public interface BannerVideoListener {
    public fun onVideoCompleted(bannerView: BannerView?)
    public fun onVideoPaused(bannerView: BannerView?)
    public fun onVideoResumed(bannerView: BannerView?)
    public fun onVideoUnMuted(bannerView: BannerView?)
    public fun onVideoMuted(bannerView: BannerView?)
}

/** Events of an [InterstitialAdUnit], on the main thread. */
public interface InterstitialAdUnitListener {
    public fun onAdLoaded(interstitialAdUnit: InterstitialAdUnit?)
    public fun onAdDisplayed(interstitialAdUnit: InterstitialAdUnit?)
    public fun onAdFailed(interstitialAdUnit: InterstitialAdUnit?, exception: AdException?)
    public fun onAdClicked(interstitialAdUnit: InterstitialAdUnit?)
    public fun onAdClosed(interstitialAdUnit: InterstitialAdUnit?)

    /** The bid of the loaded ad expired before it was shown; it can still be shown, or replaced with `loadAd()`. */
    public fun onAdExpired(interstitialAdUnit: InterstitialAdUnit?) {}
}

/** Events of a [RewardedAdUnit], on the main thread. */
public interface RewardedAdUnitListener {
    public fun onAdLoaded(rewardedAdUnit: RewardedAdUnit?)
    public fun onAdDisplayed(rewardedAdUnit: RewardedAdUnit?)
    public fun onAdFailed(rewardedAdUnit: RewardedAdUnit?, exception: AdException?)
    public fun onAdClicked(rewardedAdUnit: RewardedAdUnit?)
    public fun onAdClosed(rewardedAdUnit: RewardedAdUnit?)

    /** The user earned the reward: the bid's `rwdd.reward`, or null. */
    public fun onUserEarnedReward(rewardedAdUnit: RewardedAdUnit?, reward: Reward?)

    /** The bid of the loaded ad expired before it was shown; it can still be shown, or replaced with `loadAd()`. */
    public fun onAdExpired(rewardedAdUnit: RewardedAdUnit?) {}
}
