package org.prebid.kmp.demo.examples

import android.view.Gravity
import android.widget.FrameLayout
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdLoader
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.admanager.AdManagerAdRequest
import com.google.android.gms.ads.admanager.AdManagerAdView
import com.google.android.gms.ads.admanager.AdManagerInterstitialAd
import com.google.android.gms.ads.admanager.AdManagerInterstitialAdLoadCallback
import com.google.android.gms.ads.nativead.NativeCustomFormatAd
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import org.prebid.kmp.demo.AdExample
import org.prebid.kmp.demo.EventKind
import org.prebid.kmp.demo.ExampleHost
import org.prebid.mobile.AdSize
import org.prebid.mobile.AdUnitFormat
import org.prebid.mobile.BannerAdUnit
import org.prebid.mobile.BannerParameters
import org.prebid.mobile.BidInfo
import org.prebid.mobile.InterstitialAdUnit
import org.prebid.mobile.NativeAdUnit
import org.prebid.mobile.NativeDataAsset
import org.prebid.mobile.NativeEventTracker
import org.prebid.mobile.NativeImageAsset
import org.prebid.mobile.NativeParameters
import org.prebid.mobile.NativeTitleAsset
import org.prebid.mobile.PrebidAdUnit
import org.prebid.mobile.PrebidMobile
import org.prebid.mobile.PrebidNativeAd
import org.prebid.mobile.PrebidRequest
import org.prebid.mobile.ResultCode
import org.prebid.mobile.RewardedVideoAdUnit
import org.prebid.mobile.Signals
import org.prebid.mobile.VideoParameters
import com.google.android.gms.ads.AdSize as GmaSize

// GAM with the original API: Prebid puts its keywords into the GAM request, GAM picks the line item and renders the
// Prebid Universal Creative (or its own ad).

internal fun AdSize.gma() = GmaSize(width, height)

internal fun centered() = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER)

internal fun ExampleHost.logResult(code: ResultCode) =
    log("Prebid fetchDemand: $code", if (code == ResultCode.SUCCESS) EventKind.SUCCESS else EventKind.ERROR)

internal fun ExampleHost.logResult(info: BidInfo) {
    logResult(info.resultCode)
    info.targetingKeywords?.get("hb_pb")?.let { log("Prebid bid: hb_pb=$it, hb_bidder=${info.targetingKeywords?.get("hb_bidder")}") }
}

/** GAM's banner callbacks. */
internal fun gamBannerListener(host: ExampleHost, view: () -> AdManagerAdView?) = object : AdListener() {
    override fun onAdLoaded() = host.log("GAM: loaded ${view()?.adSize ?: ""}", EventKind.SUCCESS)
    override fun onAdFailedToLoad(error: LoadAdError) = host.log("GAM: failed (${error.code}) ${error.message}", EventKind.ERROR)
    override fun onAdImpression() = host.log("GAM: impression")
    override fun onAdClicked() = host.log("GAM: clicked")
}

internal fun gamFullScreenCallback(host: ExampleHost, name: String = "GAM") = object : FullScreenContentCallback() {
    override fun onAdShowedFullScreenContent() = host.log("$name: displayed", EventKind.SUCCESS)
    override fun onAdImpression() = host.log("$name: impression")
    override fun onAdClicked() = host.log("$name: clicked")
    override fun onAdDismissedFullScreenContent() {
        host.log("$name: dismissed")
        host.setReady(false)
    }
    override fun onAdFailedToShowFullScreenContent(error: AdError) = host.log("$name: failed to show ${error.message}", EventKind.ERROR)
}

internal fun bannerParameters() = BannerParameters().apply { api = listOf(Signals.Api.MRAID_3, Signals.Api.OMID_1) }

