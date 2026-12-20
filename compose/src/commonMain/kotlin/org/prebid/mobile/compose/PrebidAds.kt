package org.prebid.mobile.compose

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.prebid.mobile.AdSize
import org.prebid.mobile.AdUnitFormat
import org.prebid.mobile.BannerView
import org.prebid.mobile.BannerViewListener
import org.prebid.mobile.InterstitialAdUnitListener
import org.prebid.mobile.InterstitialRenderingAdUnit
import org.prebid.mobile.PlatformContext
import org.prebid.mobile.PlatformView
import org.prebid.mobile.PrebidAdError
import org.prebid.mobile.RenderingAds
import org.prebid.mobile.RewardedAdUnit
import org.prebid.mobile.RewardedAdUnitListener

/**
 * A Prebid banner ([BannerView]): it loads when it enters the composition and is destroyed when it leaves. It takes
 * [adSize], then the size of the creative that won. [configure] runs once, when the banner is made (refresh interval,
 * video parameters, ORTB config...); a new [configId] or [adSize] makes a new banner. [listener] gets its events.
 */
@Composable
public fun PrebidBanner(
    configId: String,
    adSize: AdSize,
    modifier: Modifier = Modifier,
    listener: BannerViewListener? = null,
    configure: BannerView.() -> Unit = {},
) {
    val context = platformContext()
    val currentListener by rememberUpdatedState(listener)
    var size by remember(configId, adSize) { mutableStateOf(adSize) }
    val banner = remember(context, configId, adSize) { RenderingAds.banner(context, configId, adSize).apply(configure) }
    DisposableEffect(banner) {
        banner.listener = object : BannerViewListener {
            override fun onAdLoaded() {
                banner.creativeSize?.let { size = it }
                currentListener?.onAdLoaded()
            }
            override fun onAdDisplayed() { currentListener?.onAdDisplayed() }
            override fun onAdFailed(error: PrebidAdError) { currentListener?.onAdFailed(error) }
            override fun onAdClicked() { currentListener?.onAdClicked() }
            override fun onAdClosed() { currentListener?.onAdClosed() }
        }
        banner.loadAd()
        onDispose { banner.destroy() }
    }
    PlatformAdView(banner.adView, modifier.size(size.width.dp, size.height.dp))
}

/**
 * An interstitial ([InterstitialRenderingAdUnit]) with Compose state, destroyed when it leaves the composition. Call
 * [PrebidFullScreenAd.load], then [PrebidFullScreenAd.show] once [PrebidFullScreenAd.isLoaded]. [configure] runs
 * once, when the ad unit is made.
 */
@Composable
public fun rememberPrebidInterstitial(
    configId: String,
    adUnitFormats: Set<AdUnitFormat> = setOf(AdUnitFormat.BANNER, AdUnitFormat.VIDEO),
    listener: InterstitialAdUnitListener? = null,
    configure: InterstitialRenderingAdUnit.() -> Unit = {},
): PrebidFullScreenAd<InterstitialRenderingAdUnit> {
    val context = platformContext()
    val currentListener by rememberUpdatedState(listener)
    val ad = remember(context, configId, adUnitFormats) {
        val unit = RenderingAds.interstitial(context, configId, adUnitFormats).apply(configure)
        PrebidFullScreenAd(unit, unit::loadAd, unit::show).also { ad ->
            unit.listener = InterstitialEvents(ad) { currentListener }
        }
    }
    DisposableEffect(ad) { onDispose { ad.adUnit.destroy() } }
    return ad
}

/**
 * A rewarded ad ([RewardedAdUnit]) with Compose state, destroyed when it leaves the composition.
 * [PrebidFullScreenAd.isRewarded] and [PrebidFullScreenAd.reward] say when the user earned the reward.
 */
@Composable
public fun rememberPrebidRewarded(
    configId: String,
    listener: RewardedAdUnitListener? = null,
    configure: RewardedAdUnit.() -> Unit = {},
): PrebidFullScreenAd<RewardedAdUnit> {
    val context = platformContext()
    val currentListener by rememberUpdatedState(listener)
    val ad = remember(context, configId) {
        val unit = RenderingAds.rewarded(context, configId).apply(configure)
        PrebidFullScreenAd(unit, unit::loadAd, unit::show).also { ad ->
            unit.listener = RewardedEvents(ad) { currentListener }
        }
    }
    DisposableEffect(ad) { onDispose { ad.adUnit.destroy() } }
    return ad
}

/** The Android `Context` of the composition (an activity); null on iOS. */
@Composable
internal expect fun platformContext(): PlatformContext?

/** Shows a platform view (an Android View, a UIView) in the composition. */
@Composable
internal expect fun PlatformAdView(view: PlatformView, modifier: Modifier)
