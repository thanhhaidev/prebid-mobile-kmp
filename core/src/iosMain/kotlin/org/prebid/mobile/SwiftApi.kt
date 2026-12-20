package org.prebid.mobile

import kotlinx.coroutines.launch
import org.prebid.mobile.internal.PrebidLog
import org.prebid.mobile.internal.TargetingApplication

/*
 * Closure-based variants for Swift. Kotlin `fun interface` listeners are exported as Objective-C
 * protocols, which Swift can't satisfy with a closure. These extensions are exported as
 * Objective-C categories, so they read as methods in Swift:
 *
 *     PrebidMobile.shared.initializeSdk { status in ... }
 *     adUnit.fetchDemand(adObject: gamRequest) { resultCode in ... }
 *     adUnit.fetchDemandBidInfo { bidInfo in ... }
 *     prebidAdUnit.fetchDemandBidInfo(request: request) { bidInfo in ... }
 *
 * Names ending in a `completion` closure get an `async` twin in Swift, so these must not share a name
 * with a Kotlin `suspend` function (`fetchDemand()`, `fetchDemand(request:)`).
 */

public fun PrebidMobile.initializeSdk(completion: ((InitializationStatus) -> Unit)?) {
    initializeSdk(null, completion?.let { c -> SdkInitializationListener { c(it) } })
}

public fun AdUnit.fetchDemand(adObject: Any, completion: (ResultCode) -> Unit) {
    fetchDemand(adObject, OnCompleteListener { completion(it) })
}

public fun AdUnit.fetchDemandBidInfo(completion: (BidInfo) -> Unit) {
    fetchDemand(OnFetchDemandResult { completion(it) })
}

/** Like `fetchDemand(adObject:completion:)`, with the whole [BidInfo] (iOS `fetchDemandBidInfo(adObject:completion:)`). */
public fun AdUnit.fetchDemandBidInfo(adObject: Any, completion: (BidInfo) -> Unit) {
    if (!TargetingApplication.supports(adObject)) {
        PrebidLog.error("AdUnit", "Unsupported ad object: ${adObject::class.simpleName}")
        val info = BidInfo(ResultCode.INVALID_AD_OBJECT, null, null, null, emptyMap())
        PrebidMobile.scope.launch(PrebidMobile.callbackDispatcher) { completion(info) }
        return
    }
    start(adObject) { completion(it) }
}

public fun PrebidAdUnit.fetchDemandBidInfo(request: PrebidRequest, completion: (BidInfo) -> Unit) {
    fetchDemand(request, OnFetchDemandResult { completion(it) })
}

public fun PrebidAdUnit.fetchDemand(adObject: Any, request: PrebidRequest, completion: (BidInfo) -> Unit) {
    fetchDemand(adObject, request, OnFetchDemandResult { completion(it) })
}

/**
 * `mediationAdUnit.fetchDemand { resultCode in ... }`, with the auction's own code, as on iOS (the Android
 * `FetchDemandResult` has fewer).
 */
public fun MediationBaseAdUnit.fetchDemand(completion: (ResultCode) -> Unit) {
    fetchDemandBidInfo(OnFetchDemandResult { completion(it.resultCode) })
}

/** For `IMAUtils.generateInstreamUriForGAM` of the `PrebidMobile` Swift module, which checks [sizes] isn't empty. */
@OptIn(kotlin.experimental.ExperimentalObjCRefinement::class)
@kotlin.native.ShouldRefineInSwift
public fun gamInStreamUri(adUnitId: String, sizes: List<String>, customKeywords: Map<String, String>?): String =
    InStreamGam.iosUri(adUnitId, sizes, customKeywords)

/** For `BannerParameters.adSizes` of the `PrebidMobile` Swift module: the sizes in the order given (a Swift `Set` has none). */
@OptIn(kotlin.experimental.ExperimentalObjCRefinement::class)
@kotlin.native.ShouldRefineInSwift
public var BannerParameters.adSizeList: List<AdSize>?
    get() = adSizes?.toList()
    set(value) { adSizes = value?.let { LinkedHashSet(it) } }