internal fun videoParameters(placement: Signals.Placement) = VideoParameters(listOf("video/x-flv", "video/mp4")).apply {
    protocols = listOf(Signals.Protocols.VAST_2_0, Signals.Protocols.VAST_3_0, Signals.Protocols.VAST_4_0)
    playbackMethod = listOf(Signals.PlaybackMethod.AutoPlaySoundOff)
    api = listOf(Signals.Api.VPAID_1, Signals.Api.VPAID_2)
    this.placement = placement
}

/** The native request of Prebid's demo apps: title, icon, main image, sponsor, description and call to action. */
internal fun NativeParameters.demoAssets(): NativeParameters = apply {
    contextType = NativeParameters.ContextType.SOCIAL_CENTRIC
    placementType = NativeParameters.PlacementType.CONTENT_FEED
    contextSubtype = NativeParameters.ContextSubtype.GENERAL_SOCIAL
    addAsset(NativeTitleAsset(90, required = true))
    addAsset(NativeImageAsset(20, 20, required = true).apply { imageType = NativeImageAsset.ImageType.ICON })
    addAsset(NativeImageAsset(200, 200, required = true).apply { imageType = NativeImageAsset.ImageType.MAIN })
    addAsset(NativeDataAsset(NativeDataAsset.DataType.SPONSORED, required = true))
    addAsset(NativeDataAsset(NativeDataAsset.DataType.DESCRIPTION, required = true))
    addAsset(NativeDataAsset(NativeDataAsset.DataType.CTA_TEXT, required = true))
    addEventTracker(NativeEventTracker(NativeEventTracker.EventType.IMPRESSION,
        listOf(NativeEventTracker.TrackingMethod.IMAGE, NativeEventTracker.TrackingMethod.JS)))
}

class OriginalBanner(
    private val adUnitId: String,
    private val configId: String,
    private val sizes: List<AdSize>,
    private val formats: Set<AdUnitFormat> = setOf(AdUnitFormat.BANNER),
    private val filterUncachedBids: Boolean = false,
) : AdExample() {
    private var adUnit: BannerAdUnit? = null
    private var adView: AdManagerAdView? = null

    override fun load(host: ExampleHost) {
        destroy()
        PrebidMobile.filterOutUncachedBids = filterUncachedBids
        val view = AdManagerAdView(host.activity).apply {
            adUnitId = this@OriginalBanner.adUnitId
            setAdSizes(*sizes.map { it.gma() }.toTypedArray())
        }
        view.adListener = gamBannerListener(host) { adView }
        adView = view
        host.container.addView(view, centered())
        val request = AdManagerAdRequest.Builder().build()
        adUnit = BannerAdUnit(configId, sizes[0].width, sizes[0].height, formats).apply {
            sizes.drop(1).forEach { addAdditionalSize(it.width, it.height) }
            if (AdUnitFormat.VIDEO in formats) videoParameters = videoParameters(Signals.Placement.InBanner)
            else bannerParameters = bannerParameters()
            impOrtbConfig = """{"bidfloor": 0.01}"""
            autoRefreshInterval = host.refreshSeconds
            activatePrebidImpressionTracker(view)
            fetchDemand(request) { code ->
                host.logResult(code)
                view.loadAd(request)
            }
        }
    }

    override fun destroy() {
        adUnit?.destroy()
        adView?.destroy()
        adUnit = null
        adView = null
        if (filterUncachedBids) PrebidMobile.filterOutUncachedBids = false
    }
}

