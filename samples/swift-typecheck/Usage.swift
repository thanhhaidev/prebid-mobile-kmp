// Compiled (typecheck only) against the XCFramework by scripts/swift_typecheck.sh,
// to keep the Swift-facing API usable. Mirrors the snippets in README.md.
import Foundation
import UIKit
@preconcurrency import PrebidMobileKMP

/// Stand-in for GoogleMobileAds' GAMRequest: anything with a `customTargeting` dictionary works.
final class FakeGAMRequest: NSObject {
    @objc var customTargeting: [String: Any]? = nil
}

@MainActor
func setUpPrebid() {
    let prebid = PrebidMobile.shared
    prebid.prebidServerAccountId = "0689a263-318d-448b-a3d4-b02e8a709d9d"
    prebid.prebidServerHost = "https://prebid-server.example.com/openrtb2/auction"
    prebid.timeoutMillis = 3_000
    prebid.addCustomHeader(name: "X-App", value: "demo")

    let targeting = TargetingParams.shared
    targeting.gdprConsentString = "BOMyQRvOMyQRvABABBAAABAAAAAAEA"
    targeting.addUserKeyword(keyword: "sports")
    targeting.addExtData(key: "section", value: "home")
    targeting.setUserLatLng(latitude: KotlinDouble(double: 21.03), longitude: KotlinDouble(double: 105.85))
    targeting.externalUserIds = [
        ExternalUserId(source: "adserver.org", uniqueIds: [ExternalUserIdUniqueId(id: "tdid", atype: 1)])
    ]

    prebid.initializeSdk { status in
        print("Prebid initialized: \(status)")
    }
}

@MainActor
func loadBanner() async throws {
    let adUnit = BannerAdUnit(configId: "prebid-demo-banner-320-50", width: 320, height: 50, formats: [AdUnitFormat.banner])
    adUnit.addAdditionalSize(width: 300, height: 250)
    adUnit.gpid = "/1234/home/banner"
    adUnit.autoRefreshInterval = 60

    // Original API with GAM: keywords go straight into the request.
    let request = FakeGAMRequest()
    adUnit.fetchDemand(adObject: request) { resultCode in
        if resultCode == ResultCode.success {
            print("Targeting: \(request.customTargeting ?? [:])")
        }
    }

    // Or get the keywords and pass them to any ad server.
    adUnit.fetchDemandBidInfo { bidInfo in
        print(bidInfo.resultCode, bidInfo.targetingKeywords ?? [:])
    }

    // Swift concurrency.
    let info = try await adUnit.fetchDemand()
    if info.resultCode == .success, let keywords = info.targetingKeywords {
        print(keywords["hb_pb"] ?? "-")
    }
    adUnit.stopAutoRefresh()
}

@MainActor
func loadNative() {
    let adUnit = NativeAdUnit(configId: "prebid-demo-native")
    adUnit.nativeParameters.contextType = NativeParametersContextType.socialCentric
    adUnit.nativeParameters.addAsset(asset: NativeTitleAsset(length: 90, required: true))
    let image = NativeImageAsset(minWidth: 200, minHeight: 200, required: true)
    image.imageType = NativeImageAssetImageType.main
    adUnit.nativeParameters.addAsset(asset: image)
    let dict = NSMutableDictionary()
    adUnit.fetchDemand(adObject: dict) { _ in
        if let id = adUnit.nativeCacheId, let bid = CacheManager.shared.get(cacheId: id) {
            print(bid)
        }
    }
}

// Phase 2: multiformat, identity, events.
final class LoggingDelegate: NSObject, PrebidEventDelegate {
    func onBidResponse(request: String, response: String) { print(response.count) }
}

final class MyIdProvider: NSObject, ExtendedIdProvider {
    let providerInfo = ExtendedIdProviderInfo(name: "my-id", version: "1.0")
    func getExtendedIds() -> [any ExtendedId] {
        [ExternalUserId(source: "example.com", uniqueIds: [ExternalUserIdUniqueId(id: "x", atype: 1)])]
    }
}

@MainActor
func loadMultiformat() async throws {
    PrebidMobile.shared.shareGeoLocation = true
    PrebidMobile.shared.__kmpEventDelegate = LoggingDelegate()
    TargetingParams.shared.sendSharedId = true
    TargetingParams.shared.sourceapp = "1234567890"
    TargetingParams.shared.registerExtendedIdProvider(provider: MyIdProvider())

    let banner = BannerParameters()
    // Members whose iOS type differs read `__name` without the PrebidMobile module (it gives `adSizes: [CGSize]?`).
    banner.__kmpAdSizes = Set([AdSize(width: 320, height: 50)])
    let request = PrebidRequest()
    request.bannerParameters = banner
    request.videoParameters = VideoParameters(mimes: ["video/mp4"])
    request.gpid = "/1234/multi"

    let adUnit = PrebidAdUnit(configId: "prebid-demo-multiformat")
    adUnit.fetchDemand(adObject: FakeGAMRequest(), request: request) { info in
        print(info.price ?? 0, info.currency ?? "", info.isTopBidFiltered)
    }
    adUnit.fetchDemandBidInfo(request: request) { info in print(info.resultCode) }
    let info = try await adUnit.fetchDemand(request: request)
    print(info.requestId ?? "", info.events[BidInfo.companion.EVENT_WIN] ?? "")
}

