import UIKit
import AppLovinSDK
import PrebidMobileKMP

// The adapter MAX calls for the Prebid network of a mediation group (custom network class
// `PrebidMAXMediationAdapter`, with the bid's keywords as its custom parameters), and the "mediation utils" that leave
// the response id in the MAX ad's local extra parameters. The bid store and the parameter check are PrebidMobileKMP's
// PrebidMediation, shared with Android. Native ads come from a `MediationNativeAdUnit` with `MAXMediationNativeUtils`.

@objcMembers
public final class MAXConstants: NSObject {
    /// Key of the response id in the MAX ad's local extra parameters (the Android adapter's `EXTRA_RESPONSE_ID`).
    public static let PrebidMAXResponseIdKey = "PrebidMaxMediationAdapterExtraResponseId"
    /// Key of the bid's keywords there (Android `EXTRA_KEYWORDS_ID`).
    public static let PrebidMAXKeywordsKey = "PrebidMaxMediationAdapterExtraKeywordsId"
}

/// The custom parameters of the Prebid network in the MAX dashboard: the keywords the bid must have.
public let MAXCustomParametersKey = "custom_parameters"

private func strings(_ values: [String: Any]?) -> [String: String]? {
    guard let values, !values.isEmpty else { return nil }
    return values.reduce(into: [String: String]()) { result, entry in
        if let string = entry.value as? String { result[entry.key] = string }
        else if let number = entry.value as? NSNumber { result[entry.key] = number.stringValue }
    }
}

/// What `takeBid` found: the bid, or the MAX error to report (`MAAdapterError` is no Swift `Error`).
private enum TakenBid {
    case success(MediationBid)
    case failure(MAAdapterError)
}

@objc(PrebidMAXMediationAdapter)
public final class PrebidMAXMediationAdapter: ALMediationAdapter, MAAdViewAdapter, MAInterstitialAdapter, MARewardedAdapter, MANativeAdAdapter {
    private var bannerView: PrebidMobileKMP.BannerView?
    private var interstitial: InterstitialRenderingAdUnit?
    private var rewarded: RewardedAdUnit?
    private var bannerListener: BannerListener?
    private var interstitialListener: InterstitialListener?
    private var rewardedListener: RewardedListener?
    private var nativeListener: NativeListener?

    public override func initialize(with parameters: MAAdapterInitializationParameters, completionHandler: @escaping (MAAdapterInitializationStatus, String?) -> Void) {
        if PrebidMobile.shared.isSdkInitialized {
            completionHandler(.initializedSuccess, nil)
        } else {
            completionHandler(.initializedFailure, "Please initialize Prebid Mobile SDK")
        }
    }

    public override var sdkVersion: String { PrebidMobile.shared.sdkVersion }
    public override var adapterVersion: String { PrebidMobile.shared.sdkVersion }

    public override func destroy() {
        bannerView?.destroy()
        interstitial?.destroy()
        rewarded?.destroy()
        bannerView = nil
        interstitial = nil
        rewarded = nil
        bannerListener = nil
        interstitialListener = nil
        rewardedListener = nil
        nativeListener = nil
        super.destroy()
    }

    /// The bid the mediation ad unit left under the response id of the MAX request, if its keywords match the network's.
    private func takeBid(_ parameters: MAAdapterResponseParameters) -> TakenBid {
        let custom = strings(parameters.customParameters) ?? strings(parameters.serverParameters[MAXCustomParametersKey] as? [String: Any])
        guard let custom else { return .failure(MAAdapterError(code: 1001, errorString: "Parameters are empty!")) }
        let responseId = parameters.localExtraParameters[MAXConstants.PrebidMAXResponseIdKey] as? String
        let result = PrebidMediation.shared.takeBid(responseId: responseId, serverParameters: custom)
        if let bid = result.bid { return .success(bid) }
        switch result.error {
        case .emptyResponseId?: return .failure(MAAdapterError(code: 1002, errorString: "Response id is null"))
        case .parametersDoNotMatch?: return .failure(MAAdapterError(code: 1003, errorString: "Parameters don't match"))
        default: return .failure(MAAdapterError(code: 1004, errorString: "There's no response for id: \(responseId ?? "")"))
        }
    }

    private static func failed(_ code: Int, _ error: PrebidAdError) -> MAAdapterError {
        MAAdapterError(code: code, errorString: "Ad failed: \(error.message)")
    }

