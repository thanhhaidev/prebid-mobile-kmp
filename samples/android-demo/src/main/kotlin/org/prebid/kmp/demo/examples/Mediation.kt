package org.prebid.kmp.demo.examples

import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
import com.applovin.mediation.MaxAd
import com.applovin.mediation.MaxAdViewAdListener
import com.applovin.mediation.MaxError
import com.applovin.mediation.MaxReward
import com.applovin.mediation.MaxRewardedAdListener
import com.applovin.mediation.adapters.prebid.utils.MaxMediationBannerUtils
import com.applovin.mediation.adapters.prebid.utils.MaxMediationInterstitialUtils
import com.applovin.mediation.adapters.prebid.utils.MaxMediationRewardedUtils
import com.applovin.mediation.ads.MaxAdView
import com.applovin.mediation.ads.MaxInterstitialAd
import com.applovin.mediation.ads.MaxRewardedAd
import com.applovin.mediation.MaxAdFormat
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import org.prebid.kmp.demo.AdExample
import org.prebid.kmp.demo.EventKind
import org.prebid.kmp.demo.ExampleHost
import org.prebid.kmp.demo.dp
import org.prebid.mobile.AdSize
import org.prebid.mobile.AdUnitFormat
import org.prebid.mobile.MediationBannerAdUnit
import org.prebid.mobile.MediationInterstitialAdUnit
import org.prebid.mobile.MediationRewardedAdUnit
import org.prebid.mobile.admob.AdMobMediationBannerUtils
import org.prebid.mobile.admob.AdMobMediationInterstitialUtils
import org.prebid.mobile.admob.AdMobMediationRewardedUtils
import org.prebid.mobile.admob.PrebidBannerAdapter
import org.prebid.mobile.admob.PrebidInterstitialAdapter
import org.prebid.mobile.admob.PrebidRewardedAdapter

// Mediation: Prebid fetches the bid first, then the mediation SDK runs its waterfall and calls the Prebid adapter
// when the Prebid line item's price wins; the adapter renders the bid with the KMP SDK.

private fun ExampleHost.adapter(name: String?) = log("Loaded by ${name ?: "?"}", EventKind.SUCCESS)

class AdMobBanner(private val adUnitId: String, private val configId: String, private val size: AdSize) : AdExample() {
    private var adUnit: MediationBannerAdUnit? = null
    private var adView: AdView? = null

    override fun load(host: ExampleHost) {
        destroy()
        val view = AdView(host.activity).apply {
            setAdSize(size.gma())
            adUnitId = this@AdMobBanner.adUnitId
        }
        view.adListener = object : AdListener() {
            override fun onAdLoaded() = host.adapter("AdMob: ${view.responseInfo?.mediationAdapterClassName}")
            override fun onAdFailedToLoad(error: LoadAdError) = host.log("AdMob: failed (${error.code}) ${error.message}", EventKind.ERROR)
            override fun onAdImpression() = host.log("AdMob: impression")
            override fun onAdClicked() = host.log("AdMob: clicked")
        }
        adView = view
        host.container.addView(view, centered())
        val extras = Bundle()
        val request = AdRequest.Builder().addNetworkExtrasBundle(PrebidBannerAdapter::class.java, extras).build()
        adUnit = MediationBannerAdUnit(configId, size, AdMobMediationBannerUtils(extras, view)).apply {
            refreshIntervalSeconds = host.refreshSeconds
            fetchDemand { result ->
                host.logResult(result.toResultCode())
                view.loadAd(request)
            }
        }
    }

    override fun destroy() {
        adUnit?.destroy()
        adView?.destroy()
        adUnit = null
        adView = null
    }
}

class AdMobInterstitial(private val adUnitId: String, private val configId: String, private val formats: Set<AdUnitFormat>) : AdExample() {
    override val isFullScreen = true
    private var adUnit: MediationInterstitialAdUnit? = null
    private var ad: InterstitialAd? = null

    override fun load(host: ExampleHost) {
        destroy()
        val extras = Bundle()
        val request = AdRequest.Builder().addNetworkExtrasBundle(PrebidInterstitialAdapter::class.java, extras).build()
        adUnit = MediationInterstitialAdUnit(configId, formats, AdMobMediationInterstitialUtils(extras)).apply {
            fetchDemand { result ->
                host.logResult(result.toResultCode())
                InterstitialAd.load(host.activity, adUnitId, request, object : InterstitialAdLoadCallback() {
                    override fun onAdLoaded(loaded: InterstitialAd) {
                        host.adapter("AdMob: ${loaded.responseInfo.mediationAdapterClassName}")
                        loaded.fullScreenContentCallback = gamFullScreenCallback(host, "AdMob")
                        ad = loaded
                        host.setReady(true)
                    }
                    override fun onAdFailedToLoad(error: LoadAdError) = host.log("AdMob: failed (${error.code}) ${error.message}", EventKind.ERROR)
                })
            }
        }
    }

    override fun show(host: ExampleHost) {
        ad?.show(host.activity)
        ad = null
    }

    override fun destroy() {
        adUnit?.destroy()
        adUnit = null
        ad = null
    }
}

class AdMobRewarded(private val adUnitId: String, private val configId: String) : AdExample() {
    override val isFullScreen = true
    private var adUnit: MediationRewardedAdUnit? = null
    private var ad: RewardedAd? = null

