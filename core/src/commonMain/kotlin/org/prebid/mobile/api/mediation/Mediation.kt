@file:OptIn(ExperimentalObjCRefinement::class)

package org.prebid.mobile.api.mediation

import org.prebid.mobile.*

import kotlin.experimental.ExperimentalObjCRefinement
import kotlin.native.HiddenFromObjC
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.prebid.mobile.internal.AdFormat
import org.prebid.mobile.internal.AdUnitConfig
import org.prebid.mobile.internal.Bid
import org.prebid.mobile.internal.BidFetcher
import org.prebid.mobile.internal.PrebidException
import org.prebid.mobile.internal.PrebidJson
import org.prebid.mobile.internal.PrebidLog
import org.prebid.mobile.internal.platformIsIos
import org.prebid.mobile.api.data.FetchDemandResult
import org.prebid.mobile.api.mediation.listeners.OnFetchCompleteListener
import org.prebid.mobile.api.original.OnFetchDemandResult
import org.prebid.mobile.internal.rendering.ButtonLayout
import org.prebid.mobile.internal.rendering.VideoEnd
import org.prebid.mobile.internal.rendering.VideoOptions
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Where a mediation ad unit leaves its bid for the Prebid adapter of a mediation SDK (AdMob, MAX): the platform
 * "mediation utils" classes implement it around the SDK's request object. Called on the main thread.
 */
@kotlin.native.ObjCName("PrebidMediationDelegate", exact = true)
public interface PrebidMediationDelegate {
    /**
     * Stores [responseId] where the adapter will find it (AdMob network extras, MAX local extra parameters), with
     * the winning bid's [keywords].
     */
    public fun setResponseToLocalExtras(responseId: String, keywords: Map<String, String>)

    /** Keywords of the new bid, for SDKs that target with them. */
    public fun handleKeywordsUpdate(keywords: Map<String, String>)

    /** False while the mediation SDK's ad view is off screen: a banner then skips that refresh. */
    public fun canPerformRefresh(): Boolean
}

/**
 * Base of the mediation ad units (Android `org.prebid.mobile.api.mediation`, iOS `MediationBaseAdUnit`): they run the
 * Prebid auction and leave the winning bid for the mediation SDK's Prebid adapter, which renders it when the
 * mediation waterfall picks the Prebid line item.
 */
