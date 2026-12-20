package org.prebid.mobile

import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.prebid.mobile.internal.PrebidLog

/**
 * The winning Prebid bid an event handler passes to its primary ad server (Android `Bid`, iOS `BidResponse`): its
 * price and the keywords that target the ad server's Prebid line items.
 */
public class PrebidBid internal constructor(
    public val price: Double,
    /** `ext.prebid.targeting` of the winning bid: `hb_pb`, `hb_bidder`, `hb_cache_id`… */
    public val targeting: Map<String, String>,
) {
    override fun toString(): String = "PrebidBid(price=$price, targeting=$targeting)"
}

// region Event handler contract (Android `org.prebid.mobile.rendering.bidding.interfaces`, iOS `PBM…EventHandler`)

/**
 * A `BannerView`'s primary ad server. After the Prebid auction the banner asks it for an ad with Prebid's bid; the
 * ad server answers [BannerEventListener.onPrebidSdkWin] (the SDK renders the bid) or
 * [BannerEventListener.onAdServerWin] (its own view is shown). Called on the main thread.
 */
@kotlin.native.ObjCName("BannerEventHandler", exact = true)
public interface BannerEventHandler {
    /** Sizes the ad server's banner accepts; they are added to the Prebid request. */
    public val adSizes: List<AdSize>

    public fun setBannerEventListener(listener: BannerEventListener)

    /** Asks the ad server for an ad. [bid] is Prebid's winning bid, null when Prebid has none. */
    public fun requestAd(bid: PrebidBid?)

    /** Prebid's creative is on screen: record the ad server's impression of its Prebid line item. */
    public fun trackImpression()

    public fun destroy()
}

/** What a [BannerEventHandler] tells its `BannerView`. Main thread only. */
public interface BannerEventListener {
    public fun onPrebidSdkWin()

    /** The ad server's own creative won: [view] is shown in the banner. [adSize] is its size when known. */
    public fun onAdServerWin(view: PlatformView, adSize: AdSize?)

    public fun onAdFailed(error: PrebidAdError)
    public fun onAdClicked()
    public fun onAdClosed()
}

/** An `InterstitialRenderingAdUnit`'s primary ad server. Called on the main thread. */
public interface InterstitialEventHandler {
    public fun setInterstitialEventListener(listener: InterstitialEventListener)

    /** Asks the ad server for an ad. [bid] is Prebid's winning bid, null when Prebid has none. */
    public fun requestAd(bid: PrebidBid?)

    /** Shows the ad server's ad, after [InterstitialEventListener.onAdServerWin]. [presenter]: the iOS view controller, null on Android. */
    public fun show(presenter: Any?)

    public fun trackImpression()
    public fun destroy()
}

/** What an [InterstitialEventHandler] tells its ad unit. Main thread only. */
public interface InterstitialEventListener {
    public fun onPrebidSdkWin()

    /** The ad server's own ad won and is ready: the ad unit is loaded, and `show()` shows it through the handler. */
    public fun onAdServerWin()

    public fun onAdFailed(error: PrebidAdError)
    public fun onAdDisplayed()
    public fun onAdClicked()
    public fun onAdClosed()
}

/** A `RewardedAdUnit`'s primary ad server. Called on the main thread. */
@kotlin.native.ObjCName("RewardedEventHandlerProtocol", "RewardedEventHandler", exact = true)
public interface RewardedEventHandler {
    public fun setRewardedEventListener(listener: RewardedEventListener)
    public fun requestAd(bid: PrebidBid?)
    public fun show(presenter: Any?)
    public fun trackImpression()
    public fun destroy()
}

/** What a [RewardedEventHandler] tells its ad unit: the interstitial events and the ad server's reward. */
public interface RewardedEventListener : InterstitialEventListener {
    public fun onUserEarnedReward(reward: Reward?)
}

// endregion

// region Shared logic of app-event ad servers (GAM)