    override fun load(host: ExampleHost) {
        destroy()
        val extras = Bundle()
        val request = AdRequest.Builder().addNetworkExtrasBundle(PrebidRewardedAdapter::class.java, extras).build()
        adUnit = MediationRewardedAdUnit(configId, AdMobMediationRewardedUtils(extras)).apply {
            fetchDemand { result ->
                host.logResult(result.toResultCode())
                RewardedAd.load(host.activity, adUnitId, request, object : RewardedAdLoadCallback() {
                    override fun onAdLoaded(loaded: RewardedAd) {
                        host.adapter("AdMob: ${loaded.responseInfo.mediationAdapterClassName}")
                        loaded.fullScreenContentCallback = gamFullScreenCallback(host, "AdMob")
                        ad = loaded
                        host.setReady(true)
                    }
                    override fun onAdFailedToLoad(error: LoadAdError) = host.log("AdMob: failed (${error.code}) ${error.message}", EventKind.ERROR)
                })
            }
        }
    }

    override fun show(host: ExampleHost) {
        ad?.show(host.activity) { reward -> host.log("AdMob: reward ${reward.type} ${reward.amount}", EventKind.SUCCESS) }
        ad = null
    }

    override fun destroy() {
        adUnit?.destroy()
        adUnit = null
        ad = null
    }
}

/** MAX's callbacks, logged. */
private open class MaxEvents(private val host: ExampleHost) : MaxAdViewAdListener, MaxRewardedAdListener {
    override fun onAdLoaded(ad: MaxAd) {
        host.adapter("MAX: ${ad.networkName}")
        host.setReady(true)
    }
    override fun onAdLoadFailed(adUnitId: String, error: MaxError) = host.log("MAX: failed (${error.code}) ${error.message}", EventKind.ERROR)
    override fun onAdDisplayed(ad: MaxAd) = host.log("MAX: displayed", EventKind.SUCCESS)
    override fun onAdHidden(ad: MaxAd) {
        host.log("MAX: hidden")
        host.setReady(false)
    }
    override fun onAdClicked(ad: MaxAd) = host.log("MAX: clicked")
    override fun onAdDisplayFailed(ad: MaxAd, error: MaxError) = host.log("MAX: display failed ${error.message}", EventKind.ERROR)
    override fun onAdExpanded(ad: MaxAd) = host.log("MAX: expanded")
    override fun onAdCollapsed(ad: MaxAd) = host.log("MAX: collapsed")
    override fun onUserRewarded(ad: MaxAd, reward: MaxReward) = host.log("MAX: reward ${reward.label} ${reward.amount}", EventKind.SUCCESS)
}

class MaxBanner(private val adUnitId: String, private val configId: String, private val size: AdSize) : AdExample() {
    private var adUnit: MediationBannerAdUnit? = null
    private var adView: MaxAdView? = null

    override fun load(host: ExampleHost) {
        destroy()
        val format = if (size.height >= 250) MaxAdFormat.MREC else MaxAdFormat.BANNER
        val view = MaxAdView(adUnitId, format, host.activity).apply { setListener(MaxEvents(host)) }
        adView = view
        host.container.addView(view, FrameLayout.LayoutParams(host.activity.dp(size.width), host.activity.dp(size.height), Gravity.CENTER))
        adUnit = MediationBannerAdUnit(configId, size, MaxMediationBannerUtils(view)).apply {
            refreshIntervalSeconds = host.refreshSeconds
            fetchDemand { result ->
                host.logResult(result.toResultCode())
                view.loadAd()
            }
        }
    }

    override fun destroy() {
        adUnit?.destroy()
        adView?.destroy()
        adUnit = null
        adView = null
    }
}

class MaxInterstitial(private val adUnitId: String, private val configId: String) : AdExample() {
    override val isFullScreen = true
    private var adUnit: MediationInterstitialAdUnit? = null
    private var ad: MaxInterstitialAd? = null

    override fun load(host: ExampleHost) {
        destroy()
        val interstitial = MaxInterstitialAd(adUnitId, host.activity).apply { setListener(MaxEvents(host)) }
        ad = interstitial
        adUnit = MediationInterstitialAdUnit(configId, setOf(AdUnitFormat.BANNER), MaxMediationInterstitialUtils(interstitial)).apply {
            fetchDemand { result ->
                host.logResult(result.toResultCode())
                interstitial.loadAd()
            }
        }
    }

    override fun show(host: ExampleHost) {
        ad?.takeIf { it.isReady }?.showAd(host.activity) ?: host.log("Not ready", EventKind.ERROR)
    }

    override fun destroy() {
        adUnit?.destroy()
        ad?.destroy()
        adUnit = null
        ad = null
    }
}

class MaxRewarded(private val adUnitId: String, private val configId: String) : AdExample() {
    override val isFullScreen = true
    private var adUnit: MediationRewardedAdUnit? = null
    private var ad: MaxRewardedAd? = null

    override fun load(host: ExampleHost) {
        destroy()
        val rewarded = MaxRewardedAd.getInstance(adUnitId, host.activity).apply { setListener(MaxEvents(host)) }
        ad = rewarded
        adUnit = MediationRewardedAdUnit(configId, MaxMediationRewardedUtils(rewarded)).apply {
            fetchDemand { result ->
                host.logResult(result.toResultCode())
                rewarded.loadAd()
            }
        }
    }

    override fun show(host: ExampleHost) {
        ad?.takeIf { it.isReady }?.showAd(host.activity) ?: host.log("Not ready", EventKind.ERROR)
    }

    override fun destroy() {
        adUnit?.destroy()
        adUnit = null
        ad = null // MaxRewardedAd instances are shared by ad unit id; MAX keeps them.
    }
}