public abstract class MediationBaseAdUnit internal constructor(
    configId: String,
    formats: Set<AdFormat>,
    internal val delegate: PrebidMediationDelegate,
) {
    internal val config = AdUnitConfig(configId, formats.toMutableSet()).apply {
        isOriginalAdUnit = false
        isMediation = true
    }
    private var job: Job? = null

    /** A fetch has started and not yet called back. Read and written on the main thread. */
    @kotlin.concurrent.Volatile private var fetchInFlight = false
    private var lastListener: OnFetchCompleteListener? = null
    private var lastBidInfoListener: OnFetchDemandResult? = null

    public val configId: String get() = config.configId

    /** The adapter side: the AdMob or MAX utils that receive the bid's keywords. */
    public val mediationDelegate: PrebidMediationDelegate get() = delegate

    public var gpid: String?
        get() = config.gpid
        set(value) { config.gpid = value }

    public var pbAdSlot: String?
        get() = config.pbAdSlot
        set(value) { config.pbAdSlot = value }

    public var impOrtbConfig: String?
        get() = config.impOrtbConfig
        set(value) { config.impOrtbConfig = value }

    public var globalOrtbConfig: String?
        get() = config.globalOrtbConfig
        set(value) { config.globalOrtbConfig = value }

    /** `imp.video` settings for video bids. Swift: never nil, as natively (the `PrebidMobile` module). */
    // Its own selector: the `PrebidMobile` module's `videoParameters` takes the native one.
    @kotlin.native.ObjCName("kmpVideoParameters")
    @kotlin.native.ShouldRefineInSwift
    public var videoParameters: VideoParameters?
        get() = config.videoParameters
        set(value) { config.videoParameters = value }

    public var adPosition: AdPosition
        get() = config.adPosition
        set(value) { config.adPosition = value }

    /** `imp.banner` settings (`api`) for display bids. */
    public var bannerParameters: BannerParameters?
        get() = config.bannerParameters
        set(value) { config.bannerParameters = value }

    internal open val refreshSeconds: Int get() = 0
    internal open fun videoOptions(): VideoOptions? = null

    /**
     * Runs the auction and stores the winning bid for the adapter (through the delegate), then calls [listener] on
     * the main thread: load the mediation SDK's ad there. A banner does this again at each refresh.
     */
    public fun fetchDemand(listener: OnFetchCompleteListener) {
        lastListener = listener
        lastBidInfoListener = null
        run { result, _ -> listener.onComplete(result) }
    }

    /** As [fetchDemand], with the auction's [BidInfo] (Android `fetchDemandBidInfo`). */
    public fun fetchDemandBidInfo(listener: OnFetchDemandResult) {
        lastBidInfoListener = listener
        lastListener = null
        run { _, info -> listener.onComplete(info) }
    }

    /** iOS full-screen ad units keep a running fetch and answer a second one at once, as the native SDK does. */
    internal open val rejectsOverlappingFetch: Boolean get() = false

    private fun run(complete: (FetchDemandResult, BidInfo) -> Unit) {
        if (rejectsOverlappingFetch && fetchInFlight) {
            PrebidLog.warn("MediationAdUnit", "The previous fetch for this ad unit has not completed yet: this call completes with PREVIOUS_FETCH_NOT_COMPLETED.")
            val info = BidInfo(ResultCode.PREVIOUS_FETCH_NOT_COMPLETED, null, null, null, emptyMap())
            PrebidMobile.scope.launch(PrebidMobile.callbackDispatcher) { complete(FetchDemandResult.fromResultCode(info.resultCode), info) }
            return
        }
        fetchInFlight = true
        job?.cancel()
        job = PrebidMobile.scope.launch {
            var first = true
            do {
                if (!first) {
                    delay(refreshSeconds * 1_000L)
                    if (!withContext(PrebidMobile.callbackDispatcher) { refreshAllowed() }) continue
                }
                first = false
                val result = fetchOnce()
                withContext(PrebidMobile.callbackDispatcher) {
                    fetchInFlight = false
                    result.bid?.let {
                        delegate.handleKeywordsUpdate(it.targeting)
                        delegate.setResponseToLocalExtras(it.responseId, it.targeting)
                    }
                    complete(FetchDemandResult.fromResultCode(result.info.resultCode), result.info)
                }
            } while (isActive && refreshSeconds > 0)
        }
    }

    internal open fun refreshAllowed(): Boolean = true

    private class Fetched(val info: BidInfo, val bid: MediationBid?)

    private suspend fun fetchOnce(): Fetched = try {
        val response = BidFetcher.auction(config)
        val bid = response.winningBid ?: throw PrebidException(ResultCode.NO_BIDS, "No winning bid.")
        val stored = MediationBid(bid, config.snapshot(), videoOptions())
        PrebidMediation.store(stored)
        Fetched(BidFetcher.toBidInfo(config, response), stored)
    } catch (e: PrebidException) {
        PrebidLog.warn("MediationAdUnit", "No bid for the mediation SDK (${e.resultCode}): ${e.message}")
        Fetched(BidInfo(e.resultCode, null, null, null, emptyMap()), null)
    }

    public fun stopRefresh() {
        job?.cancel()
        job = null
        fetchInFlight = false
    }

    /** Starts the refresh again after [stopRefresh]. */
    public fun resumeRefresh() {
        if (job?.isActive == true || refreshSeconds <= 0) return
        lastListener?.let { return fetchDemand(it) }
        lastBidInfoListener?.let { fetchDemandBidInfo(it) }
    }

    public open fun destroy() {
        stopRefresh()
        lastListener = null
        lastBidInfoListener = null
    }
}

