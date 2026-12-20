import UIKit
import GoogleMobileAds
import PrebidMobileKMP

// GAM as the primary ad server of the KMP SDK's BannerView, InterstitialRenderingAdUnit and RewardedAdUnit, with the
// class names of the native iOS SDK. Only the GoogleMobileAds calls live here: which ad wins (the `PrebidAppEvent`
// app event, its 600 ms timeout, banner recycling, manual impressions) is decided by the shared
// AdServerBannerEventHandler / AdServerInterstitialEventHandler of PrebidMobileKMP, as on Android.

/// The view controller GAM presents from when the app gave none.
func gamTopViewController() -> UIViewController? {
    let windows = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.flatMap { $0.windows }
    var top = (windows.first { $0.isKeyWindow } ?? windows.first)?.rootViewController
    while let presented = top?.presentedViewController { top = presented }
    return top
}

/// A GAM request with the app's own settings, then Prebid's keywords as custom targeting.
func gamRequest(_ configuration: ((AdManagerRequest) -> Void)?, targeting: [String: String]?) -> AdManagerRequest {
    let request = AdManagerRequest()
    configuration?(request)
    if let targeting, !targeting.isEmpty {
        var merged = request.customTargeting ?? [:]
        merged.merge(targeting) { $1 }
        request.customTargeting = merged
    }
    return request
}

private func report(_ error: Error, to listener: AdServerAdListener) {
    let nsError = error as NSError
    listener.onAdServerFailed(code: Int32(truncatingIfNeeded: nsError.code), message: nsError.localizedDescription)
}

// MARK: - Banner

/// GAM as the primary ad server of a `BannerView`:
/// `BannerView(configId: "…", eventHandler: GAMBannerEventHandler(adUnitID: "/1234/ad-unit", validGADAdSizes: [nsValue(for: AdSizeBanner)]))`.
/// Prebid's line items need the Prebid Universal Creative with its `PrebidAppEvent` app event, as with the native SDK.
@objcMembers
public final class GAMBannerEventHandler: NSObject, PrebidMobileKMP.BannerEventHandler {
    public let adUnitID: String
    public let validGADAdSizes: [NSValue]
    /// Applied to every GAM request before Prebid's keywords are added: content URL, PPID, publisher targeting…
    public var adManagerRequestConfiguration: ((AdManagerRequest) -> Void)?

    private var handler: AdServerBannerEventHandler!

    public init(adUnitID: String, validGADAdSizes: [NSValue]) {
        self.adUnitID = adUnitID
        self.validGADAdSizes = validGADAdSizes
        super.init()
        let sizes = validGADAdSizes.map { value -> PrebidMobileKMP.AdSize in
            let size = cgSize(for: adSizeFor(nsValue: value))
            return PrebidMobileKMP.AdSize(width: Int32(size.width), height: Int32(size.height))
        }
        handler = AdServerBannerEventHandler(adServerName: "GAM", adSizes: sizes, factory: Factory(owner: self))
    }

    public convenience init(adUnitID: String, adSizes: [GoogleMobileAds.AdSize]) {
        self.init(adUnitID: adUnitID, validGADAdSizes: adSizes.map { nsValue(for: $0) })
    }

    public var adSizes: [PrebidMobileKMP.AdSize] { handler.adSizes }
    public func setBannerEventListener(listener: BannerEventListener) { handler.setBannerEventListener(listener: listener) }
    public func requestAd(bid: PrebidBid?) { handler.requestAd(bid: bid) }
    public func trackImpression() { handler.trackImpression() }
    public func destroy() { handler.destroy() }

    private final class Factory: NSObject, AdServerBannerAdFactory {
        weak var owner: GAMBannerEventHandler?
        init(owner: GAMBannerEventHandler) { self.owner = owner }

        func create(listener: AdServerAdListener) -> AdServerBannerAd? {
            guard let owner else { return nil }
            return GAMBanner(owner: owner, listener: listener)
        }
    }
}

/// One `AdManagerBannerView` request, reporting to the shared handler.
private final class GAMBanner: NSObject, AdServerBannerAd, GoogleMobileAds.BannerViewDelegate, AppEventDelegate, AdSizeDelegate {
    private let banner: AdManagerBannerView
    private let listener: AdServerAdListener
    private weak var owner: GAMBannerEventHandler?
    private var changedSize: CGSize?

    init(owner: GAMBannerEventHandler, listener: AdServerAdListener) {
        self.owner = owner
        self.listener = listener
        let first = owner.validGADAdSizes.first.map { adSizeFor(nsValue: $0) } ?? AdSizeBanner
        banner = AdManagerBannerView(adSize: first)
        super.init()
        banner.adUnitID = owner.adUnitID
        banner.validAdSizes = owner.validGADAdSizes
        banner.delegate = self
        banner.appEventDelegate = self
        banner.adSizeDelegate = self
        banner.enableManualImpressions = true
    }