final class NativeEvents: PrebidNativeAdEventListener {
    func onAdClicked() { print("clicked") }
    func onAdImpression() { print("impression") }
    func onAdExpired() { print("expired") }
}

@MainActor
func trackImpressions(bannerView: UIView, nativeContainer: UIView, ctaButton: UIButton, cacheId: String) {
    let banner = BannerAdUnit(configId: "prebid-demo-banner-320-50", width: 320, height: 50, formats: [AdUnitFormat.banner])
    banner.activatePrebidImpressionTracker(adView: bannerView)

    let interstitial = InterstitialAdUnit(configId: "prebid-demo-display-interstitial", formats: [AdUnitFormat.banner])
    interstitial.activateInterstitialPrebidImpressionTracker()

    guard let ad = PrebidNativeAd.companion.create(cacheId: cacheId) else { return }
    print(ad.__title, ad.description, ad.__callToAction, ad.__iconUrl, ad.__imageUrl, ad.isExpired)
    _ = ad.registerView(container: nativeContainer, clickableViews: [ctaButton], listener: NativeEvents())
}

final class RenderingEvents: BannerViewListener, InterstitialAdUnitListener {
    func onAdLoaded() { print("loaded") }
    func onAdDisplayed() { print("displayed") }
    func onAdFailed(error: PrebidAdError) { print(error.resultCode, error.message) }
    func onAdClicked() { print("clicked") }
    func onAdClosed() { print("closed") }
}

@MainActor
func renderingApi(parent: UIView, viewController: UIViewController) {
    let events = RenderingEvents()
    let banner = BannerView(
        configId: "prebid-demo-banner-320-50",
        adSize: AdSize(width: 320, height: 50)
    )
    banner.listener = events
    banner.refreshIntervalSeconds = 30
    parent.addSubview(banner.view)
    banner.loadAd()

    let interstitial = InterstitialRenderingAdUnit(configId: "prebid-demo-display-interstitial-320-480")
    interstitial.listener = events
    interstitial.loadAd()
    if interstitial.isLoaded {
        interstitial.show(controller: viewController)
    }

    // Video: in a banner, and full screen with a 5 s skip delay.
    let videoBanner = BannerView(configId: "prebid-demo-video-outstream", adSize: AdSize(width: 300, height: 250))
    videoBanner.adUnitFormats = [AdUnitFormat.video]
    let params = VideoParameters(mimes: ["video/mp4"])
    params.protocols = [SignalsProtocols.companion.VAST_3_0]
    videoBanner.videoParameters = params
    videoBanner.loadAd()

    let videoInterstitial = InterstitialRenderingAdUnit(configId: "prebid-demo-video-interstitial", adUnitFormats: [AdUnitFormat.video])
    videoInterstitial.skipDelay = 5
    videoInterstitial.isMuted = true
    videoInterstitial.isSoundButtonVisible = true
    videoInterstitial.loadAd()

    let rewarded = RewardedAdUnit(configId: "prebid-demo-video-rewarded")
    rewarded.listener = RewardedEvents()
    rewarded.loadAd()
    if rewarded.isLoaded {
        rewarded.show(controller: viewController)
    }

    // SKOverlay and plugin renderers.
    rewarded.supportSKOverlay = true
    videoInterstitial.supportSKOverlay = true
    let renderer = SwiftRenderer()
    PrebidMobilePluginRegister.shared.registerPlugin(renderer: renderer)
    _ = PrebidMobilePluginRegister.shared.containsPlugin(renderer: renderer)
    _ = PrebidMobilePluginRegister.shared.containsPlugin(name: PrebidMobilePluginRegister.shared.PREBID_MOBILE_RENDERER_NAME)
    PrebidMobilePluginRegister.shared.unregisterPlugin(renderer: renderer)
}

final class SwiftRenderer: PrebidMobilePluginRenderer {
    let name = "SwiftRenderer"
    let version = "1.0"
    let dataJson: String? = nil
    let sendsWinNotice = true
    func isSupportRenderingFor(adUnit: PluginAdUnit) -> Bool { adUnit.formats.contains(AdUnitFormat.banner) }
    func createBannerView(container: UIView, bid: PluginBid, listener: BannerViewListener) -> UIView? {
        let label = UILabel()
        label.text = bid.adm
        _ = (bid.bidJson, bid.adUnit.configId, bid.adUnit.sizes, bid.adUnit.isRewarded)
        listener.onAdLoaded()
        return label
    }
    func createInterstitialController(context: PlatformContext?, bid: PluginBid, listener: PluginInterstitialListener) -> PluginInterstitialController? {
        SwiftInterstitial(listener)
    }
}

final class SwiftInterstitial: PluginInterstitialController {
    let listener: PluginInterstitialListener
    init(_ listener: PluginInterstitialListener) { self.listener = listener; listener.onAdLoaded() }
    func show(presenter: Any?) {
        listener.onAdDisplayed()
        listener.onUserEarnedReward(reward: nil)
    }
    func destroy() {}
}

final class RewardedEvents: RewardedAdUnitListener {
    func onAdLoaded() {}
    func onAdDisplayed() {}
    func onAdFailed(error: PrebidAdError) {}
    func onAdClicked() {}
    func onAdClosed() {}
    func onUserEarnedReward(reward: Reward?) {
        if let reward { print(reward.type, reward.count, reward.extJson ?? "") }
    }
}
