package org.prebid.mobile

import org.prebid.mobile.internal.platformIsIos
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The Rendering API from shared code: this file compiles against both platforms' classes. It runs on iOS only, since
 * an Android View needs the Android runtime.
 */
class SharedRenderingApiTest {
    /** What a KMP app's shared code does with a banner. */
    private fun configure(banner: BannerView, listener: BannerViewListener): PlatformView {
        banner.listener = listener
        banner.refreshIntervalSeconds = 60
        banner.adUnitFormats = setOf(AdUnitFormat.BANNER, AdUnitFormat.VIDEO)
        banner.videoParameters = VideoParameters(listOf("video/mp4"))
        banner.isMuted = true
        banner.adPosition = AdPosition.HEADER
        banner.gpid = "/1111/home"
        return banner.adView
    }

    private fun configure(interstitial: InterstitialRenderingAdUnit) {
        interstitial.skipDelay = 5
        interstitial.isAutoCloseOnCompletionEnabled = true
        interstitial.closeButtonArea = 0.2
        interstitial.closeButtonPosition = Position.TOP_LEFT
        interstitial.maxVideoDuration = 30
    }

    private fun configure(rewarded: RewardedAdUnit, listener: RewardedAdUnitListener) {
        rewarded.listener = listener
        rewarded.isVideoProgressIndicatorVisible = true
        rewarded.skipButtonPosition = Position.TOP_LEFT
    }

    @Test
    fun adUnitsFromSharedCode() {
        if (!platformIsIos) return
        val events = object : BannerViewListener {
            override fun onAdLoaded() {}
            override fun onAdDisplayed() {}
            override fun onAdFailed(error: PrebidAdError) {}
            override fun onAdClicked() {}
            override fun onAdClosed() {}
        }
        val banner = RenderingAds.banner(null, "banner-config", AdSize(320, 50))
        val view = configure(banner, events)
        assertSame(events, banner.listener)
        assertEquals(60, banner.refreshIntervalSeconds)
        assertEquals(setOf(AdUnitFormat.BANNER, AdUnitFormat.VIDEO), banner.adUnitFormats)
        assertTrue(banner.isMuted)
        assertEquals(AdPosition.HEADER, banner.adPosition)
        assertNull(banner.bidResponse)
        assertSame(view, banner.adView)
        banner.destroy()

        val interstitial = RenderingAds.interstitial(null, "interstitial-config", setOf(AdUnitFormat.VIDEO))
        configure(interstitial)
        // An interstitial always asks for display too, as in the native SDKs.
        assertTrue(AdUnitFormat.VIDEO in interstitial.adUnitFormats)
        assertEquals(5, interstitial.skipDelay)
        assertTrue(interstitial.isAutoCloseOnCompletionEnabled)
        assertEquals(Position.TOP_LEFT, interstitial.closeButtonPosition)
        assertFalse(interstitial.isLoaded)
        interstitial.destroy()

        val rewarded = RenderingAds.rewarded(null, "rewarded-config")
        configure(rewarded, object : RewardedAdUnitListener {
            override fun onAdLoaded() {}
            override fun onAdDisplayed() {}
            override fun onAdFailed(error: PrebidAdError) {}
            override fun onAdClicked() {}
            override fun onAdClosed() {}
            override fun onUserEarnedReward(reward: Reward?) {}
        })
        assertTrue(rewarded.isVideoProgressIndicatorVisible)
        assertFalse(rewarded.isLoaded)
        rewarded.destroy()
    }
}