    var view: UIView { banner }

    var adSize: PrebidMobileKMP.AdSize? {
        let size = changedSize ?? cgSize(for: banner.adSize)
        guard size.width > 0, size.height > 0 else { return nil }
        return PrebidMobileKMP.AdSize(width: Int32(size.width), height: Int32(size.height))
    }

    func load(targeting: [String: String]?) {
        changedSize = nil
        banner.rootViewController = gamTopViewController()
        banner.enableManualImpressions = true
        banner.load(gamRequest(owner?.adManagerRequestConfiguration, targeting: targeting))
    }

    func recordImpression() { banner.recordImpression() }
    func setManualImpressionsEnabled(enabled: Bool) { banner.enableManualImpressions = enabled }

    func destroy() {
        banner.delegate = nil
        banner.appEventDelegate = nil
        banner.adSizeDelegate = nil
        banner.removeFromSuperview()
    }

    // MARK: BannerViewDelegate

    func bannerViewDidReceiveAd(_ bannerView: GoogleMobileAds.BannerView) {
        // The KMP BannerView shows the view at its frame.
        if let size = adSize { banner.frame.size = CGSize(width: CGFloat(size.width), height: CGFloat(size.height)) }
        listener.onAdServerLoaded()
    }

    func bannerView(_ bannerView: GoogleMobileAds.BannerView, didFailToReceiveAdWithError error: Error) {
        report(error, to: listener)
    }

    func bannerViewDidRecordClick(_ bannerView: GoogleMobileAds.BannerView) { listener.onAdServerClicked() }
    func bannerViewDidDismissScreen(_ bannerView: GoogleMobileAds.BannerView) { listener.onAdServerClosed() }

    // MARK: AppEventDelegate, AdSizeDelegate

    func adView(_ banner: GoogleMobileAds.BannerView, didReceiveAppEvent name: String, with info: String?) {
        listener.onAdServerAppEvent(name: name)
    }

    func adView(_ bannerView: GoogleMobileAds.BannerView, willChangeAdSizeTo size: GoogleMobileAds.AdSize) {
        changedSize = cgSize(for: size)
    }
}

// MARK: - Full screen

/// GAM's full-screen events, for the interstitial and rewarded wrappers.
private class GAMFullScreen: NSObject, FullScreenContentDelegate {
    let listener: AdServerAdListener
    let adUnitID: String
    let configuration: ((AdManagerRequest) -> Void)?

    init(adUnitID: String, configuration: ((AdManagerRequest) -> Void)?, listener: AdServerAdListener) {
        self.adUnitID = adUnitID
        self.configuration = configuration
        self.listener = listener
    }

    func presenter(_ presenter: Any?) -> UIViewController? { (presenter as? UIViewController) ?? gamTopViewController() }

    func adWillPresentFullScreenContent(_ ad: FullScreenPresentingAd) { listener.onAdServerDisplayed() }
    func adDidRecordClick(_ ad: FullScreenPresentingAd) { listener.onAdServerClicked() }
    func adDidDismissFullScreenContent(_ ad: FullScreenPresentingAd) { listener.onAdServerClosed() }

    func ad(_ ad: FullScreenPresentingAd, didFailToPresentFullScreenContentWithError error: Error) {
        report(error, to: listener)
    }
}

/// GAM as the primary ad server of an `InterstitialRenderingAdUnit`:
/// `InterstitialRenderingAdUnit(configId: "…", adUnitFormats: [.banner], eventHandler: GAMInterstitialEventHandler(adUnitID: "/1234/ad-unit"))`.
@objcMembers
public final class GAMInterstitialEventHandler: NSObject, PrebidMobileKMP.InterstitialEventHandler {
    public let adUnitID: String
    public var adManagerRequestConfiguration: ((AdManagerRequest) -> Void)?
    private var handler: AdServerInterstitialEventHandler!

    public init(adUnitID: String) {
        self.adUnitID = adUnitID
        super.init()
        handler = AdServerInterstitialEventHandler(adServerName: "GAM", factory: Factory(owner: self))
    }

    public func setInterstitialEventListener(listener: InterstitialEventListener) { handler.setInterstitialEventListener(listener: listener) }
    public func requestAd(bid: PrebidBid?) { handler.requestAd(bid: bid) }
    public func show(presenter: Any?) { handler.show(presenter: presenter) }
    public func trackImpression() { handler.trackImpression() }
    public func destroy() { handler.destroy() }

    private final class Factory: NSObject, AdServerFullScreenAdFactory {
        weak var owner: GAMInterstitialEventHandler?
        init(owner: GAMInterstitialEventHandler) { self.owner = owner }