/** A banner (and optionally video) ad unit for AdMob / MAX mediation: Android and iOS `MediationBannerAdUnit`. */
@kotlin.native.ObjCName("MediationBannerAdUnit", exact = true)
public class MediationBannerAdUnit(
    configId: String,
    adSize: AdSize,
    delegate: PrebidMediationDelegate,
) : MediationBaseAdUnit(configId, setOf(AdFormat.BANNER), delegate) {
    /** Android `MediationBannerAdUnit(context, configId, size, mediationDelegate)`. */
    public constructor(context: PlatformContext?, configId: String, adSize: AdSize, delegate: PrebidMediationDelegate) :
        this(configId, adSize, delegate)

    init {
        config.sizes += adSize
        config.videoPlacement = Signals.Placement.InBanner
    }

    private var adFailed = false

    /** Seconds between refreshes, 30 to 120; 0 turns refresh off. 30 by default, as in the native SDKs. */
    public var refreshIntervalSeconds: Int = PrebidMobile.AUTO_REFRESH_DELAY_MIN_SECONDS
        set(value) {
            field = if (value <= 0) 0 else value.coerceIn(PrebidMobile.AUTO_REFRESH_DELAY_MIN_SECONDS, PrebidMobile.AUTO_REFRESH_DELAY_MAX_SECONDS)
        }

    /** Android `setRefreshInterval(seconds)`: sets [refreshIntervalSeconds]. */
    @HiddenFromObjC
    public fun setRefreshInterval(seconds: Int) { refreshIntervalSeconds = seconds }

    override val refreshSeconds: Int get() = refreshIntervalSeconds

    /** `BANNER` and / or `VIDEO`. */
    public var adUnitFormats: Set<AdUnitFormat>
        get() = buildSet {
            if (config.isAdType(AdFormat.BANNER)) add(AdUnitFormat.BANNER)
            if (config.isAdType(AdFormat.VAST)) add(AdUnitFormat.VIDEO)
        }
        set(value) {
            if (value.isEmpty()) return PrebidLog.warn("MediationAdUnit", "Ad unit formats must contain at least one item.")
            config.adFormats.clear()
            if (AdUnitFormat.BANNER in value) config.adFormats += AdFormat.BANNER
            if (AdUnitFormat.VIDEO in value) config.adFormats += AdFormat.VAST
        }

    /** A video bid plays muted (the default) or with sound, in the adapter's `BannerView`. */
    public var isMuted: Boolean = true

    /** A video bid shows its sound button (the default). */
    public var isSoundButtonVisible: Boolean = true

    // region prebid-mobile-android names
    @HiddenFromObjC public fun setIsMuted(isMuted: Boolean) { this.isMuted = isMuted }
    @HiddenFromObjC public fun setIsSoundButtonVisible(visible: Boolean) { isSoundButtonVisible = visible }
    @HiddenFromObjC public fun addAdditionalSizes(vararg sizes: AdSize) { config.sizes += sizes }
    // endregion

    public fun addAdditionalSizes(sizes: List<AdSize>) {
        config.sizes += sizes
    }

    /** The sizes added to the primary one. */
    @kotlin.native.ObjCName("kmpAdditionalSizes", swiftName = "additionalSizes")
    @kotlin.native.ShouldRefineInSwift
    public val additionalSizes: List<AdSize> get() = config.sizes.drop(1)

    /** The mediation SDK's ad failed: the next refresh happens even if the ad view is off screen. */
    public fun onAdFailed() {
        adFailed = true
    }

    override fun refreshAllowed(): Boolean {
        if (adFailed) {
            adFailed = false
            return true
        }
        return delegate.canPerformRefresh()
    }

    override fun videoOptions(): VideoOptions = VideoOptions(
        InterstitialController.DEFAULT_SKIP_DELAY_SECONDS, isMuted, isSoundButtonVisible,
        ButtonLayout(0.0, Position.TOP_RIGHT), ButtonLayout(0.0, Position.TOP_RIGHT),
    )
}

