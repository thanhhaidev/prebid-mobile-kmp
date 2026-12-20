@file:OptIn(ExperimentalObjCRefinement::class)

package org.prebid.mobile

import org.prebid.mobile.events.AdEventType
import kotlin.jvm.JvmOverloads
import kotlin.experimental.ExperimentalObjCRefinement
import kotlin.native.HiddenFromObjC
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.prebid.mobile.internal.AdFormat
import org.prebid.mobile.internal.AdUnitConfig
import org.prebid.mobile.internal.BidFetcher
import org.prebid.mobile.internal.CreativeImpressionMonitor
import org.prebid.mobile.internal.WeakRef
import org.prebid.mobile.internal.fireAndForget
import org.prebid.mobile.internal.PrebidLog
import org.prebid.mobile.internal.TargetingApplication
import org.prebid.mobile.internal.saveNativeCacheId
import org.prebid.mobile.internal.toPlain

public fun interface OnCompleteListener {
    public fun onComplete(resultCode: ResultCode)
}

/**
 * Base of the "original API" ad units: they fetch bids from Prebid Server and hand the targeting
 * keywords to the primary ad server (GAM, AdMob, MAX…), which renders the ad.
 */
@kotlin.native.ObjCName("AdUnit", exact = true)
public abstract class AdUnit internal constructor(configId: String, formats: Set<AdFormat>) {
    internal val config: AdUnitConfig = AdUnitConfig(configId, formats.toMutableSet())

    public var configId: String
        get() = config.configId
        set(value) { config.configId = value }

    /** Global Placement ID, `imp.ext.gpid`. */
    public var gpid: String?
        get() = config.gpid
        set(value) { config.gpid = value }

    /** `imp.ext.data.pbadslot`. */
    public var pbAdSlot: String?
        get() = config.pbAdSlot
        set(value) { config.pbAdSlot = value }

    /** OpenRTB JSON merged into this ad unit's `imp`. */
    public var impOrtbConfig: String?
        get() = config.impOrtbConfig
        set(value) { config.impOrtbConfig = value }

    /** OpenRTB JSON merged into the whole request, after [TargetingParams.globalOrtbConfig]. */
    public var globalOrtbConfig: String?
        get() = config.globalOrtbConfig
        set(value) { config.globalOrtbConfig = value }

    public var adPosition: AdPosition
        get() = config.adPosition
        set(value) { config.adPosition = value }

    private var impressionView: WeakRef<Any>? = null
    private var interstitialImpressionTracking = false
    private var impressionMonitor: CreativeImpressionMonitor? = null

    /** iOS SKAdNetwork StoreKit ads flow and SKOverlay of the creative the ad server renders. */
    private val storeKitFlowHolder = lazy { org.prebid.mobile.internal.skadn.StoreKitAdsFlow() }
    internal val storeKitFlow: org.prebid.mobile.internal.skadn.StoreKitAdsFlow by storeKitFlowHolder

    /** Not for video, as on iOS. */
    internal fun startStoreKitAdsFlow(start: org.prebid.mobile.internal.skadn.StoreKitAdsFlow.() -> Unit) {
        if (config.adFormats.contains(AdFormat.VAST)) {
            PrebidLog.warn("SKAdNetwork", "SKAdNetwork StoreKit ads flow is not supported for video ads.")
            return
        }
        storeKitFlow.start()
    }

    /**
     * Reports the impression of the Prebid creative the ad server renders in [adView] (the GAM banner view):
     * the winning bid's `burl` is fired once its creative is on screen. Not for video.
     */
    public fun activatePrebidImpressionTracker(adView: PlatformView) {
        activateImpressionTracker(adView)
    }

    internal fun activateImpressionTracker(adView: Any) {
        impressionView = WeakRef(adView)
    }

    /** Same as [activatePrebidImpressionTracker] for interstitials: watches the next screen the app shows. */
    public fun activateInterstitialPrebidImpressionTracker() {
        interstitialImpressionTracking = true
    }

    internal fun trackImpression(info: BidInfo) {
        val payload = info.impression ?: return
        val inspector = PrebidMobile.services?.views ?: return
        val monitor = impressionMonitor ?: CreativeImpressionMonitor(inspector, ::fireAndForget, onImpression = { exposure ->
            config.events.emit(AdEventType.IMPRESSION, exposure = exposure)
        }).also { impressionMonitor = it }
        val isInterstitial = config.isAdType(AdFormat.INTERSTITIAL)
        when {
            isInterstitial && interstitialImpressionTracking -> monitor.trackInterstitial(payload)
            !isInterstitial -> impressionView?.get()?.let { monitor.trackBanner(it, payload) }
        }
    }

