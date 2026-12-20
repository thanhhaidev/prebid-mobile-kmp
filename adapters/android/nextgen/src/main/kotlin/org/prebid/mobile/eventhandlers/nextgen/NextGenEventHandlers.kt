package org.prebid.mobile.eventhandlers.nextgen

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import com.google.android.libraries.ads.mobile.sdk.banner.AdView
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAd
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAdRequest
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdRequest
import com.google.android.libraries.ads.mobile.sdk.common.BaseAdRequestBuilder
import com.google.android.libraries.ads.mobile.sdk.common.FullScreenContentError
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAd
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.rewarded.RewardedAd
import com.google.android.libraries.ads.mobile.sdk.rewarded.RewardedAdEventCallback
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
import org.prebid.mobile.LogUtil
import org.prebid.mobile.PrebidBid
import org.prebid.mobile.Reward
import org.prebid.mobile.RewardedEventHandler
import org.prebid.mobile.RewardedEventListener
import java.lang.ref.WeakReference
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize as NextGenAdSize

/**
 * Sets up each GMA Next-Gen request before Prebid's keywords are added: content URL, PPID, publisher keywords…
 * (Android `NextGenAdRequestConfiguration`).
 */
public fun interface NextGenAdRequestConfiguration {
    public fun configure(builder: BaseAdRequestBuilder<*>)
}

private const val TAG = "NextGenEventHandlers"

private fun <B : BaseAdRequestBuilder<*>> B.prebid(configuration: NextGenAdRequestConfiguration?, targeting: Map<String, String>?): B {
    configuration?.configure(this)
    targeting?.forEach { (key, value) -> putCustomTargeting(key, value) }
    return this
}

/**
 * The Next-Gen SDK calls back on its own threads; the shared handlers run on the main thread, as GAM's callbacks do.
 * As the native wrappers, every call into the Next-Gen SDK is guarded: a version that changed an API logs an error
 * instead of crashing the app.
 */
private class MainThreadListener(private val listener: AdServerAdListener) {
    private val main = Handler(Looper.getMainLooper())

    fun post(block: AdServerAdListener.() -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) listener.block() else main.post { listener.block() }
    }
}

private inline fun guarded(what: String, block: () -> Unit) {
    try {
        block()
    } catch (e: Throwable) {
        LogUtil.error(TAG, "$what failed: ${e::class.simpleName}: ${e.message}")
    }
}

/**
 * The GMA Next-Gen SDK as the primary ad server of a `BannerView`:
 * `BannerView(context, configId, NextGenBannerEventHandler(context, "/1234/ad-unit", AdSize(320, 50)))`. Prebid's line
 * items need the Prebid Universal Creative with its `PrebidAppEvent` app event, as with the native SDKs.
 */
public class NextGenBannerEventHandler(
    context: Context,
    private val adUnitId: String,
    vararg adSizes: AdSize,
) : BannerEventHandler {
    private val appContext = context.applicationContext
    private val sizes = adSizes.toList()

    /** Applied to every Next-Gen request (Java `setNextGenAdRequestConfiguration`). */
    public var nextGenAdRequestConfiguration: NextGenAdRequestConfiguration? = null

    private val handler = AdServerBannerEventHandler("GMA Next-Gen", sizes) { listener ->
        try {
            NextGenBanner(AdView(appContext), MainThreadListener(listener))
        } catch (e: Throwable) {
            LogUtil.error(TAG, "Could not create the Next-Gen AdView: ${e::class.simpleName}")
            null
        }
    }

    override val adSizes: List<AdSize> get() = handler.adSizes
    override fun setBannerEventListener(listener: BannerEventListener): Unit = handler.setBannerEventListener(listener)
    override fun requestAd(bid: PrebidBid?): Unit = handler.requestAd(bid)
    override fun trackImpression(): Unit = handler.trackImpression()
    override fun destroy(): Unit = handler.destroy()

    private inner class NextGenBanner(
        private val adView: AdView,
        private val listener: MainThreadListener,
    ) : AdServerBannerAd, AdLoadCallback<BannerAd>, BannerAdEventCallback {
        @Volatile private var ad: BannerAd? = null

        override val view: View get() = adView

        /** The loaded creative's size in dp; null before an ad loads, or when the SDK gives none. */
        override val adSize: AdSize?
            get() = try {
                ad?.getAdSize()?.let { AdSize(it.width, it.height) }
            } catch (e: Throwable) {
                null
            }

        override fun load(targeting: Map<String, String>?) = guarded("Next-Gen banner request") {
            val request = BannerAdRequest.Builder(adUnitId, sizes.map { NextGenAdSize(it.width, it.height) })
                .prebid(nextGenAdRequestConfiguration, targeting)
                .build()
            adView.loadAd(request, this)
        }

        override fun onAdLoaded(ad: BannerAd) {
            this.ad = ad
            ad.adEventCallback = this
            listener.post { onAdServerLoaded() }
        }

        override fun onAdFailedToLoad(adError: LoadAdError) {
            listener.post { onAdServerFailed(adError.code.value, adError.message) }
        }

        override fun onAppEvent(name: String, data: String?) {
            listener.post { onAdServerAppEvent(name) }
        }

        override fun onAdClicked() {
            listener.post { onAdServerClicked() }
        }

        override fun onAdDismissedFullScreenContent() {
            listener.post { onAdServerClosed() }
        }

        override fun recordImpression() = guarded("Next-Gen manual impression") { ad?.recordManualImpression() }

        // The native Next-Gen handler records the impression of Prebid's line item by hand and has no switch for it.
        override fun setManualImpressionsEnabled(enabled: Boolean) {}

        override fun destroy() = guarded("Next-Gen AdView destroy") { adView.destroy() }
    }
}

