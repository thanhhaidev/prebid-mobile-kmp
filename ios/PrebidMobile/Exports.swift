// The `PrebidMobile` Swift module: Prebid Mobile KMP under the names of the native iOS SDK (prebid-mobile-ios), so
// code written for it compiles after swapping the package. `import PrebidMobile` gives the whole KMP API too.
//
// Kotlin types keep their Kotlin names (`PrebidMobile`, `TargetingParams`, `NativeAdUnit`...); the iOS names are
// type aliases of them, and the iOS-only members are Swift extensions. What has no KMP equivalent is left out, rather
// than faked: see the website's "Migrating from the native SDKs" page.

@_exported import PrebidMobileKMP

// Kotlin's nested classes have flat Swift names in PrebidMobileKMP (`SignalsApi`), because their Objective-C names are
// the native SDK's (`PBApi`) and Kotlin can't give a nested class both; these aliases put them back where the native
// SDK and Kotlin have them (`Signals.Api`).
extension Signals {
    public typealias Api = SignalsApi
    public typealias PlaybackMethod = SignalsPlaybackMethod
    public typealias Protocols = SignalsProtocols
    public typealias Placement = SignalsPlacement
    public typealias Plcmt = SignalsPlcmt
    public typealias StartDelay = SignalsStartDelay
    public typealias CreativeAttribute = SignalsCreativeAttribute
}
extension ExternalUserId { public typealias UniqueId = ExternalUserIdUniqueId }
extension NativeImageAsset { public typealias ImageType = NativeImageAssetImageType }
extension NativeEventTracker {
    public typealias EventType = NativeEventTrackerEventType
    public typealias TrackingMethod = NativeEventTrackerTrackingMethod
}
extension NativeParameters {
    public typealias ContextType = NativeParametersContextType
    public typealias ContextSubtype = NativeParametersContextSubtype
    public typealias PlacementType = NativeParametersPlacementType
}
extension ExtendedIdProvider { public typealias Info = ExtendedIdProviderInfo }

public typealias Prebid = PrebidMobile
public typealias Targeting = TargetingParams
public typealias AdFormat = AdUnitFormat
public typealias PrebidInitializationStatus = InitializationStatus
public typealias PrebidInitializationCallback = (PrebidInitializationStatus, Error?) -> Void

public typealias InstreamVideoAdUnit = InStreamVideoAdUnit
public typealias NativeRequest = NativeAdUnit
public typealias NativeAd = PrebidNativeAd
public typealias PrebidReward = Reward
public typealias UserUniqueID = ExternalUserId.UniqueId

public typealias NativeAssetTitle = NativeTitleAsset
public typealias NativeAssetImage = NativeImageAsset
public typealias NativeAssetData = NativeDataAsset
public typealias ImageAsset = NativeImageAsset.ImageType
public typealias DataAsset = NativeDataAsset.DataType
public typealias EventType = NativeEventTracker.EventType
public typealias EventTracking = NativeEventTracker.TrackingMethod
public typealias ContextType = NativeParameters.ContextType
public typealias ContextSubType = NativeParameters.ContextSubtype
public typealias PlacementType = NativeParameters.PlacementType

/// Errors the iOS names report as `Error`: the `code` is the native SDK's `ResultCode` raw value.
public let PrebidErrorDomain = "org.prebid.mobile"

/// The targeting key of the local cache id of a native bid (`BidInfo.targetingKeywords`, a GAM custom native ad).
public let PrebidLocalCacheIdKey = "hb_cache_id_local"

func prebidError(_ code: ResultCode, _ message: String) -> NSError {
    NSError(domain: PrebidErrorDomain, code: code.rawValue, userInfo: [NSLocalizedDescriptionKey: message])
}

func prebidError(_ error: PrebidAdError) -> NSError { prebidError(error.resultCode, error.message) }

// Names Google Mobile Ads 12+ also declares. With the native SDK, a file that imports both writes
// `PrebidMobile.BannerView`; here `PrebidMobile` is also a type, and Swift looks the name up on it, so the type
// carries the same names. `Prebid…` aliases are there for files that prefer them.
public typealias PrebidBannerView = BannerView
public typealias PrebidBannerViewDelegate = BannerViewDelegate
public typealias PrebidAdSize = PrebidMobileKMP.AdSize
public typealias PrebidNativeAdDelegate = NativeAdDelegate
public typealias PrebidNativeAdEventDelegate = NativeAdEventDelegate

extension PrebidMobileKMP.PrebidMobile {
    public typealias BannerView = PrebidBannerView
    public typealias BannerViewDelegate = PrebidBannerViewDelegate
    public typealias AdSize = PrebidAdSize
    public typealias AdFormat = PrebidMobileKMP.AdUnitFormat
    public typealias InitializationStatus = PrebidMobileKMP.InitializationStatus
    public typealias NativeAd = PrebidMobileKMP.PrebidNativeAd
    public typealias NativeAdDelegate = PrebidNativeAdDelegate
    public typealias NativeAdEventDelegate = PrebidNativeAdEventDelegate
}