    private var refreshJob: Job? = null
    private var lastRequest: Pair<Any?, (BidInfo) -> Unit>? = null

    /** Seconds between automatic re-fetches, 0 to turn it off. Clamped to 30…120. */
    public var autoRefreshInterval: Int = 0
        set(value) {
            field = when {
                value < 0 -> { PrebidLog.error("AdUnit", "Auto refresh interval can't be negative"); return }
                value == 0 -> 0
                else -> value.coerceIn(PrebidMobile.AUTO_REFRESH_DELAY_MIN_SECONDS, PrebidMobile.AUTO_REFRESH_DELAY_MAX_SECONDS)
            }
        }

    /** Fetches bids. Swift: `try await adUnit.fetchDemand()`. */
    public suspend fun fetchDemand(): BidInfo {
        val info = BidFetcher.fetch(config)
        // Views are touched on the main thread only, and only when there is something to track.
        if (info.impression != null && (impressionView != null || interstitialImpressionTracking)) {
            withContext(PrebidMobile.callbackDispatcher) { trackImpression(info) }
        }
        return info
    }

    /** Fetches bids and calls [listener] on the main thread with the result and targeting keywords. */
    public fun fetchDemand(listener: OnFetchDemandResult) {
        start(null) { listener.onComplete(it) }
    }

    /**
     * Fetches bids and puts the targeting keywords into [adObject]: a GAM `AdManagerAdRequest`,
     * its `Builder`, an Android `Bundle`, an iOS `GAMRequest`, a `MutableMap<String, String>`,
     * or anything a registered [TargetingApplier] handles.
     */
    public fun fetchDemand(adObject: Any, listener: OnCompleteListener) {
        if (!TargetingApplication.supports(adObject)) {
            PrebidLog.error("AdUnit", "Unsupported ad object: ${adObject::class.simpleName}")
            PrebidMobile.scope.launch(PrebidMobile.callbackDispatcher) { listener.onComplete(ResultCode.INVALID_AD_OBJECT) }
            return
        }
        start(adObject) { listener.onComplete(it.resultCode) }
    }

    internal fun start(adObject: Any?, callback: (BidInfo) -> Unit) {
        refreshJob?.cancel()
        lastRequest = adObject to callback
        refreshJob = PrebidMobile.scope.launch {
            do {
                val info = BidFetcher.fetch(config)
                withContext(PrebidMobile.callbackDispatcher) {
                    if (adObject != null) {
                        TargetingApplication.apply(adObject, info.targetingKeywords)
                        // As Android's Util.saveCacheId: a Bundle or a MAX native loader also gets a native bid's
                        // local cache id, which NativeAdUnit.BUNDLE_KEY_CACHE_ID reads back.
                        info.localCacheId?.let { saveNativeCacheId(adObject, it) }
                    }
                    trackImpression(info)
                    callback(info)
                }
                val interval = autoRefreshInterval
                if (interval <= 0) break
                delay(interval * 1_000L)
                config.events.emit(AdEventType.REFRESH)
            } while (isActive)
        }
    }

    /** Android `fetchDemandBidInfo`: the same as [fetchDemand] with an [OnFetchDemandResult]. */
    @HiddenFromObjC
    public fun fetchDemandBidInfo(listener: OnFetchDemandResult) {
        fetchDemand(listener)
    }

    /**
     * Android `fetchDemandBidInfo(adObject, listener)`: as [fetchDemand] with [adObject], with the auction's [BidInfo]
     * (price, currency, creative id) instead of only the result code.
     */
    @HiddenFromObjC
    public fun fetchDemandBidInfo(adObject: Any, listener: OnFetchDemandResult) {
        if (!TargetingApplication.supports(adObject)) {
            PrebidLog.error("AdUnit", "Unsupported ad object: ${adObject::class.simpleName}")
            PrebidMobile.scope.launch(PrebidMobile.callbackDispatcher) {
                listener.onComplete(BidInfo(ResultCode.INVALID_AD_OBJECT, null, null, null, emptyMap()))
            }
            return
        }
        start(adObject) { listener.onComplete(it) }
    }

    public fun stopAutoRefresh() {
        refreshJob?.cancel()
        refreshJob = null
    }