/**
 * What a primary ad server SDK reports about one ad request of an [AdServerBannerEventHandler] or
 * [AdServerInterstitialEventHandler]. The platform code that wraps the SDK (GAM `AdManagerAdView`,
 * `GAMBannerView`…) forwards its callbacks here; everything else is shared.
 */
public interface AdServerAdListener {
    public fun onAdServerLoaded()

    /**
     * An app event of the creative (GAM `onAppEvent`, or a rewarded ad's metadata). [APP_EVENT] means the ad
     * server served Prebid's line item, so Prebid renders the bid.
     */
    public fun onAdServerAppEvent(name: String)

    public fun onAdServerFailed(code: Int, message: String)
    public fun onAdServerDisplayed()
    public fun onAdServerClicked()
    public fun onAdServerClosed()
    public fun onAdServerReward(reward: Reward?)

    public companion object {
        /** The app event Prebid's GAM creative sends (`PrebidAppEvent`). */
        public const val APP_EVENT: String = "PrebidAppEvent"
    }
}

/** One banner ad request of the ad server's SDK: a GAM `AdManagerAdView` / `GAMBannerView`. */
public interface AdServerBannerAd {
    public val view: PlatformView

    /** The size of the creative it loaded, when it knows. */
    public val adSize: AdSize?

    /** Requests an ad with [targeting] as custom targeting (null: no Prebid bid), manual impressions on. */
    public fun load(targeting: Map<String, String>?)

    /** Records the ad server's impression (GAM `recordManualImpression`). */
    public fun recordImpression()

    /** [enabled] false once Prebid's ad is replaced: the view's impressions are then counted by the ad server. */
    public fun setManualImpressionsEnabled(enabled: Boolean)

    public fun destroy()
}

/** Makes [AdServerBannerAd]s that report to [listener]; null when the ad server's SDK can't make one. */
public fun interface AdServerBannerAdFactory {
    public fun create(listener: AdServerAdListener): AdServerBannerAd?
}

/** One full-screen ad request of the ad server's SDK: a GAM interstitial or rewarded ad. */
public interface AdServerFullScreenAd {
    /** True once it has loaded an ad it can show. */
    public val isReady: Boolean

    public fun load(targeting: Map<String, String>?)

    /** [presenter]: the iOS view controller to present from; null on Android, where the ad has its activity. */
    public fun show(presenter: Any?)

    public fun destroy()
}

public fun interface AdServerFullScreenAdFactory {
    public fun create(listener: AdServerAdListener): AdServerFullScreenAd?
}

private fun adServerError(adServer: String, code: Int, message: String) =
    PrebidAdError(ResultCode.THIRD_PARTY, "$adServer SDK - ${message.ifEmpty { "error" }} (code $code).")

/** How long a handler waits after the ad server's ad loaded for the app event of Prebid's creative. */
public const val APP_EVENT_TIMEOUT_MILLIS: Long = 600L

/**
 * A [BannerEventHandler] for an ad server whose Prebid line items announce themselves with an app event, like GAM:
 * the logic of Android `GamBannerEventHandler` / iOS `GAMBannerEventHandler`. With a Prebid bid, the ad server's ad
 * wins unless its creative sends [AdServerAdListener.APP_EVENT] within [APP_EVENT_TIMEOUT_MILLIS] of loading.
 * Platform code only makes the [AdServerBannerAd]s.
 */
