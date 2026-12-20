import UIKit

// iOS names of native ads: `NativeRequest` is `NativeAdUnit`, its request settings live in `nativeParameters`.

extension NativeAdUnit {
    @objc public convenience init(configId: String, assets: [NativeAsset]? = nil, eventTrackers: [NativeEventTracker]? = nil) {
        self.init(configId: configId)
        assets.map(addNativeAssets)
        eventTrackers.map(addNativeEventTracker)
    }

    @objc public func addNativeAssets(_ assets: [NativeAsset]) {
        assets.forEach { addAsset(asset: $0) }
    }

    @objc public func addNativeEventTracker(_ eventTrackers: [NativeEventTracker]) {
        eventTrackers.forEach { addEventTracker(tracker: $0) }
    }

    @objc public var version: String { PrebidMobile.shared.NATIVE_VERSION }

    @objc public var context: ContextType? {
        get { nativeParameters.contextType }
        set { nativeParameters.contextType = newValue }
    }

    @objc public var contextSubType: ContextSubType? {
        get { nativeParameters.contextSubtype }
        set { nativeParameters.contextSubtype = newValue }
    }

    @objc public var placementType: PlacementType? {
        get { nativeParameters.placementType }
        set { nativeParameters.placementType = newValue }
    }

    @objc public var placementCount: Int {
        get { nativeParameters.placementCount?.intValue ?? 1 }
        set { nativeParameters.placementCount = KotlinInt(int: Int32(newValue)) }
    }

    @objc public var sequence: Int {
        get { nativeParameters.seq?.intValue ?? 0 }
        set { nativeParameters.seq = KotlinInt(int: Int32(newValue)) }
    }

    @objc public var asseturlsupport: Int {
        get { nativeParameters.aUrlSupport ? 1 : 0 }
        set { nativeParameters.aUrlSupport = newValue == 1 }
    }

    @objc public var durlsupport: Int {
        get { nativeParameters.dUrlSupport ? 1 : 0 }
        set { nativeParameters.dUrlSupport = newValue == 1 }
    }

    @objc public var privacy: Int {
        get { nativeParameters.privacy ? 1 : 0 }
        set { nativeParameters.privacy = newValue == 1 }
    }

    @objc public var ext: [String: Any]? {
        get { nativeParameters.ext }
        set { nativeParameters.ext = newValue }
    }

    @objc public var assets: [NativeAsset]? {
        get { nativeParameters.assets }
        set { nativeParameters.assets = newValue }
    }

    @objc public var eventtrackers: [NativeEventTracker]? {
        get { nativeParameters.eventtrackers }
        set { nativeParameters.eventtrackers = newValue }
    }
}

extension NativeImageAsset {
    @objc public convenience init(minimumWidth: Int, minimumHeight: Int, required: Bool) {
        self.init(minWidth: Int32(minimumWidth), minHeight: Int32(minimumHeight), required: required)
    }

    @objc public var type: ImageAsset? {
        get { imageType }
        set { imageType = newValue }
    }

    @objc public var widthMin: Int { Int(minWidth) }

    @objc public var heightMin: Int { Int(minHeight) }
}

extension NativeDataAsset {
    public convenience init(type: DataAsset, required: Bool) {
        self.init(dataType: type, required: required)
    }

    public var type: DataAsset { dataType }
}

// Native constant names (`ImageAsset.Main`, `DataAsset.ctatext`, `ContextType.Social`...). Those the KMP spelling
// already matches (`DataAsset.sponsored`, `EventTracking.js`) need nothing.

extension NativeImageAsset.ImageType {
    @objc public static var Icon: ImageAsset { .icon }
    @objc public static var Main: ImageAsset { .main }
    @objc public static var Custom: ImageAsset { .custom }
}

extension NativeDataAsset.DataType {
    /// Kotlin exports `DESCRIPTION` as `description_`.
    public static var description: DataAsset { .description_ }
    @objc public static var saleprice: DataAsset { .salePrice }
    @objc public static var displayurl: DataAsset { .displayUrl }
    @objc public static var ctatext: DataAsset { .ctaText }
    @objc public static var Custom: DataAsset { .custom }
}

extension NativeEventTracker.EventType {
    @objc public static var Impression: EventType { .impression }
    @objc public static var ViewableImpression50: EventType { .viewableMrc50 }
    @objc public static var ViewableImpression100: EventType { .viewableMrc100 }
    @objc public static var ViewableVideoImpression50: EventType { .viewableVideo50 }
    @objc public static var Custom: EventType { .custom }
}

extension NativeEventTracker.TrackingMethod {
    @objc public static var Image: EventTracking { .image }
    @objc public static var Custom: EventTracking { .custom }
}

extension NativeParameters.ContextType {
    @objc public static var Content: ContextType { .contentCentric }
    @objc public static var Social: ContextType { .socialCentric }
    @objc public static var Product: ContextType { .product }
    @objc public static var Custom: ContextType { .custom }
}

