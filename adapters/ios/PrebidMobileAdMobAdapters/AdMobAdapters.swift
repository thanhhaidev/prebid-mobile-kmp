import UIKit
import GoogleMobileAds
import PrebidMobileKMP

// The adapters AdMob calls for the Prebid line items of a mediation group (custom event class
// `PrebidAdMobBannerAdapter`, `PrebidAdMobInterstitialAdapter`, `PrebidAdMobRewardedAdapter` or
// `PrebidAdMobNativeAdapter`, with the bid's
// keywords as the JSON `parameter`), and the "mediation utils" that leave the response id in the AdMob request.
// The bid store and the parameter check are PrebidMobileKMP's PrebidMediation, shared with Android.

/// The native iOS SDK's AdMob helper.
@objcMembers
public final class AdMobUtils: NSObject {
    /// Starts the Google Mobile Ads SDK.
    public static func initializeGAD() {
        MobileAds.shared.start()
    }
}

@objcMembers
public final class AdMobConstants: NSObject {
    /// The label of the custom event extras the utils register on the AdMob request.
    public static let PrebidAdMobEventExtrasLabel = "PrebidAdMobCustomEventExtras"
    /// Key of the response id in those extras.
    public static let PrebidAdMobResponseIdKey = "PrebidAdMobResponseId"
    /// Key of the native bid's keywords in those extras (`MediationNativeAdUnit`).
    public static let PrebidAdMobKeywordsKey = "PrebidAdMobKeywords"
}

/// The error codes of the Android adapters.
private let errorDomain = "org.prebid.mobile.admob"

private func adapterError(_ code: Int, _ message: String) -> NSError {
    NSError(domain: errorDomain, code: code, userInfo: [NSLocalizedDescriptionKey: message])
}

private func mediationError(_ error: MediationError, responseId: String?) -> NSError {
    switch error {
    case .emptyResponseId: return adapterError(1, "Response id is null")
    case .parametersDoNotMatch: return adapterError(2, "Parameters are different")
    default: return adapterError(3, "There's no response for the current response id: \(responseId ?? "")")
    }
}

private func failedToLoad(_ error: PrebidAdError) -> NSError { adapterError(4, "Failed to load ad: \(error.message)") }

private func versionNumber(_ version: String) -> VersionNumber {
    let parts = version.split(separator: ".").map { Int($0.prefix { $0.isNumber }) ?? 0 }
    guard parts.count >= 3 else { return VersionNumber() }
    return VersionNumber(majorVersion: parts[0], minorVersion: parts[1], patchVersion: parts[2])
}

// MARK: - Adapters

/// Base of the Prebid AdMob adapters.
public class PrebidAdMobMediationBaseAdapter: NSObject, MediationAdapter {
    public static func adapterVersion() -> VersionNumber { versionNumber(PrebidMobile.shared.sdkVersion) }
    public static func adSDKVersion() -> VersionNumber { versionNumber(PrebidMobile.shared.sdkVersion) }
    public static func networkExtrasClass() -> AdNetworkExtras.Type? { CustomEventExtras.self }

    public static func setUp(with configuration: MediationServerConfiguration, completionHandler: @escaping GADMediationAdapterSetUpCompletionBlock) {
        completionHandler(PrebidMobile.shared.isSdkInitialized ? nil : adapterError(0, "Please initialize Prebid Mobile SDK"))
    }

    required public override init() {
        super.init()
    }

    /// The bid the mediation ad unit left under the request's response id, if the line item's parameters match it.
    func takeBid(credentials: MediationCredentials, extras: AdNetworkExtras?) -> Result<MediationBid, NSError> {
        let values = (extras as? CustomEventExtras)?.extras(forLabel: AdMobConstants.PrebidAdMobEventExtrasLabel)
        let responseId = values?[AdMobConstants.PrebidAdMobResponseIdKey] as? String
        let serverParameters = PrebidMediation.shared.parseServerParameters(json: credentials.settings["parameter"] as? String)
        let result = PrebidMediation.shared.takeBid(responseId: responseId, serverParameters: serverParameters)
        if let bid = result.bid { return .success(bid) }
        return .failure(mediationError(result.error ?? .noResponse, responseId: responseId))
    }
}

@objc(PrebidAdMobBannerAdapter)
public final class PrebidAdMobBannerAdapter: PrebidAdMobMediationBaseAdapter, MediationBannerAd, BannerViewListener {
    private var bannerView: PrebidMobileKMP.BannerView?
    private weak var delegate: MediationBannerAdEventDelegate?
    private var completionHandler: GADMediationBannerLoadCompletionHandler?

