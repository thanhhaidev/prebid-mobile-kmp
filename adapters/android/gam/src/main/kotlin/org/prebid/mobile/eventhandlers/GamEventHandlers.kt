package org.prebid.mobile.eventhandlers

import android.app.Activity
import android.content.Context
import android.view.View
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.admanager.AdManagerAdRequest
import com.google.android.gms.ads.admanager.AdManagerAdView
import com.google.android.gms.ads.admanager.AdManagerInterstitialAd
import com.google.android.gms.ads.admanager.AdManagerInterstitialAdLoadCallback
import com.google.android.gms.ads.admanager.AppEventListener
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import org.prebid.mobile.AdServerAdListener
import org.prebid.mobile.AdServerBannerAd
import org.prebid.mobile.AdServerBannerEventHandler
import org.prebid.mobile.AdServerFullScreenAd
import org.prebid.mobile.AdServerInterstitialEventHandler
import org.prebid.mobile.AdSize
import org.prebid.mobile.BannerEventHandler
import org.prebid.mobile.BannerEventListener
import org.prebid.mobile.InterstitialEventHandler
import org.prebid.mobile.InterstitialEventListener
import org.prebid.mobile.PrebidBid
import org.prebid.mobile.Reward
import org.prebid.mobile.RewardedEventHandler
import org.prebid.mobile.RewardedEventListener
import java.lang.ref.WeakReference

/**
 * Sets up each GAM request before Prebid's keywords are added: content URL, PPID, publisher keywords…
 * (Android `AdManagerRequestConfiguration`).
 */
public fun interface AdManagerRequestConfiguration {
    public fun configure(builder: AdManagerAdRequest.Builder)
}

private fun request(configuration: AdManagerRequestConfiguration?, targeting: Map<String, String>?): AdManagerAdRequest {
    val builder = AdManagerAdRequest.Builder()
    configuration?.configure(builder)
    targeting?.forEach { (key, value) -> builder.addCustomTargeting(key, value) }
    return builder.build()
}

private fun AdSize.toGam() = com.google.android.gms.ads.AdSize(width, height)

/**
 * GAM as the primary ad server of a `BannerView`: `BannerView(context, configId, GamBannerEventHandler(context,
 * "/1234/ad-unit", AdSize(320, 50)))`. Prebid's line items need the Prebid Universal Creative with its
 * `PrebidAppEvent` app event, as with the native SDKs.
 */
public class GamBannerEventHandler(
    context: Context,
    private val gamAdUnitId: String,
    vararg adSizes: AdSize,
) : BannerEventHandler {
    private val appContext = context.applicationContext
    private val sizes = adSizes.toList()

    /** Applied to every GAM request. */
    public var adManagerRequestConfiguration: AdManagerRequestConfiguration? = null

    private val handler = AdServerBannerEventHandler("GAM", sizes) { listener ->
        GamBanner(AdManagerAdView(appContext), listener)
    }

    override val adSizes: List<AdSize> get() = handler.adSizes
    override fun setBannerEventListener(listener: BannerEventListener): Unit = handler.setBannerEventListener(listener)
    override fun requestAd(bid: PrebidBid?): Unit = handler.requestAd(bid)
    override fun trackImpression(): Unit = handler.trackImpression()
    override fun destroy(): Unit = handler.destroy()

    private inner class GamBanner(private val adView: AdManagerAdView, private val listener: AdServerAdListener) : AdServerBannerAd {
        init {
            adView.setAdSizes(*sizes.map { it.toGam() }.toTypedArray())
            adView.adUnitId = gamAdUnitId
            adView.adListener = object : AdListener() {
                override fun onAdLoaded() = listener.onAdServerLoaded()
                override fun onAdFailedToLoad(error: LoadAdError) = listener.onAdServerFailed(error.code, error.message)
                override fun onAdOpened() = listener.onAdServerClicked()
                override fun onAdClosed() = listener.onAdServerClosed()
            }
            adView.appEventListener = AppEventListener { name, _ -> listener.onAdServerAppEvent(name) }
        }

        override val view: View get() = adView
        override val adSize: AdSize? get() = adView.adSize?.let { AdSize(it.width, it.height) }

        override fun load(targeting: Map<String, String>?) {
            adView.setManualImpressionsEnabled(true)
            adView.loadAd(request(adManagerRequestConfiguration, targeting))
        }

        override fun recordImpression() = adView.recordManualImpression()
        override fun setManualImpressionsEnabled(enabled: Boolean) = adView.setManualImpressionsEnabled(enabled)
        override fun destroy() = adView.destroy()
    }
}