public class AdServerBannerEventHandler(
    /** Used in error messages: "GAM". */
    private val adServerName: String,
    override val adSizes: List<AdSize>,
    private val factory: AdServerBannerAdFactory,
) : BannerEventHandler, AdServerAdListener {
    private var listener: BannerEventListener? = null
    private var requestBanner: AdServerBannerAd? = null
    private var proxyBanner: AdServerBannerAd? = null
    private var embeddedBanner: AdServerBannerAd? = null
    private var recycledBanner: AdServerBannerAd? = null
    private var expectingAppEvent = false
    private var timer: Job? = null

    /** Milliseconds to wait for the app event; tests shorten it. */
    internal var appEventTimeoutMillis: Long = APP_EVENT_TIMEOUT_MILLIS

    override fun setBannerEventListener(listener: BannerEventListener) {
        this.listener = listener
    }

    override fun requestAd(bid: PrebidBid?) {
        expectingAppEvent = false
        if (requestBanner != null) {
            return PrebidLog.error(TAG, "requestAd: a request to the primary ad server is in progress.")
        }
        val banner = recycledBanner?.also { recycledBanner = null } ?: safely { factory.create(this) }
        requestBanner = banner
        if (banner == null) return onAdServerFailed(0, "can't create the ad view")
        expectingAppEvent = bid != null && bid.price > 0
        safely { banner.load(bid?.targeting) }
    }

    override fun trackImpression() {
        proxyBanner?.let { safely { it.recordImpression() } }
    }

    override fun destroy() {
        cancelTimer()
        listOfNotNull(requestBanner, proxyBanner, embeddedBanner, recycledBanner).forEach { safely { it.destroy() } }
        requestBanner = null
        proxyBanner = null
        embeddedBanner = null
        recycledBanner = null
        listener = null
    }

    override fun onAdServerLoaded() {
        if (expectingAppEvent) {
            if (timer == null) scheduleTimer()
            return
        }
        val banner = requestBanner ?: return
        requestBanner = null
        recycleCurrentBanner()
        adServerWin(banner)
    }

    override fun onAdServerAppEvent(name: String) {
        if (name != AdServerAdListener.APP_EVENT) return
        if (!expectingAppEvent) return PrebidLog.debug(TAG, "App event not expected: ignored.")
        cancelTimer()
        val banner = requestBanner
        requestBanner = null
        expectingAppEvent = false
        recycleCurrentBanner()
        proxyBanner = banner
        PrebidLog.debug(TAG, "$adServerName: Prebid won (app event).")
        listener?.onPrebidSdkWin()
    }

    override fun onAdServerFailed(code: Int, message: String) {
        cancelTimer()
        // Unlike GAM's handler, the failed view is destroyed rather than dropped.
        requestBanner?.let { safely { it.destroy() } }
        requestBanner = null
        expectingAppEvent = false
        recycleCurrentBanner()
        PrebidLog.debug(TAG, "$adServerName: the ad server failed: $message (code $code).")
        listener?.onAdFailed(adServerError(adServerName, code, message))
    }

    override fun onAdServerDisplayed() {}
    override fun onAdServerClicked() { listener?.onAdClicked() }
    override fun onAdServerClosed() { listener?.onAdClosed() }
    override fun onAdServerReward(reward: Reward?) {}

    private fun scheduleTimer() {
        cancelTimer()
        timer = PrebidMobile.scope.launch(PrebidMobile.callbackDispatcher) {
            delay(appEventTimeoutMillis)
            timer = null
            val banner = requestBanner ?: return@launch
            requestBanner = null
            expectingAppEvent = false
            recycleCurrentBanner()
            adServerWin(banner)
        }
    }

    private fun cancelTimer() {
        timer?.cancel()
        timer = null
    }

    private fun adServerWin(banner: AdServerBannerAd) {
        PrebidLog.debug(TAG, "$adServerName: the ad server's ad won.")
        embeddedBanner = banner
        listener?.onAdServerWin(banner.view, safely { banner.adSize })
        safely { banner.recordImpression() }
    }

    /** The banner shown before is kept for the next request (as GAM's handler does). */
    private fun recycleCurrentBanner() {
        val embedded = embeddedBanner
        val proxy = proxyBanner
        when {
            embedded != null -> { recycledBanner = embedded; embeddedBanner = null }
            proxy != null -> {
                recycledBanner = proxy
                proxyBanner = null
                safely { proxy.setManualImpressionsEnabled(false) }
            }
        }
    }

    private companion object {
        const val TAG = "AdServerBanner"
    }
}

/**
 * An [InterstitialEventHandler] and [RewardedEventHandler] for an app-event ad server like GAM: the logic of
 * Android `GamInterstitialEventHandler` / `GamRewardedEventHandler`. A rewarded ad's SDK reports Prebid's line item
 * with [AdServerAdListener.onAdServerAppEvent] too (GAM: the ad metadata's `AdTitle`).
 */