    public var view: UIView { bannerView?.view ?? UIView() }

    public func loadBanner(for adConfiguration: MediationBannerAdConfiguration, completionHandler: @escaping GADMediationBannerLoadCompletionHandler) {
        switch takeBid(credentials: adConfiguration.credentials, extras: adConfiguration.extras) {
        case .failure(let error):
            delegate = completionHandler(nil, error)
        case .success(let bid):
            self.completionHandler = completionHandler
            let view = PrebidMobileKMP.BannerView(mediationBid: bid)
            view.listener = self
            bannerView = view
            view.loadAd()
        }
    }

    public func onAdLoaded() {
        guard let handler = completionHandler else { return }
        completionHandler = nil
        delegate = handler(self, nil)
    }

    public func onAdFailed(error: PrebidAdError) {
        guard let handler = completionHandler else { return }
        completionHandler = nil
        delegate = handler(nil, failedToLoad(error))
    }

    public func onAdDisplayed() { delegate?.reportImpression() }
    public func onAdClicked() { delegate?.reportClick() }

    public func onAdClosed() {
        delegate?.didDismissFullScreenView()
    }

    deinit { bannerView?.destroy() }
}

@objc(PrebidAdMobInterstitialAdapter)
public final class PrebidAdMobInterstitialAdapter: PrebidAdMobMediationBaseAdapter, MediationInterstitialAd, InterstitialAdUnitListener {
    private var adUnit: InterstitialRenderingAdUnit?
    private weak var delegate: MediationInterstitialAdEventDelegate?
    private var completionHandler: GADMediationInterstitialLoadCompletionHandler?
    private var loaded = false

    public func loadInterstitial(for adConfiguration: MediationInterstitialAdConfiguration, completionHandler: @escaping GADMediationInterstitialLoadCompletionHandler) {
        switch takeBid(credentials: adConfiguration.credentials, extras: adConfiguration.extras) {
        case .failure(let error):
            delegate = completionHandler(nil, error)
        case .success(let bid):
            self.completionHandler = completionHandler
            let unit = InterstitialRenderingAdUnit(mediationBid: bid)
            unit.listener = self
            adUnit = unit
            unit.loadAd()
        }
    }

    public func present(from viewController: UIViewController) {
        guard let adUnit, loaded else { return delegate?.didFailToPresentWithError(adapterError(4, "No ad available")) ?? () }
        adUnit.show(controller: viewController)
    }

    public func onAdLoaded() {
        loaded = true
        guard let handler = completionHandler else { return }
        completionHandler = nil
        delegate = handler(self, nil)
    }

    public func onAdFailed(error: PrebidAdError) {
        if let handler = completionHandler {
            completionHandler = nil
            delegate = handler(nil, failedToLoad(error))
        } else {
            delegate?.didFailToPresentWithError(failedToLoad(error))
        }
    }

    public func onAdDisplayed() {
        delegate?.willPresentFullScreenView()
        delegate?.reportImpression()
    }

    public func onAdClicked() { delegate?.reportClick() }

    public func onAdClosed() {
        loaded = false
        delegate?.didDismissFullScreenView()
    }

    deinit { adUnit?.destroy() }
}

@objc(PrebidAdMobRewardedAdapter)
public final class PrebidAdMobRewardedAdapter: PrebidAdMobMediationBaseAdapter, MediationRewardedAd, RewardedAdUnitListener {
    private var adUnit: RewardedAdUnit?
    private weak var delegate: MediationRewardedAdEventDelegate?
    private var completionHandler: GADMediationRewardedLoadCompletionHandler?
    private var loaded = false

    public func loadRewardedAd(for adConfiguration: MediationRewardedAdConfiguration, completionHandler: @escaping GADMediationRewardedLoadCompletionHandler) {
        switch takeBid(credentials: adConfiguration.credentials, extras: adConfiguration.extras) {
        case .failure(let error):
            delegate = completionHandler(nil, error)
        case .success(let bid):
            self.completionHandler = completionHandler
            let unit = RewardedAdUnit(mediationBid: bid)
            unit.listener = self
            adUnit = unit
            unit.loadAd()
        }
    }

    public func present(from viewController: UIViewController) {
        guard let adUnit, loaded else { return delegate?.didFailToPresentWithError(adapterError(4, "No ad available")) ?? () }
        adUnit.show(controller: viewController)
    }

    public func onAdLoaded() {
        loaded = true
        guard let handler = completionHandler else { return }
        completionHandler = nil
        delegate = handler(self, nil)
    }

