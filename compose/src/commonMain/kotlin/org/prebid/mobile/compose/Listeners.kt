package org.prebid.mobile.compose

import org.prebid.mobile.InterstitialAdUnitListener
import org.prebid.mobile.PrebidAdError
import org.prebid.mobile.Reward
import org.prebid.mobile.RewardedAdUnitListener

// The ad units' listeners: each event updates the ad's state, then goes to the app's listener (the one of the latest
// composition).

internal class InterstitialEvents(
    private val ad: PrebidFullScreenAd<*>,
    private val app: () -> InterstitialAdUnitListener?,
) : InterstitialAdUnitListener {
    override fun onAdLoaded() { ad.onLoaded(); app()?.onAdLoaded() }
    override fun onAdDisplayed() { ad.onDisplayed(); app()?.onAdDisplayed() }
    override fun onAdFailed(error: PrebidAdError) { ad.onFailed(error); app()?.onAdFailed(error) }
    override fun onAdClicked() { app()?.onAdClicked() }
    override fun onAdClosed() { ad.onClosed(); app()?.onAdClosed() }
}

internal class RewardedEvents(
    private val ad: PrebidFullScreenAd<*>,
    private val app: () -> RewardedAdUnitListener?,
) : RewardedAdUnitListener {
    override fun onAdLoaded() { ad.onLoaded(); app()?.onAdLoaded() }
    override fun onAdDisplayed() { ad.onDisplayed(); app()?.onAdDisplayed() }
    override fun onAdFailed(error: PrebidAdError) { ad.onFailed(error); app()?.onAdFailed(error) }
    override fun onAdClicked() { app()?.onAdClicked() }
    override fun onAdClosed() { ad.onClosed(); app()?.onAdClosed() }
    override fun onUserEarnedReward(reward: Reward?) { ad.onRewarded(reward); app()?.onUserEarnedReward(reward) }
}