    // MARK: MANativeAdAdapter

    public func loadNativeAd(for parameters: MAAdapterResponseParameters, andNotify delegate: MANativeAdAdapterDelegate) {
        let custom = strings(parameters.customParameters) ?? strings(parameters.serverParameters[MAXCustomParametersKey] as? [String: Any])
        guard let custom else {
            return delegate.didFailToLoadNativeAdWithError(MAAdapterError(code: 1001, errorString: "Parameters are empty!"))
        }
        guard let cacheId = parameters.localExtraParameters[MAXConstants.PrebidMAXResponseIdKey] as? String else {
            return delegate.didFailToLoadNativeAdWithError(MAAdapterError(code: 1002, errorString: "Response id is null"))
        }
        guard let keywords = strings(parameters.localExtraParameters[MAXConstants.PrebidMAXKeywordsKey] as? [String: Any]) else {
            return delegate.didFailToLoadNativeAdWithError(MAAdapterError(code: 1005, errorString: "Keywords are null"))
        }
        guard PrebidMediation.shared.parametersMatch(serverParameters: custom, keywords: keywords) else {
            return delegate.didFailToLoadNativeAdWithError(MAAdapterError(code: 1006, errorString: "Parameters don't match"))
        }
        DispatchQueue.main.async {
            guard let ad = PrebidMediation.shared.nativeAd(cacheId: cacheId) else {
                return delegate.didFailToLoadNativeAdWithError(MAAdapterError(code: 1007, errorString: "Can't get prebid native ad"))
            }
            let listener = NativeListener(delegate: delegate)
            self.nativeListener = listener
            delegate.didLoadAd(for: PrebidMAUnifiedNativeAd(nativeAd: ad, listener: listener), withExtraInfo: nil)
        }
    }

    // MARK: MAAdViewAdapter

    public func loadAdViewAd(for parameters: MAAdapterResponseParameters, adFormat: MAAdFormat, andNotify delegate: MAAdViewAdapterDelegate) {
        switch takeBid(parameters) {
        case .failure(let error):
            delegate.didFailToLoadAdViewAdWithError(error)
        case .success(let bid):
            let view = PrebidMobileKMP.BannerView(mediationBid: bid)
            let listener = BannerListener(view: view, delegate: delegate)
            view.listener = listener
            bannerListener = listener
            bannerView = view
            view.loadAd()
        }
    }

    private final class BannerListener: NSObject, BannerViewListener {
        private let view: PrebidMobileKMP.BannerView
        private weak var delegate: MAAdViewAdapterDelegate?
        private var loaded = false

        init(view: PrebidMobileKMP.BannerView, delegate: MAAdViewAdapterDelegate) {
            self.view = view
            self.delegate = delegate
        }

        func onAdLoaded() {
            guard !loaded else { return }
            loaded = true
            delegate?.didLoadAd(forAdView: view.view)
        }

        func onAdFailed(error: PrebidAdError) { delegate?.didFailToLoadAdViewAdWithError(PrebidMAXMediationAdapter.failed(2001, error)) }
        func onAdDisplayed() { delegate?.didDisplayAdViewAd() }
        func onAdClicked() { delegate?.didClickAdViewAd() }
        func onAdClosed() { delegate?.didCollapseAdViewAd() }
    }

    // MARK: MAInterstitialAdapter

    public func loadInterstitialAd(for parameters: MAAdapterResponseParameters, andNotify delegate: MAInterstitialAdapterDelegate) {
        switch takeBid(parameters) {
        case .failure(let error):
            delegate.didFailToLoadInterstitialAdWithError(error)
        case .success(let bid):
            let unit = InterstitialRenderingAdUnit(mediationBid: bid)
            let listener = InterstitialListener(delegate: delegate)
            unit.listener = listener
            interstitialListener = listener
            interstitial = unit
            unit.loadAd()
        }
    }

    public func showInterstitialAd(for parameters: MAAdapterResponseParameters, andNotify delegate: MAInterstitialAdapterDelegate) {
        guard let interstitial, interstitial.isLoaded, let controller = topViewController() else {
            return delegate.didFailToDisplayInterstitialAdWithError(MAAdapterError(code: 2003, errorString: "Ad is not loaded"))
        }
        interstitial.show(controller: controller)
    }