/** One `PrebidAdUnit` for banner, video and (optionally) native: the server picks the format. */
class OriginalMultiformatBanner(
    private val adUnitId: String,
    private val configIds: List<String>,
    private val native: Boolean,
) : AdExample() {
    private var adUnit: PrebidAdUnit? = null
    private var adView: AdManagerAdView? = null

    override fun load(host: ExampleHost) {
        destroy()
        val view = AdManagerAdView(host.activity).apply {
            adUnitId = this@OriginalMultiformatBanner.adUnitId
            if (native) setAdSizes(GmaSize(300, 250), GmaSize.FLUID) else setAdSizes(GmaSize(300, 250))
        }
        view.adListener = gamBannerListener(host) { adView }
        adView = view
        host.container.addView(view, centered())
        val configId = configIds.random()
        host.log("Config id: $configId (picked at random, as in Prebid's demo)")
        val prebidRequest = PrebidRequest().apply {
            bannerParameters = bannerParameters().apply { adSizes = setOf(AdSize(300, 250)) }
            videoParameters = videoParameters(Signals.Placement.InBanner).apply { adSize = AdSize(300, 250) }
            if (native) nativeParameters = NativeParameters().demoAssets()
        }
        val request = AdManagerAdRequest.Builder().build()
        adUnit = PrebidAdUnit(configId).apply {
            fetchDemand(request, prebidRequest) { info ->
                host.logResult(info)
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

/** GAM interstitial loaded with Prebid's keywords. */
abstract class GamInterstitialExample(private val adUnitId: String) : AdExample() {
    override val isFullScreen = true
    private var ad: AdManagerInterstitialAd? = null

    protected fun loadGam(host: ExampleHost, request: AdManagerAdRequest) {
        AdManagerInterstitialAd.load(host.activity, adUnitId, request, object : AdManagerInterstitialAdLoadCallback() {
            override fun onAdLoaded(loaded: AdManagerInterstitialAd) {
                host.log("GAM: loaded", EventKind.SUCCESS)
                loaded.fullScreenContentCallback = gamFullScreenCallback(host)
                ad = loaded
                host.setReady(true)
            }
            override fun onAdFailedToLoad(error: LoadAdError) = host.log("GAM: failed (${error.code}) ${error.message}", EventKind.ERROR)
        })
    }

    override fun show(host: ExampleHost) {
        ad?.show(host.activity)
        ad = null
    }

    override fun destroy() {
        ad = null
    }
}

class OriginalInterstitial(adUnitId: String, private val configId: String, private val formats: Set<AdUnitFormat>) :
    GamInterstitialExample(adUnitId) {
    private var adUnit: InterstitialAdUnit? = null

    override fun load(host: ExampleHost) {
        destroy()
        val request = AdManagerAdRequest.Builder().build()
        val unit = if (AdUnitFormat.VIDEO in formats) {
            InterstitialAdUnit(configId, formats).apply { videoParameters = videoParameters(Signals.Placement.Interstitial) }
        } else {
            InterstitialAdUnit(configId, 80, 60)
        }
        adUnit = unit
        unit.fetchDemand(request) { code ->
            host.logResult(code)
            loadGam(host, request)
        }
    }

    override fun destroy() {
        super.destroy()
        adUnit?.destroy()
        adUnit = null
    }
}

class OriginalMultiformatInterstitial(adUnitId: String, private val configIds: List<String>) : GamInterstitialExample(adUnitId) {
    private var adUnit: PrebidAdUnit? = null

    override fun load(host: ExampleHost) {
        destroy()
        val configId = configIds.random()
        host.log("Config id: $configId (picked at random, as in Prebid's demo)")
        val prebidRequest = PrebidRequest().apply {
            isInterstitial = true
            bannerParameters = BannerParameters().apply {
                interstitialMinWidthPercentage = 80
                interstitialMinHeightPercentage = 60
            }
            videoParameters = videoParameters(Signals.Placement.Interstitial)
        }
        val request = AdManagerAdRequest.Builder().build()
        adUnit = PrebidAdUnit(configId).apply {
            fetchDemand(request, prebidRequest) { info ->
                host.logResult(info)
                loadGam(host, request)
            }
        }
    }

    override fun destroy() {
        super.destroy()
        adUnit?.destroy()
        adUnit = null
    }
}

class OriginalRewarded(private val adUnitId: String, private val configId: String) : AdExample() {
    override val isFullScreen = true
    private var adUnit: RewardedVideoAdUnit? = null
    private var ad: RewardedAd? = null

    override fun load(host: ExampleHost) {
        destroy()
        val request = AdManagerAdRequest.Builder().build()
        adUnit = RewardedVideoAdUnit(configId).apply {
            videoParameters = videoParameters(Signals.Placement.Interstitial)
            fetchDemand(request) { code ->
                host.logResult(code)
                RewardedAd.load(host.activity, adUnitId, request, object : RewardedAdLoadCallback() {
                    override fun onAdLoaded(loaded: RewardedAd) {
                        host.log("GAM: loaded", EventKind.SUCCESS)
                        loaded.fullScreenContentCallback = gamFullScreenCallback(host)
                        ad = loaded
                        host.setReady(true)
                    }
                    override fun onAdFailedToLoad(error: LoadAdError) = host.log("GAM: failed (${error.code}) ${error.message}", EventKind.ERROR)
                })
            }
        }
    }

    override fun show(host: ExampleHost) {
        ad?.show(host.activity) { reward -> host.log("GAM: reward ${reward.type} ${reward.amount}", EventKind.SUCCESS) }
        ad = null
    }

    override fun destroy() {
        adUnit?.destroy()
        adUnit = null
        ad = null
    }
}

/**
 * Native with the original API, rendered by the app: GAM serves a custom native format; when it is Prebid's line item
 * (`isPrebid` = 1), the app reads the bid from the SDK's cache by its `hb_cache_id_local` and draws it.
 */
class OriginalNativeInApp(private val adUnitId: String, private val configId: String, private val customFormatId: String) : AdExample() {
    private var adUnit: NativeAdUnit? = null
    private var nativeAd: PrebidNativeAd? = null
    private var customAd: NativeCustomFormatAd? = null

    override fun load(host: ExampleHost) {
        destroy()
        val request = AdManagerAdRequest.Builder().build()
        adUnit = NativeAdUnit(configId).apply {
            nativeParameters.demoAssets()
            fetchDemand(request) { code ->
                host.logResult(code)
                AdLoader.Builder(host.activity, adUnitId)
                    .forCustomFormatAd(customFormatId, { ad -> onCustomFormatAd(host, ad) }, null)
                    .withAdListener(object : AdListener() {
                        override fun onAdFailedToLoad(error: LoadAdError) =
                            host.log("GAM: failed (${error.code}) ${error.message}", EventKind.ERROR)
                    })
                    .build()
                    .loadAd(request)
            }
        }
    }

    private fun onCustomFormatAd(host: ExampleHost, ad: NativeCustomFormatAd) {
        customAd = ad
        host.log("GAM: custom native format loaded", EventKind.SUCCESS)
        if (ad.getText("isPrebid")?.toString() != "1") return host.log("GAM served its own ad, not Prebid's")
        val cacheId = ad.getText("hb_cache_id_local")?.toString()
        val prebidAd = cacheId?.let { PrebidNativeAd.create(it) }
            ?: return host.log("Prebid's native bid isn't in the cache (expired?)", EventKind.ERROR)
        nativeAd = prebidAd
        NativeAdView.render(host, prebidAd)
    }

    override fun destroy() {
        adUnit?.destroy()
        nativeAd?.unregisterView()
        customAd?.destroy()
        adUnit = null
        nativeAd = null
        customAd = null
    }
}

/** Native styles: GAM renders Prebid's native bid with the line item's native template, in a fluid banner. */
class OriginalNativeStyles(private val adUnitId: String, private val configId: String) : AdExample() {
    private var adUnit: NativeAdUnit? = null
    private var adView: AdManagerAdView? = null

    override fun load(host: ExampleHost) {
        destroy()
        val view = AdManagerAdView(host.activity).apply {
            adUnitId = this@OriginalNativeStyles.adUnitId
            setAdSizes(GmaSize.FLUID)
        }
        view.adListener = gamBannerListener(host) { adView }
        adView = view
        host.container.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        val request = AdManagerAdRequest.Builder().build()
        adUnit = NativeAdUnit(configId).apply {
            nativeParameters.demoAssets()
            fetchDemand(request) { code ->
                host.logResult(code)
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