public class AdServerInterstitialEventHandler(
    private val adServerName: String,
    private val factory: AdServerFullScreenAdFactory,
) : InterstitialEventHandler, RewardedEventHandler, AdServerAdListener {
    private var listener: InterstitialEventListener? = null
    private var request: AdServerFullScreenAd? = null
    private var expectingAppEvent = false
    private var notifiedBidWin = false
    private var timer: Job? = null

    internal var appEventTimeoutMillis: Long = APP_EVENT_TIMEOUT_MILLIS

    override fun setInterstitialEventListener(listener: InterstitialEventListener) {
        this.listener = listener
    }

    override fun setRewardedEventListener(listener: RewardedEventListener) {
        this.listener = listener
    }

    override fun requestAd(bid: PrebidBid?) {
        cancelTimer()
        expectingAppEvent = false
        notifiedBidWin = false
        request?.let { safely { it.destroy() } }
        val ad = safely { factory.create(this) }
        request = ad
        if (ad == null) return onAdServerFailed(0, "can't create the ad")
        expectingAppEvent = bid != null && bid.price > 0
        safely { ad.load(bid?.targeting) }
    }

    override fun show(presenter: Any?) {
        val ad = request
        if (ad != null && safely { ad.isReady } == true) {
            safely { ad.show(presenter) }
        } else {
            listener?.onAdFailed(PrebidAdError(ResultCode.THIRD_PARTY, "$adServerName SDK - failed to display ad."))
        }
    }

    override fun trackImpression() {}

    override fun destroy() {
        cancelTimer()
        request?.let { safely { it.destroy() } }
        request = null
        listener = null
    }

    override fun onAdServerLoaded() {
        if (expectingAppEvent) {
            if (timer == null) scheduleTimer()
        } else if (!notifiedBidWin) {
            PrebidLog.debug(TAG, "$adServerName: the ad server's ad won.")
            listener?.onAdServerWin()
        }
    }

    override fun onAdServerAppEvent(name: String) {
        if (name != AdServerAdListener.APP_EVENT) return
        if (!expectingAppEvent) return PrebidLog.debug(TAG, "App event not expected: ignored.")
        cancelTimer()
        expectingAppEvent = false
        notifiedBidWin = true
        PrebidLog.debug(TAG, "$adServerName: Prebid won (app event).")
        listener?.onPrebidSdkWin()
    }

    override fun onAdServerFailed(code: Int, message: String) {
        cancelTimer()
        expectingAppEvent = false
        PrebidLog.debug(TAG, "$adServerName: the ad server failed: $message (code $code).")
        listener?.onAdFailed(adServerError(adServerName, code, message))
    }

    override fun onAdServerDisplayed() { listener?.onAdDisplayed() }
    override fun onAdServerClicked() { listener?.onAdClicked() }
    override fun onAdServerClosed() { listener?.onAdClosed() }
    override fun onAdServerReward(reward: Reward?) { (listener as? RewardedEventListener)?.onUserEarnedReward(reward) }

    private fun scheduleTimer() {
        timer = PrebidMobile.scope.launch(PrebidMobile.callbackDispatcher) {
            delay(appEventTimeoutMillis)
            timer = null
            expectingAppEvent = false
            PrebidLog.debug(TAG, "$adServerName: no app event in time, the ad server's ad won.")
            listener?.onAdServerWin()
        }
    }

    private fun cancelTimer() {
        timer?.cancel()
        timer = null
    }

    private companion object {
        const val TAG = "AdServerInterstitial"
    }
}

/** Runs the ad server SDK's code: what it throws is logged, and the call returns null. */
private inline fun <T> safely(block: () -> T): T? =
    try {
        block()
    } catch (e: Throwable) {
        PrebidLog.error("AdServer", "The ad server SDK failed: ${e.message}")
        null
    }

// endregion