        func create(listener: AdServerAdListener) -> AdServerFullScreenAd? {
            guard let owner else { return nil }
            return GAMInterstitial(adUnitID: owner.adUnitID, configuration: owner.adManagerRequestConfiguration, listener: listener)
        }
    }
}

private final class GAMInterstitial: GAMFullScreen, AdServerFullScreenAd, AppEventDelegate {
    private var ad: AdManagerInterstitialAd?
    var isReady: Bool { ad != nil }

    func load(targeting: [String: String]?) {
        AdManagerInterstitialAd.load(with: adUnitID, request: gamRequest(configuration, targeting: targeting)) { [weak self] ad, error in
            guard let self else { return }
            guard let ad, error == nil else { return report(error ?? GAMError.noAd, to: self.listener) }
            self.ad = ad
            ad.fullScreenContentDelegate = self
            ad.appEventDelegate = self
            self.listener.onAdServerLoaded()
        }
    }

    func show(presenter: Any?) {
        guard let ad else { return }
        self.ad = nil
        ad.present(from: self.presenter(presenter))
    }

    func destroy() {
        ad?.fullScreenContentDelegate = nil
        ad?.appEventDelegate = nil
        ad = nil
    }

    func adView(_ interstitialAd: InterstitialAd, didReceiveAppEvent name: String, with info: String?) {
        listener.onAdServerAppEvent(name: name)
    }
}

/// GAM as the primary ad server of a `RewardedAdUnit`. GAM's rewarded ads have no app event: Prebid's line item is
/// recognised by the ad metadata's `AdTitle`, as in the native SDK.
@objc(GAMRewardedAdEventHandler) @objcMembers
public final class GAMRewardedEventHandler: NSObject, PrebidMobileKMP.RewardedEventHandler {
    public let adUnitID: String
    public var adManagerRequestConfiguration: ((AdManagerRequest) -> Void)?
    private var handler: AdServerInterstitialEventHandler!

    public init(adUnitID: String) {
        self.adUnitID = adUnitID
        super.init()
        handler = AdServerInterstitialEventHandler(adServerName: "GAM", factory: Factory(owner: self))
    }

    public func setRewardedEventListener(listener: RewardedEventListener) { handler.setRewardedEventListener(listener: listener) }
    public func requestAd(bid: PrebidBid?) { handler.requestAd(bid: bid) }
    public func show(presenter: Any?) { handler.show(presenter: presenter) }
    public func trackImpression() { handler.trackImpression() }
    public func destroy() { handler.destroy() }

    private final class Factory: NSObject, AdServerFullScreenAdFactory {
        weak var owner: GAMRewardedEventHandler?
        init(owner: GAMRewardedEventHandler) { self.owner = owner }

        func create(listener: AdServerAdListener) -> AdServerFullScreenAd? {
            guard let owner else { return nil }
            return GAMRewarded(adUnitID: owner.adUnitID, configuration: owner.adManagerRequestConfiguration, listener: listener)
        }
    }
}

private final class GAMRewarded: GAMFullScreen, AdServerFullScreenAd, AdMetadataDelegate {
    /// The rewarded ad's metadata key whose value is `PrebidAppEvent` for Prebid's line items.
    private static let metadataKey = GADAdMetadataKey(rawValue: "AdTitle")
    private var ad: RewardedAd?
    private var reportedAppEvent = false
    var isReady: Bool { ad != nil }

    func load(targeting: [String: String]?) {
        RewardedAd.load(with: adUnitID, request: gamRequest(configuration, targeting: targeting)) { [weak self] ad, error in
            guard let self else { return }
            guard let ad, error == nil else { return report(error ?? GAMError.noAd, to: self.listener) }
            self.ad = ad
            ad.fullScreenContentDelegate = self
            ad.adMetadataDelegate = self
            self.listener.onAdServerLoaded()
            self.checkMetadata(of: ad)
        }
    }

    /// The metadata can arrive after the ad: GAM then calls `adMetadataDidChange`.
    func adMetadataDidChange(_ ad: AdMetadataProvider) {
        if let rewarded = self.ad { checkMetadata(of: rewarded) }
    }

    private func checkMetadata(of ad: RewardedAd) {
        guard !reportedAppEvent, ad.adMetadata?[Self.metadataKey] as? String == AdServerAdListenerCompanion.shared.APP_EVENT else { return }
        reportedAppEvent = true
        listener.onAdServerAppEvent(name: AdServerAdListenerCompanion.shared.APP_EVENT)
    }

    func show(presenter: Any?) {
        guard let ad else { return }
        self.ad = nil
        ad.present(from: self.presenter(presenter)) { [weak self] in
            let reward = ad.adReward
            self?.listener.onAdServerReward(reward: Reward(type: reward.type, count: Int32(truncating: reward.amount), extJson: nil))
        }
    }

