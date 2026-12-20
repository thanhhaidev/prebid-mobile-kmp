@file:OptIn(ExperimentalObjCRefinement::class)

package org.prebid.mobile.api.mediation

import kotlin.experimental.ExperimentalObjCRefinement
import kotlin.native.HiddenFromObjC
import kotlinx.coroutines.launch
import org.prebid.mobile.BidInfo
import org.prebid.mobile.NativeAdUnit
import org.prebid.mobile.NativeAsset
import org.prebid.mobile.NativeEventTracker
import org.prebid.mobile.NativeParameters
import org.prebid.mobile.PrebidMobile
import org.prebid.mobile.ResultCode
import org.prebid.mobile.api.data.FetchDemandResult
import org.prebid.mobile.api.mediation.listeners.OnFetchCompleteListener
import org.prebid.mobile.api.original.OnFetchDemandResult
import org.prebid.mobile.internal.PrebidLog
import org.prebid.mobile.internal.platformIsIos
import org.prebid.mobile.internal.TargetingApplication

/**
 * A native ad unit for AdMob / MAX mediation (Android and iOS `MediationNativeAdUnit`). It runs the Prebid auction
 * and leaves the winning native bid's keywords and cache id for the mediation SDK's request; the Prebid native
 * adapter then reads the ad back with `PrebidNativeAd.create`.
 */
@kotlin.native.ObjCName("MediationNativeAdUnit", exact = true)
public class MediationNativeAdUnit private constructor(
    configId: String,
    private val adObject: Any?,
    private val delegate: PrebidMediationDelegate?,
) {
    /**
     * Android: [adObject] is the AdMob network extras `Bundle` (for `PrebidNativeAdapter`) or AppLovin's
     * `MaxNativeAdLoader`, or anything a registered `TargetingApplier` handles.
     */
    public constructor(configId: String, adObject: Any) : this(configId, adObject, null)

    /** iOS: [mediationDelegate] is an `AdMobMediationNativeUtils` / `MAXMediationNativeUtils`. */
    public constructor(configId: String, mediationDelegate: PrebidMediationDelegate) : this(configId, null, mediationDelegate)

    /** The ad unit that runs the auction (iOS `nativeAdUnit`). */
    public val nativeAdUnit: NativeAdUnit = NativeAdUnit(configId)

    /** OpenRTB JSON merged into the request's `imp`. */
    public var impOrtbConfig: String?
        get() = nativeAdUnit.impOrtbConfig
        set(value) { nativeAdUnit.impOrtbConfig = value }

    /** OpenRTB JSON merged into the whole request. */
    public var globalOrtbConfig: String?
        get() = nativeAdUnit.globalOrtbConfig
        set(value) { nativeAdUnit.globalOrtbConfig = value }

    /** The native request; also reachable through the Android shortcuts below. */
    public val nativeParameters: NativeParameters get() = nativeAdUnit.nativeParameters

    /** Runs the auction, then calls [listener] on the main thread: load the mediation SDK's native ad there. */
    public fun fetchDemand(listener: OnFetchCompleteListener) {
        run { info -> listener.onComplete(FetchDemandResult.fromResultCode(info.resultCode)) }
    }

    /** As [fetchDemand], with the auction's [BidInfo]. */
    public fun fetchDemandBidInfo(listener: OnFetchDemandResult) {
        run { info -> listener.onComplete(info) }
    }

    /** iOS: a fetch has started and not yet called back (main thread). */
    @kotlin.concurrent.Volatile private var fetchInFlight = false

    private fun run(complete: (BidInfo) -> Unit) {
        if (platformIsIos && fetchInFlight) {
            // As the native iOS SDK: the running fetch goes on, this one ends at once.
            PrebidLog.warn(TAG, "The previous bid request is still in progress.")
            PrebidMobile.scope.launch(PrebidMobile.callbackDispatcher) {
                complete(BidInfo(ResultCode.PREVIOUS_FETCH_NOT_COMPLETED, null, null, null, emptyMap()))
            }
            return
        }
        if (adObject != null && !TargetingApplication.supports(adObject)) {
            PrebidLog.error(TAG, "Unsupported ad object: ${adObject::class.simpleName}")
            PrebidMobile.scope.launch(PrebidMobile.callbackDispatcher) {
                complete(BidInfo(ResultCode.INVALID_AD_OBJECT, null, null, null, emptyMap()))
            }
            return
        }
        fetchInFlight = true
        nativeAdUnit.start(adObject) { info ->
            fetchInFlight = false
            val keywords = info.targetingKeywords.orEmpty()
            val cacheId = info.localCacheId
            delegate?.let { d ->
                d.handleKeywordsUpdate(keywords)
                if (cacheId != null) d.setResponseToLocalExtras(cacheId, keywords)
            }
            complete(info)
        }
    }

    public fun destroy() {
        nativeAdUnit.stopAutoRefresh()
        fetchInFlight = false
    }

    // region prebid-mobile-android names: shortcuts to [nativeParameters]
    public fun addAsset(asset: NativeAsset): Unit = nativeAdUnit.addAsset(asset)
    public fun addEventTracker(tracker: NativeEventTracker): Unit = nativeAdUnit.addEventTracker(tracker)
    @HiddenFromObjC public fun setContextType(type: NativeParameters.ContextType?) { nativeAdUnit.setContextType(type) }
    @HiddenFromObjC public fun setContextSubType(type: NativeParameters.ContextSubtype?) { nativeAdUnit.setContextSubType(type) }
    @HiddenFromObjC public fun setPlacementType(type: NativeParameters.PlacementType?) { nativeAdUnit.setPlacementType(type) }
    @HiddenFromObjC public fun setPlacementCount(count: Int) { nativeAdUnit.setPlacementCount(count) }
    @HiddenFromObjC public fun setSeq(seq: Int) { nativeAdUnit.setSeq(seq) }
    @HiddenFromObjC public fun setAUrlSupport(support: Boolean) { nativeAdUnit.setAUrlSupport(support) }
    @HiddenFromObjC public fun setDUrlSupport(support: Boolean) { nativeAdUnit.setDUrlSupport(support) }
    @HiddenFromObjC public fun setPrivacy(privacy: Boolean) { nativeAdUnit.setPrivacy(privacy) }
    @HiddenFromObjC public fun setExt(ext: Map<String, Any?>?) { nativeAdUnit.setExt(ext) }
    // endregion

    private companion object {
        const val TAG = "MediationNativeAdUnit"
    }
}
