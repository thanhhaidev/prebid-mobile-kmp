package com.applovin.mediation.adapters.prebid.utils

import com.applovin.mediation.adapters.PrebidMaxMediationAdapter
import com.applovin.mediation.ads.MaxAdView
import com.applovin.mediation.ads.MaxInterstitialAd
import com.applovin.mediation.ads.MaxRewardedAd
import org.prebid.mobile.PrebidMediation
import org.prebid.mobile.PrebidMediationDelegate
import java.lang.ref.WeakReference

/** The [PrebidMediationDelegate] of a `MediationBannerAdUnit` for a MAX `MaxAdView`. */
public class MaxMediationBannerUtils(adView: MaxAdView?) : PrebidMediationDelegate {
    private val adView = WeakReference(adView)

    override fun setResponseToLocalExtras(responseId: String, keywords: Map<String, String>) {
        adView.get()?.setLocalExtraParameter(PrebidMaxMediationAdapter.EXTRA_RESPONSE_ID, responseId)
    }

    override fun handleKeywordsUpdate(keywords: Map<String, String>) {}

    /** The native SDK checks visibility but refreshes anyway; here a banner off screen waits. */
    override fun canPerformRefresh(): Boolean = adView.get()?.let(PrebidMediation::isOnScreen) ?: false
}

/** The [PrebidMediationDelegate] of a `MediationInterstitialAdUnit` for a `MaxInterstitialAd`. */
public class MaxMediationInterstitialUtils(interstitialAd: MaxInterstitialAd?) : PrebidMediationDelegate {
    private val ad = WeakReference(interstitialAd)

    override fun setResponseToLocalExtras(responseId: String, keywords: Map<String, String>) {
        ad.get()?.setLocalExtraParameter(PrebidMaxMediationAdapter.EXTRA_RESPONSE_ID, responseId)
    }

    override fun handleKeywordsUpdate(keywords: Map<String, String>) {}
    override fun canPerformRefresh(): Boolean = false
}

/** The [PrebidMediationDelegate] of a `MediationRewardedAdUnit` for a `MaxRewardedAd`. */
public class MaxMediationRewardedUtils(rewardedAd: MaxRewardedAd?) : PrebidMediationDelegate {
    private val ad = WeakReference(rewardedAd)

    override fun setResponseToLocalExtras(responseId: String, keywords: Map<String, String>) {
        ad.get()?.setLocalExtraParameter(PrebidMaxMediationAdapter.EXTRA_RESPONSE_ID, responseId)
    }

    override fun handleKeywordsUpdate(keywords: Map<String, String>) {}
    override fun canPerformRefresh(): Boolean = false
}