    func destroy() {
        ad?.fullScreenContentDelegate = nil
        ad?.adMetadataDelegate = nil
        ad = nil
    }
}

private enum GAMError: LocalizedError {
    case noAd
    var errorDescription: String? { "GAM returned no ad and no error" }
}

/// The iOS name of `GAMRewardedEventHandler`.
public typealias GAMRewardedAdEventHandler = GAMRewardedEventHandler

// MARK: - GAMUtils

/// Why `GAMUtils` found no Prebid native ad (the native iOS SDK's codes).
@objc public enum GAMEventHandlerError: Int, Error, LocalizedError {
    case gamClassesNotFound = 0
    case noLocalCacheID
    case invalidLocalCacheID
    case invalidNativeAd
    case nonPrebidAd
    case noAd

    public var errorDescription: String? {
        switch self {
        case .gamClassesNotFound: return "GoogleMobileAds SDK does not provide the required classes."
        case .noLocalCacheID: return "Failed to find local cache ID (expected in hb_cache_id_local)."
        case .invalidLocalCacheID: return "Invalid local cache ID or the Ad already expired."
        case .invalidNativeAd: return "Failed to load Native Ad from cached bid response."
        case .nonPrebidAd: return "The ad is not Prebid ad"
        case .noAd: return "The ad hasn’t been loaded"
        }
    }
}

/// GAM helpers of the native iOS SDK: starting GAM, Prebid's keywords on a request, and the Prebid native ad behind
/// a GAM native ad (a unified `NativeAd` whose body is `isPrebid` and call to action the cache id, or a
/// `CustomNativeAd` with `isPrebid` = 1 and `hb_cache_id_local`).
@objcMembers
public final class GAMUtils: NSObject {
    public static let shared = GAMUtils()
    public static var errorDomain: String { "org.prebid.mobile.GAMEventHandlers" }

    private override init() { super.init() }

    public func initializeGAM() {
        MobileAds.shared.start()
    }

    /// Sets the request's custom targeting to the Prebid keys (`hb_`) it already had plus `bidTargeting`. As in the
    /// native SDK, its other keys are dropped.
    public func prepareRequest(_ request: AdManagerRequest, bidTargeting: [String: String]) {
        var targeting = (request.customTargeting ?? [:]).filter { $0.key.hasPrefix("hb_") }
        targeting.merge(bidTargeting) { $1 }
        request.customTargeting = targeting
    }

    public func findNativeAd(for nativeAd: GoogleMobileAds.NativeAd) -> Result<PrebidNativeAd, GAMEventHandlerError> {
        guard nativeAd.body == "isPrebid" else { return .failure(.nonPrebidAd) }
        guard let cacheId = nativeAd.callToAction else { return .failure(.noLocalCacheID) }
        return Self.nativeAd(cacheId: cacheId)
    }

    public func findNativeAdObjc(for nativeAd: GoogleMobileAds.NativeAd, completion: @escaping (PrebidNativeAd?, NSError?) -> Void) {
        Self.complete(findNativeAd(for: nativeAd), completion)
    }

    public func findCustomNativeAd(for nativeAd: GoogleMobileAds.CustomNativeAd) -> Result<PrebidNativeAd, GAMEventHandlerError> {
        guard nativeAd.string(forKey: "isPrebid") == "1" else { return .failure(.nonPrebidAd) }
        guard let cacheId = nativeAd.string(forKey: "hb_cache_id_local") else { return .failure(.noLocalCacheID) }
        return Self.nativeAd(cacheId: cacheId)
    }

    public func findCustomNativeAdObjc(for nativeAd: GoogleMobileAds.CustomNativeAd, completion: @escaping (PrebidNativeAd?, NSError?) -> Void) {
        Self.complete(findCustomNativeAd(for: nativeAd), completion)
    }

    private static func nativeAd(cacheId: String) -> Result<PrebidNativeAd, GAMEventHandlerError> {
        guard CacheManager.shared.isValid(cacheId: cacheId) else { return .failure(.invalidLocalCacheID) }
        guard let ad = PrebidNativeAd.companion.create(cacheId: cacheId) else { return .failure(.noAd) }
        return .success(ad)
    }

    private static func complete(_ result: Result<PrebidNativeAd, GAMEventHandlerError>, _ completion: (PrebidNativeAd?, NSError?) -> Void) {
        switch result {
        case .success(let ad): completion(ad, nil)
        case .failure(let error):
            completion(nil, NSError(domain: errorDomain, code: error.rawValue,
                                    userInfo: [NSLocalizedDescriptionKey: error.localizedDescription]))
        }
    }
}