/** What the full-screen mediation ad units share (Android `MediationBaseFullScreenAdUnit`): video and button settings. */
@kotlin.native.ObjCName("MediationBaseInterstitialAdUnit", "MediationBaseFullScreenAdUnit", exact = true)
public abstract class MediationBaseFullScreenAdUnit internal constructor(
    configId: String,
    formats: Set<AdFormat>,
    delegate: PrebidMediationDelegate,
) : MediationBaseAdUnit(configId, formats, delegate) {
    init {
        config.adPosition = AdPosition.FULLSCREEN
    }

    /** Seconds before a video can be skipped when its VAST has no `skipoffset`. */
    public var skipDelaySeconds: Int = InterstitialController.DEFAULT_SKIP_DELAY_SECONDS
    public var isMuted: Boolean = false
    public var isSoundButtonVisible: Boolean = false
    public var closeButtonArea: Double = 0.0
    public var closeButtonPosition: Position = Position.TOP_RIGHT
    public var skipButtonArea: Double = 0.0
    public var skipButtonPosition: Position = Position.TOP_RIGHT

    internal open val isRewardedUnit: Boolean get() = false
    override val rejectsOverlappingFetch: Boolean get() = platformIsIos
    internal var videoEnd: VideoEnd = VideoEnd.DEFAULT
    private var progressIndicatorOverride: Boolean? = null

    /** The countdown ring of the video (iOS); by default shown on rewarded ads on iOS. */
    public var isVideoProgressIndicatorVisible: Boolean
        get() = progressIndicatorOverride ?: VideoEnd.defaultProgressIndicator(isRewardedUnit)
        set(value) { progressIndicatorOverride = value }

    /** Longest video accepted, in seconds; a longer VAST ad fails to load. Default 3600, as on Android. */
    public var maxVideoDuration: Int
        get() = config.maxVideoDurationSeconds ?: InterstitialController.DEFAULT_MAX_VIDEO_DURATION_SECONDS
        set(value) { config.maxVideoDurationSeconds = value }

    // region prebid-mobile-android names
    @HiddenFromObjC public fun setIsMuted(isMuted: Boolean) { this.isMuted = isMuted }
    @HiddenFromObjC public fun setIsSoundButtonVisible(visible: Boolean) { isSoundButtonVisible = visible }
    @HiddenFromObjC public fun setSkipDelay(seconds: Int) { skipDelaySeconds = seconds }
    // endregion

    override fun videoOptions(): VideoOptions = VideoOptions(
        skipDelaySeconds, isMuted, isSoundButtonVisible,
        ButtonLayout(closeButtonArea, closeButtonPosition), ButtonLayout(skipButtonArea, skipButtonPosition),
        videoEnd, progressIndicatorOverride,
    )
}

