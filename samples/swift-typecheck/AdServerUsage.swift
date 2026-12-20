import UIKit
import PrebidMobileKMP

// Phase 4 from Swift: a primary ad server's event handler and the mediation ad units, as a thin Swift adapter
// (GAM, AdMob, MAX) would use them.

/// The ad server SDK's banner, wrapped for the shared GAM logic.
final class SwiftAdServerBanner: AdServerBannerAd {
    let listener: AdServerAdListener
    let banner = UIView()
    init(_ listener: AdServerAdListener) { self.listener = listener }
    var view: UIView { banner }
    var adSize: AdSize? { AdSize(width: 320, height: 50) }
    func load(targeting: [String: String]?) {
        listener.onAdServerLoaded()
        listener.onAdServerAppEvent(name: AdServerAdListenerCompanion.shared.APP_EVENT)
    }
    func recordImpression() {}
    func setManualImpressionsEnabled(enabled: Bool) {}
    func destroy() {}
}

final class SwiftAdServerFullScreen: AdServerFullScreenAd {
    let listener: AdServerAdListener
    init(_ listener: AdServerAdListener) { self.listener = listener }
    var isReady: Bool { true }
    func load(targeting: [String: String]?) { listener.onAdServerLoaded() }
    func show(presenter: Any?) {
        listener.onAdServerDisplayed()
        listener.onAdServerReward(reward: Reward(type: "coins", count: 1, extJson: nil))
        listener.onAdServerClosed()
    }
    func destroy() {}
}

/// A handler written wholly in Swift.
final class SwiftBannerHandler: BannerEventHandler {
    var adSizes: [AdSize] { [AdSize(width: 320, height: 50)] }
    var listener: BannerEventListener?
    func setBannerEventListener(listener: BannerEventListener) { self.listener = listener }
    func requestAd(bid: PrebidBid?) {
        if let bid, bid.price > 0, bid.targeting["hb_pb"] != nil { listener?.onPrebidSdkWin() }
        else { listener?.onAdServerWin(view: UIView(), adSize: nil) }
    }
    func trackImpression() {}
    func destroy() {}
}

/// Factories are protocols in Swift: one small class each.
final class SwiftBannerFactory: AdServerBannerAdFactory {
    func create(listener: AdServerAdListener) -> AdServerBannerAd? { SwiftAdServerBanner(listener) }
}

final class SwiftFullScreenFactory: AdServerFullScreenAdFactory {
    func create(listener: AdServerAdListener) -> AdServerFullScreenAd? { SwiftAdServerFullScreen(listener) }
}

final class SwiftMediationDelegate: PrebidMediationDelegate {
    var extras: [String: Any] = [:]
    func setResponseToLocalExtras(responseId: String, keywords: [String: String]) { extras["responseId"] = responseId }
    func handleKeywordsUpdate(keywords: [String: String]) {}
    func canPerformRefresh() -> Bool { true }
}

func adServerUsage(viewController: UIViewController) {
    let gamLike = AdServerBannerEventHandler(adServerName: "GAM", adSizes: [AdSize(width: 320, height: 50)], factory: SwiftBannerFactory())
    let banner = BannerView(configId: "config", eventHandler: gamLike)
    banner.listener = nil
    banner.loadAd()
    _ = BannerView(configId: "config", eventHandler: SwiftBannerHandler())

    let fullScreen = AdServerInterstitialEventHandler(adServerName: "GAM", factory: SwiftFullScreenFactory())
    let interstitial = InterstitialRenderingAdUnit(configId: "config", adUnitFormats: [AdUnitFormat.banner], eventHandler: fullScreen)
    interstitial.loadAd()
    let rewarded = RewardedAdUnit(configId: "config", eventHandler: fullScreen)
    rewarded.loadAd()

    // Mediation: the ad unit leaves its bid for the adapter, which takes it back by response id.
    let delegate = SwiftMediationDelegate()
    let mediationBanner = MediationBannerAdUnit(configId: "config", adSize: AdSize(width: 320, height: 50), delegate: delegate)
    mediationBanner.refreshIntervalSeconds = 60
    mediationBanner.fetchDemand { code in print(code) }
    _ = MediationInterstitialAdUnit(configId: "config", formats: [AdUnitFormat.banner, AdUnitFormat.video], delegate: delegate)
    let mediationRewarded = MediationRewardedAdUnit(configId: "config", delegate: delegate)
    mediationRewarded.isMuted = true

    let serverParameters = PrebidMediation.shared.parseServerParameters(json: "{\"hb_pb\":\"0.10\"}")
    let result = PrebidMediation.shared.takeBid(responseId: delegate.extras["responseId"] as? String, serverParameters: serverParameters)
    if let bid = result.bid {
        print(bid.responseId, bid.price, bid.targeting)
        let adapterBanner = BannerView(mediationBid: bid)
        viewController.view.addSubview(adapterBanner.view)
        adapterBanner.loadAd()
        _ = InterstitialRenderingAdUnit(mediationBid: bid)
        _ = RewardedAdUnit(mediationBid: bid)
    } else if result.error == MediationError.parametersDoNotMatch {
        print("Prebid's line item does not match the bid")
    }
    print(ResultCode.thirdParty)
}