    public fun resumeAutoRefresh() {
        val (adObject, callback) = lastRequest ?: return
        if (refreshJob?.isActive == true || autoRefreshInterval <= 0) return
        start(adObject, callback)
    }

    public fun destroy() {
        stopAutoRefresh()
        lastRequest = null
        impressionMonitor?.stop()
        impressionMonitor = null
        if (storeKitFlowHolder.isInitialized()) {
            storeKitFlow.stop()
            storeKitFlow.dismissOverlay()
        }
    }
}

@kotlin.native.ObjCName("BannerAdUnit", exact = true)
public class BannerAdUnit @JvmOverloads constructor(
    configId: String,
    width: Int,
    height: Int,
    formats: Set<AdUnitFormat> = setOf(AdUnitFormat.BANNER),
) : AdUnit(configId, formats.toAdFormats(interstitial = false)) {
    init {
        config.sizes += AdSize(width, height)
    }

    /** `BANNER`, `VIDEO` and / or `NATIVE`: the bids the ad unit asks for. */
    public var adFormats: Set<AdUnitFormat> = formats
        set(value) {
            field = value
            config.adFormats.clear()
            config.adFormats += value.toAdFormats(interstitial = false)
        }

    public val sizes: Set<AdSize> get() = config.sizes.toSet()

    public fun addAdditionalSize(width: Int, height: Int) {
        config.sizes += AdSize(width, height)
    }

    public var bannerParameters: BannerParameters?
        get() = config.bannerParameters
        set(value) { config.bannerParameters = value }

    /** `imp.video` settings. Swift: never nil, as natively (the `PrebidMobile` module). */
    // Its own selector: the `PrebidMobile` module's `videoParameters` takes the native one.
    @kotlin.native.ObjCName("kmpVideoParameters")
    @kotlin.native.ShouldRefineInSwift
    public var videoParameters: VideoParameters?
        get() = config.videoParameters
        set(value) { config.videoParameters = value }
}

@kotlin.native.ObjCName("InterstitialAdUnit", exact = true)
public class InterstitialAdUnit @JvmOverloads constructor(
    configId: String,
    formats: Set<AdUnitFormat> = setOf(AdUnitFormat.BANNER),
) : AdUnit(configId, formats.toAdFormats(interstitial = true)) {
    init {
        // As iOS's InterstitialAdUnit and Android's (but for its banner-only multiformat constructor): pos 7.
        config.adPosition = AdPosition.FULLSCREEN
        if (AdUnitFormat.VIDEO in formats) config.videoPlacement = Signals.Placement.Interstitial
    }

    /** `BANNER` and / or `VIDEO`: the bids the interstitial asks for. */
    public var adFormats: Set<AdUnitFormat> = formats
        set(value) {
            field = value
            config.adFormats.clear()
            config.adFormats += value.toAdFormats(interstitial = true)
            config.videoPlacement = if (AdUnitFormat.VIDEO in value) Signals.Placement.Interstitial else null
        }

    /** Smallest size, in percent of the screen, an interstitial creative may have. */
    public constructor(configId: String, minWidthPerc: Int, minHeightPerc: Int) : this(configId) {
        config.minSizePercentage = AdSize(minWidthPerc, minHeightPerc)
    }

    /** Smallest size, in percent of the screen, an interstitial creative may have (Android `setMinSizePercentage`). */
    @HiddenFromObjC
    public fun setMinSizePercentage(minWidthPerc: Int, minHeightPerc: Int) {
        config.minSizePercentage = AdSize(minWidthPerc, minHeightPerc)
    }

    public var bannerParameters: BannerParameters?
        get() = config.bannerParameters
        set(value) { config.bannerParameters = value }

    /** `imp.video` settings. Swift: never nil, as natively (the `PrebidMobile` module). */
    // Its own selector: the `PrebidMobile` module's `videoParameters` takes the native one.
    @kotlin.native.ObjCName("kmpVideoParameters")
    @kotlin.native.ShouldRefineInSwift
    public var videoParameters: VideoParameters?
        get() = config.videoParameters
        set(value) { config.videoParameters = value }
}

@kotlin.native.ObjCName("RewardedVideoAdUnit", exact = true)
public class RewardedVideoAdUnit(configId: String) :
    AdUnit(configId, setOf(AdFormat.VAST, AdFormat.INTERSTITIAL)) {
    init {
        config.isRewarded = true
        config.adPosition = AdPosition.FULLSCREEN
        config.videoPlacement = Signals.Placement.Interstitial
    }

    /** `imp.video` settings. Swift: never nil, as natively (the `PrebidMobile` module). */
    // Its own selector: the `PrebidMobile` module's `videoParameters` takes the native one.
    @kotlin.native.ObjCName("kmpVideoParameters")
    @kotlin.native.ShouldRefineInSwift
    public var videoParameters: VideoParameters?
        get() = config.videoParameters
        set(value) { config.videoParameters = value }
}