    public func onAdFailed(error: PrebidAdError) {
        if let handler = completionHandler {
            completionHandler = nil
            delegate = handler(nil, failedToLoad(error))
        } else {
            delegate?.didFailToPresentWithError(failedToLoad(error))
        }
    }

    public func onAdDisplayed() {
        delegate?.willPresentFullScreenView()
        delegate?.reportImpression()
        delegate?.didStartVideo()
    }

    public func onAdClicked() { delegate?.reportClick() }
    public func onUserEarnedReward(reward: Reward?) { delegate?.didRewardUser() }

    public func onAdClosed() {
        loaded = false
        delegate?.didEndVideo()
        delegate?.didDismissFullScreenView()
    }

    deinit { adUnit?.destroy() }
}

// MARK: - Mediation utils

/// Puts the response id in the AdMob request as custom event extras, and the bid's keywords in its keywords.
private func store(responseId: String, keywords: [String: String], in request: GoogleMobileAds.Request) {
    let extras = CustomEventExtras()
    extras.setExtras([AdMobConstants.PrebidAdMobResponseIdKey: responseId], forLabel: AdMobConstants.PrebidAdMobEventExtrasLabel)
    request.register(extras)
    let own = (request.keywords ?? []).filter { !$0.hasPrefix("hb_") }
    let prebid = keywords.map { "\($0.key):\($0.value)" }.sorted()
    request.keywords = own + prebid
}

/// The `PrebidMediationDelegate` of a `MediationBannerAdUnit` for an AdMob banner: load `gadRequest` in the
/// `fetchDemand` completion.
@objcMembers
public final class AdMobMediationBannerUtils: NSObject, PrebidMediationDelegate {
    public let gadRequest: GoogleMobileAds.Request
    public private(set) weak var bannerView: GoogleMobileAds.BannerView?

    public init(gadRequest: GoogleMobileAds.Request, bannerView: GoogleMobileAds.BannerView) {
        self.gadRequest = gadRequest
        self.bannerView = bannerView
        super.init()
    }

    public func setResponseToLocalExtras(responseId: String, keywords: [String: String]) {
        store(responseId: responseId, keywords: keywords, in: gadRequest)
    }

    public func handleKeywordsUpdate(keywords: [String: String]) {}

    public func canPerformRefresh() -> Bool {
        guard let bannerView else { return false }
        return PrebidMediation.shared.isOnScreen(view: bannerView)
    }
}

/// The `PrebidMediationDelegate` of a `MediationInterstitialAdUnit` for AdMob.
@objcMembers
public final class AdMobMediationInterstitialUtils: NSObject, PrebidMediationDelegate {
    public let gadRequest: GoogleMobileAds.Request

    public init(gadRequest: GoogleMobileAds.Request) {
        self.gadRequest = gadRequest
        super.init()
    }

    public func setResponseToLocalExtras(responseId: String, keywords: [String: String]) {
        store(responseId: responseId, keywords: keywords, in: gadRequest)
    }

    public func handleKeywordsUpdate(keywords: [String: String]) {}
    public func canPerformRefresh() -> Bool { false }
}

/// The `PrebidMediationDelegate` of a `MediationRewardedAdUnit` for AdMob.
@objcMembers
public final class AdMobMediationRewardedUtils: NSObject, PrebidMediationDelegate {
    public let gadRequest: GoogleMobileAds.Request

    public init(gadRequest: GoogleMobileAds.Request) {
        self.gadRequest = gadRequest
        super.init()
    }

    public func setResponseToLocalExtras(responseId: String, keywords: [String: String]) {
        store(responseId: responseId, keywords: keywords, in: gadRequest)
    }

    public func handleKeywordsUpdate(keywords: [String: String]) {}
    public func canPerformRefresh() -> Bool { false }
}

// MARK: - Native

/// The adapter AdMob calls for the Prebid native line items: it shows the native bid a `MediationNativeAdUnit` left
/// in the request's custom event extras. Prebid tracks the impression and handles the clicks.
@objc(PrebidAdMobNativeAdapter)
public final class PrebidAdMobNativeAdapter: PrebidAdMobMediationBaseAdapter, MediationNativeAd, PrebidNativeAdEventListener {
    private var prebidNativeAd: PrebidNativeAd?
    private weak var delegate: MediationNativeAdEventDelegate?