/** Interstitial (display and / or video) for AdMob / MAX mediation. */
@kotlin.native.ObjCName("MediationInterstitialAdUnit", exact = true)
public class MediationInterstitialAdUnit(
    configId: String,
    formats: Set<AdUnitFormat>,
    delegate: PrebidMediationDelegate,
) : MediationBaseFullScreenAdUnit(configId, setOf(AdFormat.INTERSTITIAL), delegate) {
    /** Android `MediationInterstitialAdUnit(context, configId, adUnitFormats, mediationDelegate)`. */
    public constructor(context: PlatformContext?, configId: String, formats: Set<AdUnitFormat>, delegate: PrebidMediationDelegate) :
        this(configId, formats, delegate)

    /** Android `MediationInterstitialAdUnit(context, configId, minSizePercentage, mediationDelegate)`: banner and video. */
    public constructor(context: PlatformContext?, configId: String, minSizePercentage: AdSize?, delegate: PrebidMediationDelegate) :
        this(configId, setOf(AdUnitFormat.BANNER, AdUnitFormat.VIDEO), delegate) {
        this.minSizePercentage = minSizePercentage
    }

    init {
        if (AdUnitFormat.VIDEO in formats) config.adFormats += AdFormat.VAST
    }

    /** `BANNER` and / or `VIDEO`: the bids the interstitial asks for. */
    public var adUnitFormats: Set<AdUnitFormat>
        get() = buildSet {
            add(AdUnitFormat.BANNER)
            if (AdFormat.VAST in config.adFormats) add(AdUnitFormat.VIDEO)
        }
        set(value) {
            if (AdUnitFormat.VIDEO in value) config.adFormats += AdFormat.VAST else config.adFormats -= AdFormat.VAST
        }

    /**
     * True closes the interstitial when its video ends; false offers Watch Again. Unset, the close button shows, on
     * both platforms, as the Android SDK does.
     */
    public var isAutoCloseOnCompletionEnabled: Boolean
        get() = videoEnd.autoCloses
        set(value) { videoEnd = VideoEnd.of(value) }

    /**
     * iOS `additionalSizes`: the display sizes the interstitial accepts, sent in `imp.banner.format`. When there
     * are any, [minSizePercentage] isn't sent, as on iOS.
     */
    @kotlin.native.ObjCName("kmpAdditionalSizes", swiftName = "additionalSizes")
    @kotlin.native.ShouldRefineInSwift
    public var additionalSizes: List<AdSize>
        get() = config.interstitialSizes.toList()
        set(value) {
            config.interstitialSizes.clear()
            config.interstitialSizes += value
        }

    /** Smallest size, in percent of the screen, a display creative may have. */
    public var minSizePercentage: AdSize?
        get() = config.minSizePercentage
        set(value) { config.minSizePercentage = value }

    @HiddenFromObjC
    public fun setMinSizePercentage(minWidthPerc: Int, minHeightPerc: Int) {
        minSizePercentage = AdSize(minWidthPerc, minHeightPerc)
    }
}

/** Rewarded ad for AdMob / MAX mediation (Android `MediationRewardedVideoAdUnit`, iOS `MediationRewardedAdUnit`). */
@kotlin.native.ObjCName("MediationRewardedAdUnit", exact = true)
public open class MediationRewardedAdUnit(
    configId: String,
    delegate: PrebidMediationDelegate,
) : MediationBaseFullScreenAdUnit(configId, setOf(AdFormat.INTERSTITIAL, AdFormat.VAST), delegate) {
    override val isRewardedUnit: Boolean get() = true

    init {
        config.isRewarded = true
    }
}

/**
 * A winning bid a mediation ad unit left for its adapter. The adapter takes it with [PrebidMediation.takeBid] and
 * renders it with the `BannerView`, `InterstitialRenderingAdUnit` or `RewardedAdUnit` made from it.
 */
public class MediationBid internal constructor(
    internal val bid: Bid,
    internal val config: AdUnitConfig,
    internal val videoOptions: VideoOptions?,
) {
    @OptIn(ExperimentalUuidApi::class)
    public val responseId: String = Uuid.random().toString()

    /** The winning bid's keywords, which the mediation line item's server parameters must match. */
    public val targeting: Map<String, String> get() = bid.targeting

    public val price: Double? get() = bid.price

    internal val stored: TimeMark = TimeSource.Monotonic.markNow()
}

/** Why [PrebidMediation.takeBid] has no bid: the adapter reports it to the mediation SDK. */
public enum class MediationError {
    /** The request's extras have no response id: `fetchDemand` didn't run, or the delegate didn't store it. */
    EMPTY_RESPONSE_ID,

    /** No bid is stored for the response id (used already, expired or never stored). */
    NO_RESPONSE,

    /** The bid's keywords don't match the line item's server parameters: another Prebid line item won. */
    PARAMETERS_DO_NOT_MATCH,
}

/** The answer of [PrebidMediation.takeBid]: [bid], or the [error] that kept it. */
public class MediationBidResult internal constructor(public val bid: MediationBid?, public val error: MediationError?) {
    override fun toString(): String = "MediationBidResult(bid=${bid?.responseId}, error=$error)"
}

/**
 * The shared half of the mediation adapters (Android `BidResponseCache` + `ParametersMatcher`): bids stored by the
 * mediation ad units, at most [MAX_SIZE] for one minute each, and the server-parameter check.
 */
public object PrebidMediation {
    public const val MAX_SIZE: Int = 20
    private val lifetime = 1.minutes
    private val bids = LinkedHashMap<String, MediationBid>()