extension NativeParameters.ContextSubtype {
    @objc public static var General: ContextSubType { .general }
    @objc public static var Article: ContextSubType { .article }
    @objc public static var Video: ContextSubType { .video }
    @objc public static var Audio: ContextSubType { .audio }
    @objc public static var Image: ContextSubType { .image }
    @objc public static var UserGenerated: ContextSubType { .userGenerated }
    @objc public static var Social: ContextSubType { .generalSocial }
    @objc public static var chatIM: ContextSubType { .chatIm }
    @objc public static var SellingProduct: ContextSubType { .selling }
    @objc public static var AppStore: ContextSubType { .applicationStore }
    @objc public static var ReviewSite: ContextSubType { .productReviewSites }
    @objc public static var Custom: ContextSubType { .custom }
}

extension NativeParameters.PlacementType {
    @objc public static var FeedContent: PlacementType { .contentFeed }
    @objc public static var AtomicContent: PlacementType { .contentAtomicUnit }
    @objc public static var OutsideContent: PlacementType { .outsideCoreContent }
    @objc public static var RecommendationWidget: PlacementType { .recommendationWidget }
    @objc public static var Custom: PlacementType { .custom }
}

// MARK: - Utils.findNative

/// The result of `Utils.shared.findNative(adObject:)`: exactly one method is called.
@objc public protocol NativeAdDelegate: AnyObject {
    /// The GAM ad holds a Prebid native ad, read from the cache.
    func nativeAdLoaded(ad: NativeAd)
    /// The GAM ad isn't Prebid's: show it the usual way.
    func nativeAdNotFound()
    /// The GAM ad is Prebid's, but its cached bid expired or is gone: treat it as a failed load.
    func nativeAdNotValid()
}

/// iOS `Utils`: finds the Prebid native ad behind a GAM ad (`AdViewUtils.findNative`, reported to `delegate`).
@objcMembers public final class Utils: NSObject {
    public static let shared = Utils()

    /// Weak, as in the native SDK; read when the result is ready.
    public weak var delegate: NativeAdDelegate?

    /// A GAM custom native ad (`CustomNativeAd`) with `isPrebid` = 1, or an ad view whose creative holds
    /// `%%Prebid%%<cache id>%%Prebid%%`.
    public func findNative(adObject: AnyObject) {
        AdViewUtils.shared.findNative(adObject: adObject, listener: FindNativeBridge())
    }
}

private final class FindNativeBridge: NSObject, PrebidNativeAdListener {
    func onPrebidNativeLoaded(ad: PrebidNativeAd) { Utils.shared.delegate?.nativeAdLoaded(ad: ad) }
    func onPrebidNativeNotFound() { Utils.shared.delegate?.nativeAdNotFound() }
    func onPrebidNativeNotValid() { Utils.shared.delegate?.nativeAdNotValid() }
}

// MARK: - NativeAd

@objc public protocol NativeAdEventDelegate {
    @objc optional func adDidExpire(ad: NativeAd)
    @objc optional func adWasClicked(ad: NativeAd)
    @objc optional func adDidLogImpression(ad: NativeAd)
}

private var nativeAdDelegateKey: UInt8 = 0

extension PrebidNativeAd {
    /// The ad of a native bid the SDK cached, from `BidInfo.nativeAdCacheId`; nil when it expired.
    @objc public static func create(cacheId: String) -> NativeAd? {
        PrebidNativeAd.companion.create(cacheId: cacheId)
    }

    /// Weak, as in the native SDK. Hears the events of the view `registerView(view:clickableViews:)` tracks.
    @objc public var delegate: NativeAdEventDelegate? {
        get { eventBridge?.delegate }
        set {
            let bridge = NativeAdEventBridge(ad: self, delegate: newValue)
            objc_setAssociatedObject(self, &nativeAdDelegateKey, bridge, .OBJC_ASSOCIATION_RETAIN_NONATOMIC)
        }
    }

    private var eventBridge: NativeAdEventBridge? {
        objc_getAssociatedObject(self, &nativeAdDelegateKey) as? NativeAdEventBridge
    }

    /// Tracks the impression of `view` and opens the click URL on taps on `clickableViews`.
    @discardableResult
    @objc public func registerView(view: UIView?, clickableViews: [UIView]?) -> Bool {
        guard let view else { return false }
        return registerView(container: view, clickableViews: clickableViews ?? [], listener: eventBridge)
    }
}

private final class NativeAdEventBridge: NSObject, PrebidNativeAdEventListener {
    weak var ad: PrebidNativeAd?
    weak var delegate: NativeAdEventDelegate?

    init(ad: PrebidNativeAd, delegate: NativeAdEventDelegate?) {
        self.ad = ad
        self.delegate = delegate
    }

    func onAdClicked() { ad.map { delegate?.adWasClicked?(ad: $0) } }
    func onAdImpression() { ad.map { delegate?.adDidLogImpression?(ad: $0) } }
    func onAdExpired() { ad.map { delegate?.adDidExpire?(ad: $0) } }
}