    private final class InterstitialListener: NSObject, InterstitialAdUnitListener {
        private weak var delegate: MAInterstitialAdapterDelegate?
        private var loaded = false
        init(delegate: MAInterstitialAdapterDelegate) { self.delegate = delegate }

        func onAdLoaded() {
            loaded = true
            delegate?.didLoadInterstitialAd()
        }

        func onAdFailed(error: PrebidAdError) {
            if loaded { delegate?.didFailToDisplayInterstitialAdWithError(PrebidMAXMediationAdapter.failed(2002, error)) }
            else { delegate?.didFailToLoadInterstitialAdWithError(PrebidMAXMediationAdapter.failed(2001, error)) }
        }

        func onAdDisplayed() { delegate?.didDisplayInterstitialAd() }
        func onAdClicked() { delegate?.didClickInterstitialAd() }
        func onAdClosed() { delegate?.didHideInterstitialAd() }
    }

    // MARK: MARewardedAdapter

    public func loadRewardedAd(for parameters: MAAdapterResponseParameters, andNotify delegate: MARewardedAdapterDelegate) {
        switch takeBid(parameters) {
        case .failure(let error):
            delegate.didFailToLoadRewardedAdWithError(error)
        case .success(let bid):
            configureReward(for: parameters)
            let unit = RewardedAdUnit(mediationBid: bid)
            let listener = RewardedListener(adapter: self, delegate: delegate)
            unit.listener = listener
            rewardedListener = listener
            rewarded = unit
            unit.loadAd()
        }
    }

    public func showRewardedAd(for parameters: MAAdapterResponseParameters, andNotify delegate: MARewardedAdapterDelegate) {
        guard let rewarded, rewarded.isLoaded, let controller = topViewController() else {
            return delegate.didFailToDisplayRewardedAdWithError(MAAdapterError(code: 2003, errorString: "Ad is not loaded"))
        }
        rewarded.show(controller: controller)
    }

    private final class RewardedListener: NSObject, RewardedAdUnitListener {
        private weak var adapter: PrebidMAXMediationAdapter?
        private weak var delegate: MARewardedAdapterDelegate?
        private var loaded = false
        private var rewarded = false

        init(adapter: PrebidMAXMediationAdapter, delegate: MARewardedAdapterDelegate) {
            self.adapter = adapter
            self.delegate = delegate
        }

        func onAdLoaded() {
            loaded = true
            delegate?.didLoadRewardedAd()
        }

        func onAdFailed(error: PrebidAdError) {
            if loaded { delegate?.didFailToDisplayRewardedAdWithError(PrebidMAXMediationAdapter.failed(2002, error)) }
            else { delegate?.didFailToLoadRewardedAdWithError(PrebidMAXMediationAdapter.failed(2001, error)) }
        }

        func onAdDisplayed() { delegate?.didDisplayRewardedAd() }
        func onAdClicked() { delegate?.didClickRewardedAd() }
        func onUserEarnedReward(reward: Reward?) { rewarded = true }

        func onAdClosed() {
            // MAX's reward (from the dashboard), given when the ad rewarded or the network is set to always reward.
            if let adapter, rewarded || adapter.shouldAlwaysRewardUser {
                delegate?.didRewardUser(with: adapter.reward)
            }
            delegate?.didHideRewardedAd()
        }
    }

    private func topViewController() -> UIViewController? {
        let windows = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.flatMap { $0.windows }
        var top = (windows.first { $0.isKeyWindow } ?? windows.first)?.rootViewController
        while let presented = top?.presentedViewController { top = presented }
        return top
    }
}

// MARK: - Mediation utils

/// Leaves the response id and keywords in a MAX ad's local extra parameters.
private final class NativeListener: NSObject, PrebidNativeAdEventListener {
    weak var delegate: MANativeAdAdapterDelegate?

    init(delegate: MANativeAdAdapterDelegate) { self.delegate = delegate }

    func onAdClicked() { delegate?.didClickNativeAd() }
    func onAdImpression() { delegate?.didDisplayNativeAd(withExtraInfo: nil) }
    func onAdExpired() {}
}

/// A MAX native ad whose views Prebid tracks: impressions and clicks go to the native bid's trackers.
@objcMembers
public final class PrebidMAUnifiedNativeAd: MANativeAd {
    public let nativeAd: PrebidNativeAd
    private let listener: PrebidNativeAdEventListener