    internal fun store(bid: MediationBid) = synchronized {
        trim()
        if (bids.size >= MAX_SIZE) bids.remove(bids.keys.first())
        bids[bid.responseId] = bid
    }

    /** The keywords of the bid stored under [responseId], without taking it. */
    public fun keywords(responseId: String): Map<String, String>? = synchronized { trim(); bids[responseId]?.targeting }

    /**
     * Takes the bid stored under [responseId] if every key of the mediation line item's [serverParameters] has the
     * same value in its keywords (Android `ParametersMatcher.doParametersMatch`). A taken bid is removed.
     */
    public fun takeBid(responseId: String?, serverParameters: Map<String, String>?): MediationBidResult = synchronized {
        trim()
        if (responseId.isNullOrEmpty()) return@synchronized MediationBidResult(null, MediationError.EMPTY_RESPONSE_ID)
        val bid = bids[responseId] ?: return@synchronized MediationBidResult(null, MediationError.NO_RESPONSE)
        if (!parametersMatch(serverParameters, bid.targeting)) {
            return@synchronized MediationBidResult(null, MediationError.PARAMETERS_DO_NOT_MATCH)
        }
        bids.remove(responseId)
        MediationBidResult(bid, null)
    }

    /** Every server parameter is in [keywords] with the same value; no parameters never match. */
    public fun parametersMatch(serverParameters: Map<String, String>?, keywords: Map<String, String>?): Boolean {
        if (serverParameters.isNullOrEmpty() || keywords == null) return false
        return serverParameters.all { (key, value) -> keywords[key] == value }
    }

    /**
     * The native ad saved under [cacheId], for a Prebid native adapter, or for an app reading
     * `NativeAdUnit.BUNDLE_KEY_CACHE_ID` from the `Bundle` it passed to `fetchDemand`. As Android's
     * `NativeAdProvider.getNativeAd`, its win is reported: [org.prebid.mobile.PrebidNativeAd.create] sends it. Null when
     * it expired or isn't there.
     */
    public fun nativeAd(cacheId: String?): org.prebid.mobile.PrebidNativeAd? =
        cacheId?.let { org.prebid.mobile.PrebidNativeAd.create(it) }

    /** AdMob's `parameter` server parameter: a JSON object of keywords. Null when it isn't one. */
    public fun parseServerParameters(json: String?): Map<String, String>? {
        if (json.isNullOrBlank()) return null
        val obj = runCatching { PrebidJson.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return null
        return obj.mapNotNull { (key, value) -> (value as? JsonPrimitive)?.contentOrNull?.let { key to it } }.toMap()
    }

    /** True when [view] (the mediation SDK's ad view) is on screen: for [PrebidMediationDelegate.canPerformRefresh]. */
    public fun isOnScreen(view: Any): Boolean = (PrebidMobile.services?.views?.exposure(view) ?: 0.0) > 0.0

    internal fun clear() = synchronized { bids.clear() }

    private fun trim() {
        bids.entries.removeAll { it.value.stored.elapsedNow() > lifetime }
    }

    private val lock = org.prebid.mobile.internal.SimpleLock()
    private inline fun <T> synchronized(block: () -> T): T {
        lock.lock()
        try {
            return block()
        } finally {
            lock.unlock()
        }
    }
}

/** A copy of the rendering settings, so later changes to the mediation ad unit don't touch a stored bid. */
internal fun AdUnitConfig.snapshot(): AdUnitConfig = AdUnitConfig(configId, adFormats.toMutableSet()).also {
    it.sizes += sizes
    it.isRewarded = isRewarded
    it.adPosition = adPosition
    it.videoPlacement = videoPlacement
    it.videoParameters = videoParameters
    it.supportSKOverlay = supportSKOverlay
    it.maxVideoDurationSeconds = maxVideoDurationSeconds
    it.minSizePercentage = minSizePercentage
    it.isOriginalAdUnit = false
    it.isMediation = isMediation
    it.eventUnitId = eventUnitId
    it.auctionId = auctionId
}