/** GAM full-screen ad: shows itself and reports its events, for the interstitial and rewarded handlers. */
private abstract class GamFullScreen(protected val listener: AdServerAdListener) : AdServerFullScreenAd {
    protected val contentCallback = object : FullScreenContentCallback() {
        override fun onAdShowedFullScreenContent() = listener.onAdServerDisplayed()
        override fun onAdClicked() = listener.onAdServerClicked()
        override fun onAdDismissedFullScreenContent() = listener.onAdServerClosed()
        override fun onAdFailedToShowFullScreenContent(error: AdError) = listener.onAdServerFailed(error.code, error.message)
    }
}

/**
 * GAM as the primary ad server of an `InterstitialRenderingAdUnit`:
 * `InterstitialRenderingAdUnit(activity, configId, formats, GamInterstitialEventHandler(activity, "/1234/ad-unit"))`.
 */
public class GamInterstitialEventHandler(activity: Activity, private val gamAdUnitId: String) : InterstitialEventHandler {
    private val activityRef = WeakReference(activity)

    public var adManagerRequestConfiguration: AdManagerRequestConfiguration? = null

    private val handler = AdServerInterstitialEventHandler("GAM") { listener -> activityRef.get()?.let { Interstitial(it, listener) } }

    override fun setInterstitialEventListener(listener: InterstitialEventListener): Unit = handler.setInterstitialEventListener(listener)
    override fun requestAd(bid: PrebidBid?): Unit = handler.requestAd(bid)
    override fun show(presenter: Any?): Unit = handler.show(presenter)
    override fun trackImpression(): Unit = handler.trackImpression()
    override fun destroy(): Unit = handler.destroy()

    private inner class Interstitial(private val context: Activity, listener: AdServerAdListener) : GamFullScreen(listener) {
        private var ad: AdManagerInterstitialAd? = null
        override val isReady: Boolean get() = ad != null

        override fun load(targeting: Map<String, String>?) {
            AdManagerInterstitialAd.load(context, gamAdUnitId, request(adManagerRequestConfiguration, targeting), object : AdManagerInterstitialAdLoadCallback() {
                override fun onAdLoaded(loaded: AdManagerInterstitialAd) {
                    ad = loaded
                    loaded.fullScreenContentCallback = contentCallback
                    loaded.appEventListener = AppEventListener { name, _ -> listener.onAdServerAppEvent(name) }
                    listener.onAdServerLoaded()
                }

                override fun onAdFailedToLoad(error: LoadAdError) = listener.onAdServerFailed(error.code, error.message)
            })
        }

        override fun show(presenter: Any?) {
            val ad = ad ?: return
            this.ad = null
            ad.show(activityRef.get() ?: context)
        }

        override fun destroy() {
            ad = null
        }
    }
}

/**
 * GAM as the primary ad server of a `RewardedAdUnit`. GAM's rewarded ads have no app event: Prebid's line item is
 * recognised by the ad metadata's `AdTitle`, as in the native SDKs.
 */
public class GamRewardedEventHandler(activity: Activity, private val gamAdUnitId: String) : RewardedEventHandler {
    private val activityRef = WeakReference(activity)

    public var adManagerRequestConfiguration: AdManagerRequestConfiguration? = null

    private val handler = AdServerInterstitialEventHandler("GAM") { listener -> activityRef.get()?.let { Rewarded(it, listener) } }

    override fun setRewardedEventListener(listener: RewardedEventListener): Unit = handler.setRewardedEventListener(listener)
    override fun requestAd(bid: PrebidBid?): Unit = handler.requestAd(bid)
    override fun show(presenter: Any?): Unit = handler.show(presenter)
    override fun trackImpression(): Unit = handler.trackImpression()
    override fun destroy(): Unit = handler.destroy()

    private inner class Rewarded(private val context: Activity, listener: AdServerAdListener) : GamFullScreen(listener) {
        private var ad: RewardedAd? = null
        override val isReady: Boolean get() = ad != null

        override fun load(targeting: Map<String, String>?) {
            RewardedAd.load(context, gamAdUnitId, request(adManagerRequestConfiguration, targeting), object : RewardedAdLoadCallback() {
                override fun onAdLoaded(loaded: RewardedAd) {
                    ad = loaded
                    loaded.fullScreenContentCallback = contentCallback
                    listener.onAdServerLoaded()
                    if (loaded.adMetadata.getString(KEY_METADATA) == AdServerAdListener.APP_EVENT) {
                        listener.onAdServerAppEvent(AdServerAdListener.APP_EVENT)
                    }
                }

                override fun onAdFailedToLoad(error: LoadAdError) = listener.onAdServerFailed(error.code, error.message)
            })
        }

        override fun show(presenter: Any?) {
            val ad = ad ?: return
            this.ad = null
            ad.show(activityRef.get() ?: context) { item -> listener.onAdServerReward(Reward(item.type, item.amount, null)) }
        }

        override fun destroy() {
            ad = null
        }
    }

    private companion object {
        /** The rewarded ad's metadata key whose value is `PrebidAppEvent` for Prebid's line items. */
        const val KEY_METADATA = "AdTitle"
    }
}