@kotlin.native.ObjCName("InstreamVideoAdUnit", "InStreamVideoAdUnit", exact = true)
public class InStreamVideoAdUnit(configId: String, width: Int, height: Int) : AdUnit(configId, setOf(AdFormat.VAST)) {
    init {
        config.sizes += AdSize(width, height)
        config.videoPlacement = Signals.Placement.InStream
    }

    /** `imp.video` settings. Swift: never nil, as natively (the `PrebidMobile` module). */
    // Its own selector: the `PrebidMobile` module's `videoParameters` takes the native one.
    @kotlin.native.ObjCName("kmpVideoParameters")
    @kotlin.native.ShouldRefineInSwift
    public var videoParameters: VideoParameters?
        get() = config.videoParameters
        set(value) { config.videoParameters = value }
}

@kotlin.native.ObjCName("NativeRequest", "NativeAdUnit", exact = true)
public class NativeAdUnit(configId: String) : AdUnit(configId, setOf(AdFormat.NATIVE)) {
    public val nativeParameters: NativeParameters = NativeParameters()

    init {
        config.nativeParameters = nativeParameters
    }

    /** Id of the winning bid in the SDK's local cache, valid until the bid expires. */
    public val nativeCacheId: String? get() = config.lastNativeCacheId

    /**
     * iOS `NativeRequest.getNativeRequestObject()`: the `imp.native` object this ad unit sends, `request` (the native
     * request as a JSON string) and `ver`, for an ad server of the app's own. Never null; nullable as on iOS.
     */
    @Suppress("UNCHECKED_CAST")
    public fun getNativeRequestObject(): Map<String, Any?>? =
        nativeParameters.toImpNativeJson(PrebidMobile.shouldAssignNativeAssetID).toPlain() as? Map<String, Any?>

    // region prebid-mobile-android names: shortcuts to [nativeParameters]

    public fun addAsset(asset: NativeAsset): Unit = nativeParameters.addAsset(asset)
    public fun addEventTracker(tracker: NativeEventTracker): Unit = nativeParameters.addEventTracker(tracker)

    @HiddenFromObjC public fun setContextType(type: NativeParameters.ContextType?) { nativeParameters.contextType = type }
    @HiddenFromObjC public fun setContextSubType(type: NativeParameters.ContextSubtype?) { nativeParameters.contextSubtype = type }
    @HiddenFromObjC public fun setPlacementType(type: NativeParameters.PlacementType?) { nativeParameters.placementType = type }
    @HiddenFromObjC public fun setPlacementCount(count: Int) { nativeParameters.placementCount = count }
    @HiddenFromObjC public fun setSeq(seq: Int) { nativeParameters.seq = seq }
    @HiddenFromObjC public fun setAUrlSupport(support: Boolean) { nativeParameters.aUrlSupport = support }
    @HiddenFromObjC public fun setDUrlSupport(support: Boolean) { nativeParameters.dUrlSupport = support }
    @HiddenFromObjC public fun setPrivacy(privacy: Boolean) { nativeParameters.privacy = privacy }
    @HiddenFromObjC public fun setExt(ext: Map<String, Any?>?) { nativeParameters.ext = ext }

    public companion object {
        /** Android `NativeAdUnit.BUNDLE_KEY_CACHE_ID`: the key of the cache id in a `Bundle` ad object. */
        @HiddenFromObjC public const val BUNDLE_KEY_CACHE_ID: String = "NativeAdUnitCacheId"
    }

    // endregion
}

private fun Set<AdUnitFormat>.toAdFormats(interstitial: Boolean): Set<AdFormat> = buildSet {
    if (interstitial) add(AdFormat.INTERSTITIAL)
    for (format in this@toAdFormats) {
        when (format) {
            // An interstitial's banner imp comes from INTERSTITIAL, sized by minSizePercentage, as on Android.
            AdUnitFormat.BANNER -> if (!interstitial) add(AdFormat.BANNER)
            AdUnitFormat.VIDEO -> add(AdFormat.VAST)
            AdUnitFormat.NATIVE -> add(AdFormat.NATIVE)
        }
    }
}