/**
 * The GMA Next-Gen SDK as the primary ad server of an `InterstitialRenderingAdUnit`:
 * `InterstitialRenderingAdUnit(activity, configId, formats, NextGenInterstitialEventHandler(activity, "/1234/ad-unit"))`.
 */
public class NextGenInterstitialEventHandler(activity: Activity, private val adUnitId: String) : InterstitialEventHandler {
    private val activityRef = WeakReference(activity)

    public var nextGenAdRequestConfiguration: NextGenAdRequestConfiguration? = null

    private val handler = AdServerInterstitialEventHandler("GMA Next-Gen") { listener -> Interstitial(MainThreadListener(listener)) }

    override fun setInterstitialEventListener(listener: InterstitialEventListener): Unit = handler.setInterstitialEventListener(listener)
    override fun requestAd(bid: PrebidBid?): Unit = handler.requestAd(bid)
    override fun show(presenter: Any?): Unit = handler.show(presenter)
    override fun trackImpression(): Unit = handler.trackImpression()
    override fun destroy(): Unit = handler.destroy()

    private inner class Interstitial(private val listener: MainThreadListener) :
        AdServerFullScreenAd, AdLoadCallback<InterstitialAd>, InterstitialAdEventCallback {
        @Volatile private var ad: InterstitialAd? = null
        override val isReady: Boolean get() = ad != null

        override fun load(targeting: Map<String, String>?) = guarded("Next-Gen interstitial request") {
            ad = null
            InterstitialAd.load(AdRequest.Builder(adUnitId).prebid(nextGenAdRequestConfiguration, targeting).build(), this)
        }

        override fun onAdLoaded(ad: InterstitialAd) {
            this.ad = ad
            ad.adEventCallback = this
            listener.post { onAdServerLoaded() }
        }

        override fun onAdFailedToLoad(adError: LoadAdError) {
            ad = null
            listener.post { onAdServerFailed(adError.code.value, adError.message) }
        }

        override fun onAppEvent(name: String, data: String?) {
            listener.post { onAdServerAppEvent(name) }
        }

        override fun onAdShowedFullScreenContent() {
            listener.post { onAdServerDisplayed() }
        }

        override fun onAdClicked() {
            listener.post { onAdServerClicked() }
        }

        override fun onAdDismissedFullScreenContent() {
            listener.post { onAdServerClosed() }
        }

        override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) {
            ad = null
            listener.post { onAdServerFailed(fullScreenContentError.code.value, fullScreenContentError.message) }
        }

        override fun show(presenter: Any?) {
            val ad = ad ?: return
            val activity = activityRef.get() ?: return
            this.ad = null
            guarded("Next-Gen interstitial show") { ad.show(activity) }
        }

        override fun destroy() {
            ad = null
        }
    }
}

/**
 * The GMA Next-Gen SDK as the primary ad server of a `RewardedAdUnit`. Its rewarded ads have no app event: Prebid's
 * line item is recognised by the ad metadata's `AdTitle`, as in the native SDKs.
 */
public class NextGenRewardedEventHandler(activity: Activity, private val adUnitId: String) : RewardedEventHandler {
    private val activityRef = WeakReference(activity)

    public var nextGenAdRequestConfiguration: NextGenAdRequestConfiguration? = null

    private val handler = AdServerInterstitialEventHandler("GMA Next-Gen") { listener -> Rewarded(MainThreadListener(listener)) }

    override fun setRewardedEventListener(listener: RewardedEventListener): Unit = handler.setRewardedEventListener(listener)
    override fun requestAd(bid: PrebidBid?): Unit = handler.requestAd(bid)
    override fun show(presenter: Any?): Unit = handler.show(presenter)
    override fun trackImpression(): Unit = handler.trackImpression()
    override fun destroy(): Unit = handler.destroy()

    private inner class Rewarded(private val listener: MainThreadListener) :
        AdServerFullScreenAd, AdLoadCallback<RewardedAd>, RewardedAdEventCallback {
        @Volatile private var ad: RewardedAd? = null
        override val isReady: Boolean get() = ad != null

        override fun load(targeting: Map<String, String>?) = guarded("Next-Gen rewarded request") {
            ad = null
            RewardedAd.load(AdRequest.Builder(adUnitId).prebid(nextGenAdRequestConfiguration, targeting).build(), this)
        }

        override fun onAdLoaded(ad: RewardedAd) {
            this.ad = ad
            ad.adEventCallback = this
            val prebidLineItem = try {
                ad.getAdMetadata().getString(KEY_METADATA) == AdServerAdListener.APP_EVENT
            } catch (e: Throwable) {
                false
            }
            listener.post {
                onAdServerLoaded()
                if (prebidLineItem) onAdServerAppEvent(AdServerAdListener.APP_EVENT)
            }
        }

        override fun onAdFailedToLoad(adError: LoadAdError) {
            ad = null
            listener.post { onAdServerFailed(adError.code.value, adError.message) }
        }

        override fun onAdShowedFullScreenContent() {
            listener.post { onAdServerDisplayed() }
        }

        override fun onAdClicked() {
            listener.post { onAdServerClicked() }
        }

        override fun onAdDismissedFullScreenContent() {
            listener.post { onAdServerClosed() }
        }

        override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) {
            ad = null
            listener.post { onAdServerFailed(fullScreenContentError.code.value, fullScreenContentError.message) }
        }

        override fun show(presenter: Any?) {
            val ad = ad ?: return
            val activity = activityRef.get() ?: return
            this.ad = null
            // The native handler also reports the ad closed when the reward is earned; here the close comes when the
            // ad is dismissed, as with GAM, so the app hears it once.
            guarded("Next-Gen rewarded show") {
                ad.show(activity) { item -> listener.post { onAdServerReward(Reward(item.type, item.amount, null)) } }
            }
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