    init(nativeAd: PrebidNativeAd, listener: PrebidNativeAdEventListener) {
        self.nativeAd = nativeAd
        self.listener = listener
        super.init(format: .native) { builder in
            builder.title = nativeAd.__title
            builder.advertiser = nativeAd.__sponsoredBy
            builder.body = nativeAd.description_
            builder.callToAction = nativeAd.__callToAction
            if let url = URL(string: nativeAd.__iconUrl), !nativeAd.__iconUrl.isEmpty { builder.icon = MANativeAdImage(url: url) }
            if let url = URL(string: nativeAd.__imageUrl), !nativeAd.__imageUrl.isEmpty { builder.mainImage = MANativeAdImage(url: url) }
        }
    }

    @discardableResult
    public override func prepare(forInteractionClickableViews clickableViews: [UIView], withContainer container: UIView) -> Bool {
        super.prepare(forInteractionClickableViews: clickableViews, withContainer: container)
        return nativeAd.registerView(container: container, clickableViews: clickableViews, listener: listener)
    }
}

/// The `PrebidMediationDelegate` of a `MediationNativeAdUnit` for a MAX `MANativeAdLoader`: load the native ad in
/// the `fetchDemand` completion.
@objcMembers
public final class MAXMediationNativeUtils: NSObject, PrebidMediationDelegate {
    public let nativeAdLoader: MANativeAdLoader

    public init(nativeAdLoader: MANativeAdLoader) {
        self.nativeAdLoader = nativeAdLoader
        super.init()
    }

    public func setResponseToLocalExtras(responseId: String, keywords: [String: String]) {
        store(responseId: responseId, keywords: keywords) { nativeAdLoader.setLocalExtraParameterForKey($0, value: $1) }
    }

    public func handleKeywordsUpdate(keywords: [String: String]) {}
    public func canPerformRefresh() -> Bool { false }
}

private func store(responseId: String, keywords: [String: String], _ set: (String, Any?) -> Void) {
    set(MAXConstants.PrebidMAXResponseIdKey, responseId)
    set(MAXConstants.PrebidMAXKeywordsKey, keywords)
}

/// The `PrebidMediationDelegate` of a `MediationBannerAdUnit` for a MAX `MAAdView`: load the ad view in the
/// `fetchDemand` completion.
@objcMembers
public final class MAXMediationBannerUtils: NSObject, PrebidMediationDelegate {
    public private(set) weak var adView: MAAdView?

    public init(adView: MAAdView) {
        self.adView = adView
        super.init()
    }

    public func setResponseToLocalExtras(responseId: String, keywords: [String: String]) {
        store(responseId: responseId, keywords: keywords) { adView?.setLocalExtraParameterForKey($0, value: $1) }
    }

    public func handleKeywordsUpdate(keywords: [String: String]) {}

    public func canPerformRefresh() -> Bool {
        guard let adView else { return false }
        return PrebidMediation.shared.isOnScreen(view: adView)
    }
}

/// The `PrebidMediationDelegate` of a `MediationInterstitialAdUnit` for a MAX `MAInterstitialAd`.
@objcMembers
public final class MAXMediationInterstitialUtils: NSObject, PrebidMediationDelegate {
    public private(set) weak var interstitialAd: MAInterstitialAd?

    public init(interstitialAd: MAInterstitialAd) {
        self.interstitialAd = interstitialAd
        super.init()
    }

    public func setResponseToLocalExtras(responseId: String, keywords: [String: String]) {
        store(responseId: responseId, keywords: keywords) { interstitialAd?.setLocalExtraParameterForKey($0, value: $1) }
    }

    public func handleKeywordsUpdate(keywords: [String: String]) {}
    public func canPerformRefresh() -> Bool { false }
}

/// The `PrebidMediationDelegate` of a `MediationRewardedAdUnit` for a MAX `MARewardedAd`.
@objcMembers
public final class MAXMediationRewardedUtils: NSObject, PrebidMediationDelegate {
    public private(set) weak var rewardedAd: MARewardedAd?

    public init(rewardedAd: MARewardedAd) {
        self.rewardedAd = rewardedAd
        super.init()
    }

    public func setResponseToLocalExtras(responseId: String, keywords: [String: String]) {
        store(responseId: responseId, keywords: keywords) { rewardedAd?.setLocalExtraParameterForKey($0, value: $1) }
    }

    public func handleKeywordsUpdate(keywords: [String: String]) {}
    public func canPerformRefresh() -> Bool { false }
}
