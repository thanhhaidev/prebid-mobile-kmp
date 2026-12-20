package org.prebid.mobile.api.original

import org.prebid.mobile.*

import kotlinx.coroutines.launch
import org.prebid.mobile.internal.AdFormat

/** What one multiformat request asks for. At least one of banner, video or native parameters is required. */
@kotlin.native.ObjCName("PrebidRequest", exact = true)
public class PrebidRequest {
    public var bannerParameters: BannerParameters? = null
    public var videoParameters: VideoParameters? = null
    public var nativeParameters: NativeParameters? = null
    public var isInterstitial: Boolean = false

    /** Rewarded implies interstitial, as on Android. */
    public var isRewarded: Boolean = false
        set(value) {
            field = value
            if (value) isInterstitial = true
        }

    public var gpid: String? = null
    public var adPosition: AdPosition? = null

    /** OpenRTB JSON merged into the request's `imp`. */
    public var impOrtbConfig: String? = null

    /** OpenRTB JSON merged into the whole request, after [TargetingParams.globalOrtbConfig]. */
    public var globalOrtbConfig: String? = null

    /** iOS: an interstitial bid may show the App Store overlay of the advertised app (`imp.ext.skadn.skoverlay`). */
    public var supportSKOverlayForInterstitial: Boolean = false

    internal val hasAnyFormat: Boolean
        get() = bannerParameters != null || videoParameters != null || nativeParameters != null
}

/**
 * Multiformat ad unit: one request for banner, video and/or native, and Prebid Server picks the best bid
 * across them (`ext.prebid.targeting.includeformat`). Each fetch replaces the previous one.
 */
@kotlin.native.ObjCName("PrebidAdUnit", exact = true)
public class PrebidAdUnit(public val configId: String) {
    private var current: MultiformatAdUnit? = null

    /** Applied to every later fetch. Clamped to 30…120 seconds, 0 turns it off. */
    public var autoRefreshInterval: Int = 0
        set(value) {
            field = value
            current?.autoRefreshInterval = value
        }

    /** `imp.ext.data.pbadslot` of every later fetch. */
    public var pbAdSlot: String? = null

    private val storeKitFlowHolder = lazy { org.prebid.mobile.internal.skadn.StoreKitAdsFlow() }
    internal val storeKitFlow by storeKitFlowHolder

    private var impressionView: PlatformView? = null
    private var interstitialImpressionTracking = false

    /** See [AdUnit.activatePrebidImpressionTracker]. */
    public fun activatePrebidImpressionTracker(adView: PlatformView) {
        impressionView = adView
        current?.activatePrebidImpressionTracker(adView)
    }

    /** See [AdUnit.activateInterstitialPrebidImpressionTracker]. */
    public fun activateInterstitialPrebidImpressionTracker() {
        interstitialImpressionTracking = true
        current?.activateInterstitialPrebidImpressionTracker()
    }

    public fun fetchDemand(request: PrebidRequest, listener: OnFetchDemandResult) {
        start(request, null, listener)
    }

    /** Puts the keywords into [adObject] (see [AdUnit.fetchDemand]) and reports the result. */
    public fun fetchDemand(adObject: Any, request: PrebidRequest, listener: OnFetchDemandResult) {
        start(request, adObject, listener)
    }

    /** Swift: `try await adUnit.fetchDemand(request: request)`. */
    public suspend fun fetchDemand(request: PrebidRequest): BidInfo {
        val adUnit = replaceWith(request) ?: return invalidRequest()
        return adUnit.fetchDemand()
    }

    private fun start(request: PrebidRequest, adObject: Any?, listener: OnFetchDemandResult) {
        val adUnit = replaceWith(request)
        if (adUnit == null) {
            PrebidMobile.scope.launch(PrebidMobile.callbackDispatcher) { listener.onComplete(invalidRequest()) }
            return
        }
        adUnit.start(adObject) { listener.onComplete(it) }
    }

    private fun replaceWith(request: PrebidRequest): MultiformatAdUnit? {
        current?.destroy()
        current = null
        if (!request.hasAnyFormat) return null
        return MultiformatAdUnit(configId, request).also {
            it.autoRefreshInterval = autoRefreshInterval
            it.pbAdSlot = pbAdSlot
            impressionView?.let(it::activatePrebidImpressionTracker)
            if (interstitialImpressionTracking) it.activateInterstitialPrebidImpressionTracker()
            current = it
        }
    }

    private fun invalidRequest() = BidInfo(ResultCode.INVALID_PREBID_REQUEST_OBJECT, null, null, null, emptyMap())

    public fun stopAutoRefresh() {
        current?.stopAutoRefresh()
    }

    public fun resumeAutoRefresh() {
        current?.resumeAutoRefresh()
    }

    public fun destroy() {
        current?.destroy()
        current = null
        if (storeKitFlowHolder.isInitialized()) {
            storeKitFlow.stop()
            storeKitFlow.dismissOverlay()
        }
    }
}

/** Configuration of a [PrebidRequest], like `MultiformatAdUnitFacade` on Android. */
internal class MultiformatAdUnit(configId: String, request: PrebidRequest) : AdUnit(configId, emptySet()) {
    init {
        val formats = config.adFormats
        request.bannerParameters?.let { banner ->
            if (request.isInterstitial) {
                formats += AdFormat.INTERSTITIAL
                val w = banner.interstitialMinWidthPercentage
                val h = banner.interstitialMinHeightPercentage
                if (w != null && h != null) config.minSizePercentage = AdSize(w, h)
            } else {
                formats += AdFormat.BANNER
            }
            config.bannerParameters = banner
            banner.adSizes?.let { config.sizes += it }
        }
        request.videoParameters?.let { video ->
            formats += AdFormat.VAST
            if (request.isInterstitial) config.videoPlacement = Signals.Placement.Interstitial
            if (request.isRewarded) config.isRewarded = true
            config.videoParameters = video
            video.adSize?.let { config.sizes += it }
        }
        request.nativeParameters?.let { native ->
            formats += AdFormat.NATIVE
            config.nativeParameters = native
        }
        config.gpid = request.gpid
        config.adPosition = if (request.isInterstitial) AdPosition.FULLSCREEN else request.adPosition ?: AdPosition.UNDEFINED
        config.impOrtbConfig = request.impOrtbConfig
        config.globalOrtbConfig = request.globalOrtbConfig
        config.supportSKOverlay = request.isInterstitial && request.supportSKOverlayForInterstitial
    }
}