    public var headline: String? { prebidNativeAd.flatMap { $0.__title.nilIfEmpty } }
    public var body: String? { prebidNativeAd?.description_ }
    public var callToAction: String? { prebidNativeAd.flatMap { $0.__callToAction.nilIfEmpty } }
    public var advertiser: String? { prebidNativeAd.flatMap { $0.__sponsoredBy.nilIfEmpty } }
    public var images: [NativeAdImage]?
    public var icon: NativeAdImage?
    public var starRating: NSDecimalNumber? {
        (prebidNativeAd?.dataList.first { $0.type == 3 }?.value).map { NSDecimalNumber(string: $0) }
    }
    public var store: String? { nil }
    public var price: String? { prebidNativeAd?.dataList.first { $0.type == 7 }?.value }
    public var extraAssets: [String: Any]? { nil }

    public func loadNativeAd(for adConfiguration: MediationNativeAdConfiguration, completionHandler: @escaping GADMediationNativeLoadCompletionHandler) {
        let values = (adConfiguration.extras as? CustomEventExtras)?.extras(forLabel: AdMobConstants.PrebidAdMobEventExtrasLabel)
        guard let cacheId = values?[AdMobConstants.PrebidAdMobResponseIdKey] as? String else {
            _ = completionHandler(nil, adapterError(5, "Native ad cache id is null"))
            return
        }
        let keywords = values?[AdMobConstants.PrebidAdMobKeywordsKey] as? [String: String]
        let serverParameters = PrebidMediation.shared.parseServerParameters(json: adConfiguration.credentials.settings["parameter"] as? String)
        guard PrebidMediation.shared.parametersMatch(serverParameters: serverParameters, keywords: keywords) else {
            _ = completionHandler(nil, adapterError(2, "Parameters are different"))
            return
        }
        guard let ad = PrebidMediation.shared.nativeAd(cacheId: cacheId) else {
            _ = completionHandler(nil, adapterError(6, "Prebid native ad is null"))
            return
        }
        prebidNativeAd = ad
        Self.download(ad.__imageUrl) { [weak self] image in
            Self.download(ad.__iconUrl) { [weak self] icon in
                guard let self else { return }
                self.images = image.map { [NativeAdImage(image: $0)] }
                self.icon = icon.map { NativeAdImage(image: $0) }
                self.delegate = completionHandler(self, nil)
            }
        }
    }

    public func didRender(in view: UIView, clickableAssetViews: [GADNativeAssetIdentifier: UIView], nonclickableAssetViews: [GADNativeAssetIdentifier: UIView], viewController: UIViewController) {
        _ = prebidNativeAd?.registerView(container: view, clickableViews: Array(clickableAssetViews.values), listener: self)
    }

    public func didUntrackView(_ view: UIView?) {
        prebidNativeAd?.unregisterView()
    }

    // Prebid fires the native bid's trackers and opens its click URL, then tells AdMob.
    public func handlesUserClicks() -> Bool { true }
    public func handlesUserImpressions() -> Bool { true }

    public func onAdClicked() { delegate?.reportClick() }
    public func onAdImpression() { delegate?.reportImpression() }
    public func onAdExpired() {}

    /// Downloads [url] off the main thread; calls back on it with the image, or nil.
    private static func download(_ url: String, completion: @escaping (UIImage?) -> Void) {
        guard let url = URL(string: url), !url.absoluteString.isEmpty else {
            return DispatchQueue.main.async { completion(nil) }
        }
        URLSession.shared.dataTask(with: url) { data, _, _ in
            let image = data.flatMap(UIImage.init(data:))
            DispatchQueue.main.async { completion(image) }
        }.resume()
    }
}

/// The `PrebidMediationDelegate` of a `MediationNativeAdUnit` for AdMob: load `gadRequest` with an `AdLoader` in the
/// `fetchDemand` completion.
@objcMembers
public final class AdMobMediationNativeUtils: NSObject, PrebidMediationDelegate {
    public let gadRequest: GoogleMobileAds.Request

    public init(gadRequest: GoogleMobileAds.Request) {
        self.gadRequest = gadRequest
        super.init()
    }

    public func setResponseToLocalExtras(responseId: String, keywords: [String: String]) {
        let extras = CustomEventExtras()
        extras.setExtras(
            [AdMobConstants.PrebidAdMobResponseIdKey: responseId, AdMobConstants.PrebidAdMobKeywordsKey: keywords],
            forLabel: AdMobConstants.PrebidAdMobEventExtrasLabel
        )
        gadRequest.register(extras)
        let own = (gadRequest.keywords ?? []).filter { !$0.hasPrefix("hb_") }
        gadRequest.keywords = own + keywords.map { "\($0.key):\($0.value)" }.sorted()
    }

    public func handleKeywordsUpdate(keywords: [String: String]) {}
    public func canPerformRefresh() -> Bool { false }
}

private extension String {
    var nilIfEmpty: String? { isEmpty ? nil : self }
}
