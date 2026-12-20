import UIKit
import GoogleMobileAds
import AppLovinSDK
@preconcurrency import PrebidMobileKMP
import PrebidMobileGAMEventHandlers
import PrebidMobileAdMobAdapters
import PrebidMobileMAXAdapters

/// What an example gets from its screen.
protocol ExampleHost: AnyObject {
    var viewController: UIViewController { get }
    /// Where a banner or native ad goes.
    var container: UIView { get }
    /// Seconds between banner refreshes, from the settings; 0 is off.
    var refreshSeconds: Int { get }
    func log(_ event: String, _ kind: EventKind)
    /// A full-screen ad is ready (or not): the screen enables its Show button.
    func setReady(_ ready: Bool)
}

extension ExampleHost {
    func log(_ event: String) { log(event, .info) }

    /// Puts [view] in the middle of the ad container at [size].
    func place(_ view: UIView, size: CGSize) {
        view.translatesAutoresizingMaskIntoConstraints = false
        container.addSubview(view)
        NSLayoutConstraint.activate([
            view.centerXAnchor.constraint(equalTo: container.centerXAnchor),
            view.centerYAnchor.constraint(equalTo: container.centerYAnchor),
            view.widthAnchor.constraint(equalToConstant: size.width),
            view.heightAnchor.constraint(equalToConstant: size.height),
            container.heightAnchor.constraint(greaterThanOrEqualToConstant: size.height + 16),
        ])
    }

    func logResult(_ code: ResultCode) {
        log("Prebid fetchDemand: \(code.name)", code == ResultCode.success ? .success : .error)
    }

    func logResult(_ info: BidInfo) {
        logResult(info.resultCode)
        if let pb = info.targetingKeywords?["hb_pb"] {
            log("Prebid bid: hb_pb=\(pb), hb_bidder=\(info.targetingKeywords?["hb_bidder"] ?? "-")")
        }
    }
}

enum EventKind { case info, success, error }

/// One ad of the demo: `load` runs when the screen opens and on Reload, `show` on Show for full-screen ads.
class AdExample {
    var isFullScreen: Bool { false }
    func load(_ host: ExampleHost) {}
    func show(_ host: ExampleHost) {}
    func destroy() {}
}

/// Logs the KMP SDK's ad events on the example screen.
final class PrebidEvents: NSObject, BannerViewListener, InterstitialAdUnitListener, RewardedAdUnitListener {
    weak var host: ExampleHost?
    init(_ host: ExampleHost) { self.host = host }
    func onAdLoaded() { host?.log("Prebid: loaded", .success); host?.setReady(true) }
    func onAdDisplayed() { host?.log("Prebid: displayed", .success) }
    func onAdFailed(error: PrebidAdError) { host?.log("Prebid: failed (\(error.resultCode.name)) \(error.message)", .error) }
    func onAdClicked() { host?.log("Prebid: clicked") }
    func onAdClosed() { host?.log("Prebid: closed"); host?.setReady(false) }
    func onUserEarnedReward(reward: Reward?) { host?.log("Prebid: reward \(reward?.type ?? "-") \(reward?.count ?? 0)", .success) }
}

// MARK: - Shared request parameters

func bannerParameters() -> BannerParameters {
    let parameters = BannerParameters()
    parameters.api = [SignalsApi.companion.MRAID_3, SignalsApi.companion.OMID_1]
    return parameters
}

func videoParameters(_ placement: SignalsPlacement) -> VideoParameters {
    let parameters = VideoParameters(mimes: ["video/x-flv", "video/mp4"])
    parameters.protocols = [SignalsProtocols.companion.VAST_2_0, SignalsProtocols.companion.VAST_3_0, SignalsProtocols.companion.VAST_4_0]
    parameters.playbackMethod = [SignalsPlaybackMethod.companion.AutoPlaySoundOff]
    parameters.api = [SignalsApi.companion.VPAID_1, SignalsApi.companion.VPAID_2]
    parameters.placement = placement
    return parameters
}

/// The native request of Prebid's demo apps: title, icon, main image, sponsor, description and call to action.
func addDemoAssets(_ parameters: NativeParameters) {
    parameters.contextType = NativeParametersContextType.socialCentric
    parameters.placementType = NativeParametersPlacementType.contentFeed
    parameters.contextSubtype = NativeParametersContextSubtype.generalSocial
    parameters.addAsset(asset: NativeTitleAsset(length: 90, required: true))
    let icon = NativeImageAsset(minWidth: 20, minHeight: 20, required: true)
    icon.imageType = NativeImageAssetImageType.icon
    parameters.addAsset(asset: icon)
    let image = NativeImageAsset(minWidth: 200, minHeight: 200, required: true)
    image.imageType = NativeImageAssetImageType.main
    parameters.addAsset(asset: image)
    parameters.addAsset(asset: NativeDataAsset(dataType: NativeDataAsset.DataType.sponsored, required: true))
    parameters.addAsset(asset: NativeDataAsset(dataType: NativeDataAsset.DataType.description_, required: true))
    parameters.addAsset(asset: NativeDataAsset(dataType: NativeDataAsset.DataType.ctaText, required: true))
    parameters.addEventTracker(tracker: NativeEventTracker(event: NativeEventTrackerEventType.impression,
                                                           methods: [NativeEventTrackerTrackingMethod.image, NativeEventTrackerTrackingMethod.js]))
}

// MARK: - GAM, original API

/// GAM's banner callbacks, logged.
final class GAMBannerLog: NSObject, GoogleMobileAds.BannerViewDelegate {
    weak var host: ExampleHost?
    let name: String
    init(_ host: ExampleHost, name: String = "GAM") { self.host = host; self.name = name }
    func bannerViewDidReceiveAd(_ bannerView: GoogleMobileAds.BannerView) {
        let network = bannerView.responseInfo?.loadedAdNetworkResponseInfo?.adNetworkClassName ?? "?"
        host?.log("\(name): loaded \(Int(bannerView.adSize.size.width))x\(Int(bannerView.adSize.size.height)) by \(network)", .success)
    }
    func bannerView(_ bannerView: GoogleMobileAds.BannerView, didFailToReceiveAdWithError error: Error) {
        host?.log("\(name): failed \(error.localizedDescription)", .error)
    }
    func bannerViewDidRecordImpression(_ bannerView: GoogleMobileAds.BannerView) { host?.log("\(name): impression") }
    func bannerViewDidRecordClick(_ bannerView: GoogleMobileAds.BannerView) { host?.log("\(name): clicked") }
}

/// Full-screen callbacks of GAM and AdMob ads, logged.
final class FullScreenLog: NSObject, FullScreenContentDelegate {
    weak var host: ExampleHost?
    let name: String
    init(_ host: ExampleHost, name: String) { self.host = host; self.name = name }
    func adWillPresentFullScreenContent(_ ad: FullScreenPresentingAd) { host?.log("\(name): displayed", .success) }
    func adDidRecordImpression(_ ad: FullScreenPresentingAd) { host?.log("\(name): impression") }
    func adDidRecordClick(_ ad: FullScreenPresentingAd) { host?.log("\(name): clicked") }
    func adDidDismissFullScreenContent(_ ad: FullScreenPresentingAd) { host?.log("\(name): dismissed"); host?.setReady(false) }
    func ad(_ ad: FullScreenPresentingAd, didFailToPresentFullScreenContentWithError error: Error) {
        host?.log("\(name): failed to present \(error.localizedDescription)", .error)
    }
}

final class OriginalBanner: AdExample {
    private let adUnitId: String, configId: String, size: CGSize, formats: Set<AdUnitFormat>, filterUncachedBids: Bool
    private var adUnit: BannerAdUnit?
    private var adView: AdManagerBannerView?
    private var delegate: GAMBannerLog?

    init(adUnitId: String, configId: String, size: CGSize, formats: Set<AdUnitFormat> = [AdUnitFormat.banner], filterUncachedBids: Bool = false) {
        self.adUnitId = adUnitId; self.configId = configId; self.size = size; self.formats = formats; self.filterUncachedBids = filterUncachedBids
    }

    override func load(_ host: ExampleHost) {
        destroy()
        PrebidMobile.shared.filterOutUncachedBids = filterUncachedBids
        let view = AdManagerBannerView(adSize: adSizeFor(cgSize: size))
        view.adUnitID = adUnitId
        view.rootViewController = host.viewController
        let delegate = GAMBannerLog(host)
        view.delegate = delegate
        self.delegate = delegate
        adView = view
        host.place(view, size: size)
        let request = AdManagerRequest()
        let unit = BannerAdUnit(configId: configId, width: Int32(size.width), height: Int32(size.height), formats: formats)
        if formats.contains(AdUnitFormat.video) { unit.videoParameters = videoParameters(SignalsPlacement.companion.InBanner) } else { unit.bannerParameters = bannerParameters() }
        unit.impOrtbConfig = "{\"bidfloor\": 0.01}"
        unit.autoRefreshInterval = Int32(host.refreshSeconds)
        unit.activatePrebidImpressionTracker(adView: view)
        adUnit = unit
        unit.fetchDemand(adObject: request) { [weak host] code in
            host?.logResult(code)
            view.load(request)
        }
    }

    override func destroy() {
        adUnit?.destroy()
        adView?.removeFromSuperview()
        adUnit = nil
        adView = nil
        if filterUncachedBids { PrebidMobile.shared.filterOutUncachedBids = false }
    }
}

/// One `PrebidAdUnit` for banner, video and (optionally) native: the server picks the format.
final class OriginalMultiformatBanner: AdExample {
    private let adUnitId: String, configIds: [String], native: Bool
    private var adUnit: PrebidAdUnit?
    private var adView: AdManagerBannerView?
    private var delegate: GAMBannerLog?

    init(adUnitId: String, configIds: [String], native: Bool) { self.adUnitId = adUnitId; self.configIds = configIds; self.native = native }

    override func load(_ host: ExampleHost) {
        destroy()
        let view = AdManagerBannerView(adSize: AdSizeMediumRectangle)
        view.adUnitID = adUnitId
        view.rootViewController = host.viewController
        if native { view.validAdSizes = [nsValue(for: AdSizeMediumRectangle), nsValue(for: AdSizeFluid)] }
        let delegate = GAMBannerLog(host)
        view.delegate = delegate
        self.delegate = delegate
        adView = view
        host.place(view, size: CGSize(width: 300, height: 250))
        let configId = configIds.randomElement()!
        host.log("Config id: \(configId) (picked at random, as in Prebid's demo)")
        let prebidRequest = PrebidRequest()
        let banner = bannerParameters()
        banner.__kmpAdSizes = [PrebidMobileKMP.AdSize(width: 300, height: 250)]
        prebidRequest.bannerParameters = banner
        let video = videoParameters(SignalsPlacement.companion.InBanner)
        video.__adSize = PrebidMobileKMP.AdSize(width: 300, height: 250)
        prebidRequest.videoParameters = video
        if native {
            let parameters = NativeParameters()
            addDemoAssets(parameters)
            prebidRequest.nativeParameters = parameters
        }
        let request = AdManagerRequest()
        let unit = PrebidAdUnit(configId: configId)
        adUnit = unit
        unit.fetchDemand(adObject: request, request: prebidRequest) { [weak host] info in
            host?.logResult(info)
            view.load(request)
        }
    }

    override func destroy() {
        adUnit?.destroy()
        adView?.removeFromSuperview()
        adUnit = nil
        adView = nil
    }
}

/// GAM interstitial loaded with Prebid's keywords.
class GAMInterstitialExample: AdExample {
    override var isFullScreen: Bool { true }
    let adUnitId: String
    private var ad: AdManagerInterstitialAd?
    private var delegate: FullScreenLog?

    init(adUnitId: String) { self.adUnitId = adUnitId }

    func loadGAM(_ host: ExampleHost, _ request: AdManagerRequest) {
        AdManagerInterstitialAd.load(with: adUnitId, request: request) { [weak self, weak host] ad, error in
            guard let self, let host else { return }
            if let error { return host.log("GAM: failed \(error.localizedDescription)", .error) }
            host.log("GAM: loaded", .success)
            let delegate = FullScreenLog(host, name: "GAM")
            ad?.fullScreenContentDelegate = delegate
            self.delegate = delegate
            self.ad = ad
            host.setReady(true)
        }
    }

    override func show(_ host: ExampleHost) {
        ad?.present(from: host.viewController)
        ad = nil
    }

    override func destroy() { ad = nil }
}

final class OriginalInterstitial: GAMInterstitialExample {
    private let configId: String, formats: Set<AdUnitFormat>
    private var adUnit: InterstitialAdUnit?

    init(adUnitId: String, configId: String, formats: Set<AdUnitFormat>) {
        self.configId = configId; self.formats = formats
        super.init(adUnitId: adUnitId)
    }

    override func load(_ host: ExampleHost) {
        destroy()
        let request = AdManagerRequest()
        let unit: InterstitialAdUnit
        if formats.contains(AdUnitFormat.video) {
            unit = InterstitialAdUnit(configId: configId, formats: formats)
            unit.videoParameters = videoParameters(SignalsPlacement.companion.Interstitial)
        } else {
            unit = InterstitialAdUnit(configId: configId, minWidthPerc: 80, minHeightPerc: 60)
        }
        adUnit = unit
        unit.fetchDemand(adObject: request) { [weak self, weak host] code in
            guard let self, let host else { return }
            host.logResult(code)
            self.loadGAM(host, request)
        }
    }

    override func destroy() {
        super.destroy()
        adUnit?.destroy()
        adUnit = nil
    }
}

final class OriginalMultiformatInterstitial: GAMInterstitialExample {
    private let configIds: [String]
    private var adUnit: PrebidAdUnit?

    init(adUnitId: String, configIds: [String]) {
        self.configIds = configIds
        super.init(adUnitId: adUnitId)
    }

    override func load(_ host: ExampleHost) {
        destroy()
        let configId = configIds.randomElement()!
        host.log("Config id: \(configId) (picked at random, as in Prebid's demo)")
        let prebidRequest = PrebidRequest()
        prebidRequest.isInterstitial = true
        let banner = BannerParameters()
        banner.interstitialMinWidthPercentage = KotlinInt(int: 80)
        banner.interstitialMinHeightPercentage = KotlinInt(int: 60)
        prebidRequest.bannerParameters = banner
        prebidRequest.videoParameters = videoParameters(SignalsPlacement.companion.Interstitial)
        let request = AdManagerRequest()
        let unit = PrebidAdUnit(configId: configId)
        adUnit = unit
        unit.fetchDemand(adObject: request, request: prebidRequest) { [weak self, weak host] info in
            guard let self, let host else { return }
            host.logResult(info)
            self.loadGAM(host, request)
        }
    }

    override func destroy() {
        super.destroy()
        adUnit?.destroy()
        adUnit = nil
    }
}

final class OriginalRewarded: AdExample {
    override var isFullScreen: Bool { true }
    private let adUnitId: String, configId: String
    private var adUnit: RewardedVideoAdUnit?
    private var ad: RewardedAd?
    private var delegate: FullScreenLog?

    init(adUnitId: String, configId: String) { self.adUnitId = adUnitId; self.configId = configId }

    override func load(_ host: ExampleHost) {
        destroy()
        let request = AdManagerRequest()
        let unit = RewardedVideoAdUnit(configId: configId)
        unit.videoParameters = videoParameters(SignalsPlacement.companion.Interstitial)
        adUnit = unit
        unit.fetchDemand(adObject: request) { [weak self, weak host] code in
            guard let self, let host else { return }
            host.logResult(code)
            RewardedAd.load(with: self.adUnitId, request: request) { [weak self, weak host] ad, error in
                guard let self, let host else { return }
                if let error { return host.log("GAM: failed \(error.localizedDescription)", .error) }
                host.log("GAM: loaded", .success)
                let delegate = FullScreenLog(host, name: "GAM")
                ad?.fullScreenContentDelegate = delegate
                self.delegate = delegate
                self.ad = ad
                host.setReady(true)
            }
        }
    }

    override func show(_ host: ExampleHost) {
        guard let ad else { return }
        ad.present(from: host.viewController) { [weak host] in
            host?.log("GAM: reward \(ad.adReward.type) \(ad.adReward.amount)", .success)
        }
        self.ad = nil
    }

    override func destroy() {
        adUnit?.destroy()
        adUnit = nil
        ad = nil
    }
}

/// Native with the original API, rendered by the app: GAM serves a custom native format; when it is Prebid's line item
/// (`isPrebid` = 1), the app reads the bid from the SDK's cache by its `hb_cache_id_local` and draws it.
final class OriginalNativeInApp: AdExample {
    private let adUnitId: String, configId: String, formatId: String
    private var adUnit: NativeAdUnit?
    private var loader: AdLoader?
    private var loaderDelegate: LoaderDelegate?
    private var nativeAd: PrebidNativeAd?

    init(adUnitId: String, configId: String, formatId: String) { self.adUnitId = adUnitId; self.configId = configId; self.formatId = formatId }

    final class LoaderDelegate: NSObject, CustomNativeAdLoaderDelegate {
        let formatId: String
        let onAd: (CustomNativeAd) -> Void
        weak var host: ExampleHost?
        init(formatId: String, host: ExampleHost, onAd: @escaping (CustomNativeAd) -> Void) { self.formatId = formatId; self.host = host; self.onAd = onAd }
        func customNativeAdFormatIDs(for adLoader: AdLoader) -> [String] { [formatId] }
        func adLoader(_ adLoader: AdLoader, didReceive customNativeAd: CustomNativeAd) { onAd(customNativeAd) }
        func adLoader(_ adLoader: AdLoader, didFailToReceiveAdWithError error: Error) { host?.log("GAM: failed \(error.localizedDescription)", .error) }
    }

    override func load(_ host: ExampleHost) {
        destroy()
        let request = AdManagerRequest()
        let unit = NativeAdUnit(configId: configId)
        addDemoAssets(unit.nativeParameters)
        adUnit = unit
        unit.fetchDemand(adObject: request) { [weak self, weak host] code in
            guard let self, let host else { return }
            host.logResult(code)
            let loader = AdLoader(adUnitID: self.adUnitId, rootViewController: host.viewController, adTypes: [.customNative], options: nil)
            let delegate = LoaderDelegate(formatId: self.formatId, host: host) { [weak self, weak host] ad in
                guard let self, let host else { return }
                self.onCustomNativeAd(ad, host)
            }
            loader.delegate = delegate
            self.loader = loader
            self.loaderDelegate = delegate
            loader.load(request)
        }
    }

    private func onCustomNativeAd(_ customNativeAd: CustomNativeAd, _ host: ExampleHost) {
        host.log("GAM: custom native format loaded", .success)
        guard customNativeAd.string(forKey: "isPrebid") == "1" else { return host.log("GAM served its own ad, not Prebid's") }
        guard let cacheId = customNativeAd.string(forKey: "hb_cache_id_local"), let ad = PrebidNativeAd.companion.create(cacheId: cacheId) else {
            return host.log("Prebid's native bid isn't in the cache (expired?)", .error)
        }
        nativeAd = ad
        NativeAdRenderer.render(ad, in: host)
    }

    override func destroy() {
        adUnit?.destroy()
        nativeAd?.unregisterView()
        adUnit = nil
        nativeAd = nil
        loader = nil
    }
}

// MARK: - Rendering API (GAM event handlers and In-App)

final class RenderingBanner: AdExample {
    private let configId: String, size: CGSize, formats: Set<AdUnitFormat>, gamAdUnit: String?, pluginRenderer: Bool, extendedIds: Bool
    private var banner: PrebidMobileKMP.BannerView?
    private var events: PrebidEvents?
    private let renderer = SampleRenderer()
    private let idProvider = SampleExtendedIdProvider()

    init(configId: String, size: CGSize, formats: Set<AdUnitFormat> = [AdUnitFormat.banner], gamAdUnit: String? = nil,
         pluginRenderer: Bool = false, extendedIds: Bool = false) {
        self.configId = configId; self.size = size; self.formats = formats; self.gamAdUnit = gamAdUnit
        self.pluginRenderer = pluginRenderer; self.extendedIds = extendedIds
    }

    override func load(_ host: ExampleHost) {
        destroy()
        if pluginRenderer {
            PrebidMobilePluginRegister.shared.registerPlugin(renderer: renderer)
            host.log("Registered plugin renderer \(renderer.name) \(renderer.version)")
        }
        if extendedIds {
            TargetingParams.shared.registerExtendedIdProvider(provider: idProvider)
            host.log("Registered ExtendedIdProvider \(idProvider.providerInfo.name)")
        }
        let banner: PrebidMobileKMP.BannerView
        if let gamAdUnit {
            banner = PrebidMobileKMP.BannerView(configId: configId,
                                                eventHandler: GAMBannerEventHandler(adUnitID: gamAdUnit, adSizes: [adSizeFor(cgSize: size)]))
        } else {
            banner = PrebidMobileKMP.BannerView(configId: configId, adSize: PrebidMobileKMP.AdSize(width: Int32(size.width), height: Int32(size.height)))
        }
        banner.adUnitFormats = formats
        banner.refreshIntervalSeconds = Int32(host.refreshSeconds)
        let events = PrebidEvents(host)
        banner.listener = events
        self.events = events
        self.banner = banner
        host.place(banner.view, size: size)
        banner.loadAd()
    }

    override func destroy() {
        banner?.view.removeFromSuperview()
        banner?.destroy()
        banner = nil
        if pluginRenderer { PrebidMobilePluginRegister.shared.unregisterPlugin(renderer: renderer) }
        if extendedIds { TargetingParams.shared.unregisterExtendedIdProvider(provider: idProvider) }
    }
}

final class RenderingInterstitial: AdExample {
    override var isFullScreen: Bool { true }
    private let configId: String, formats: Set<AdUnitFormat>, gamAdUnit: String?
    private var adUnit: InterstitialRenderingAdUnit?
    private var events: PrebidEvents?

    init(configId: String, formats: Set<AdUnitFormat>, gamAdUnit: String? = nil) { self.configId = configId; self.formats = formats; self.gamAdUnit = gamAdUnit }

    override func load(_ host: ExampleHost) {
        destroy()
        let unit: InterstitialRenderingAdUnit
        if let gamAdUnit {
            unit = InterstitialRenderingAdUnit(configId: configId, adUnitFormats: formats, eventHandler: GAMInterstitialEventHandler(adUnitID: gamAdUnit))
        } else {
            unit = InterstitialRenderingAdUnit(configId: configId, adUnitFormats: formats)
        }
        let events = PrebidEvents(host)
        unit.listener = events
        if formats.contains(AdUnitFormat.video) { unit.isSoundButtonVisible = true }
        self.events = events
        adUnit = unit
        unit.loadAd()
    }

    override func show(_ host: ExampleHost) {
        guard let adUnit, adUnit.isLoaded else { return host.log("Not loaded yet", .error) }
        adUnit.show(controller: host.viewController)
    }

    override func destroy() {
        adUnit?.destroy()
        adUnit = nil
    }
}

final class RenderingRewarded: AdExample {
    override var isFullScreen: Bool { true }
    private let configId: String, gamAdUnit: String?
    private var adUnit: RewardedAdUnit?
    private var events: PrebidEvents?

    init(configId: String, gamAdUnit: String? = nil) { self.configId = configId; self.gamAdUnit = gamAdUnit }

    override func load(_ host: ExampleHost) {
        destroy()
        let unit: RewardedAdUnit
        if let gamAdUnit {
            unit = RewardedAdUnit(configId: configId, eventHandler: GAMRewardedEventHandler(adUnitID: gamAdUnit))
        } else {
            unit = RewardedAdUnit(configId: configId)
        }
        let events = PrebidEvents(host)
        unit.listener = events
        unit.isSoundButtonVisible = true
        self.events = events
        adUnit = unit
        unit.loadAd()
    }

    override func show(_ host: ExampleHost) {
        guard let adUnit, adUnit.isLoaded else { return host.log("Not loaded yet", .error) }
        adUnit.show(controller: host.viewController)
    }

    override func destroy() {
        adUnit?.destroy()
        adUnit = nil
    }
}

/// In-App native: the app fetches the native bid and draws it from the SDK's cache.
final class InAppNative: AdExample {
    private let configId: String
    private var adUnit: NativeAdUnit?
    private var nativeAd: PrebidNativeAd?

    init(configId: String) { self.configId = configId }

    override func load(_ host: ExampleHost) {
        destroy()
        let unit = NativeAdUnit(configId: configId)
        addDemoAssets(unit.nativeParameters)
        adUnit = unit
        unit.fetchDemandBidInfo { [weak self, weak host] info in
            guard let self, let host else { return }
            host.logResult(info)
            guard let cacheId = info.nativeCacheId ?? info.targetingKeywords?["hb_cache_id_local"] else { return }
            guard let ad = PrebidNativeAd.companion.create(cacheId: cacheId) else { return host.log("No native ad in the cache", .error) }
            self.nativeAd = ad
            NativeAdRenderer.render(ad, in: host)
        }
    }

    override func destroy() {
        nativeAd?.unregisterView()
        adUnit?.destroy()
        nativeAd = nil
        adUnit = nil
    }
}

/// Draws a `PrebidNativeAd` like the native layout of Prebid's demo apps, and registers it for tracking.
enum NativeAdRenderer {
    final class Events: NSObject, PrebidNativeAdEventListener {
        weak var host: ExampleHost?
        init(_ host: ExampleHost) { self.host = host }
        func onAdClicked() { host?.log("Native: clicked") }
        func onAdImpression() { host?.log("Native: impression", .success) }
        func onAdExpired() { host?.log("Native: expired", .error) }
    }

    private static var events: Events?

    static func render(_ ad: PrebidNativeAd, in host: ExampleHost) {
        let card = UIView()
        card.backgroundColor = .secondarySystemGroupedBackground
        card.layer.cornerRadius = 12
        card.layer.borderWidth = 1
        card.layer.borderColor = UIColor.separator.cgColor
        let icon = UIImageView()
        icon.contentMode = .scaleAspectFit
        let title = UILabel()
        title.text = ad.__title
        title.font = .boldSystemFont(ofSize: 16)
        let sponsor = UILabel()
        sponsor.text = "Sponsored · \(ad.__sponsoredBy)"
        sponsor.font = .systemFont(ofSize: 12)
        sponsor.textColor = .secondaryLabel
        let image = UIImageView()
        image.contentMode = .scaleAspectFit
        let body = UILabel()
        body.text = ad.description_
        body.numberOfLines = 0
        body.font = .systemFont(ofSize: 14)
        let cta = UIButton(type: .system)
        cta.setTitle(ad.__callToAction.isEmpty ? "Learn more" : ad.__callToAction, for: .normal)
        cta.titleLabel?.font = .boldSystemFont(ofSize: 15)

        let titles = UIStackView(arrangedSubviews: [title, sponsor])
        titles.axis = .vertical
        let header = UIStackView(arrangedSubviews: [icon, titles])
        header.spacing = 10
        header.alignment = .center
        let column = UIStackView(arrangedSubviews: [header, image, body, cta])
        column.axis = .vertical
        column.spacing = 8
        column.alignment = .fill
        column.translatesAutoresizingMaskIntoConstraints = false
        card.addSubview(column)
        card.translatesAutoresizingMaskIntoConstraints = false
        host.container.addSubview(card)
        NSLayoutConstraint.activate([
            icon.widthAnchor.constraint(equalToConstant: 44), icon.heightAnchor.constraint(equalToConstant: 44),
            image.heightAnchor.constraint(equalToConstant: 160),
            column.topAnchor.constraint(equalTo: card.topAnchor, constant: 12),
            column.leadingAnchor.constraint(equalTo: card.leadingAnchor, constant: 12),
            column.trailingAnchor.constraint(equalTo: card.trailingAnchor, constant: -12),
            column.bottomAnchor.constraint(equalTo: card.bottomAnchor, constant: -12),
            card.topAnchor.constraint(equalTo: host.container.topAnchor, constant: 8),
            card.leadingAnchor.constraint(equalTo: host.container.leadingAnchor, constant: 8),
            card.trailingAnchor.constraint(equalTo: host.container.trailingAnchor, constant: -8),
            card.bottomAnchor.constraint(equalTo: host.container.bottomAnchor, constant: -8),
        ])
        download(ad.__iconUrl, into: icon)
        download(ad.__imageUrl, into: image)
        let events = Events(host)
        self.events = events
        let registered = ad.registerView(container: card, clickableViews: [icon, title, image, body, cta], listener: events)
        host.log("Native ad drawn by the app (registerView: \(registered))", .success)
    }

    private static func download(_ url: String, into view: UIImageView) {
        guard let url = URL(string: url) else { return }
        URLSession.shared.dataTask(with: url) { data, _, _ in
            guard let data, let image = UIImage(data: data) else { return }
            DispatchQueue.main.async { view.image = image }
        }.resume()
    }
}

/// A plugin renderer, like Prebid's `SampleRenderer`: the test server's
/// `prebid-demo-display-banner-320-50-custom-ad-view-renderer` bids ask for it by name and version. It shows the
/// creative in its own web view under a label.
final class SampleRenderer: NSObject, PrebidMobilePluginRenderer {
    let name = "SampleRenderer"
    let version = "1.0.0"
    let dataJson: String? = nil
    let sendsWinNotice = false

    func isSupportRenderingFor(adUnit: PluginAdUnit) -> Bool { !adUnit.isInterstitial }

    func createBannerView(container: UIView, bid: PluginBid, listener: BannerViewListener) -> UIView? {
        let view = UIView()
        let web = WKWebView(frame: .zero)
        web.scrollView.isScrollEnabled = false
        web.loadHTMLString(
            "<html><head><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><style>body{margin:0}</style></head><body>\(bid.adm ?? "")</body></html>",
            baseURL: URL(string: "https://prebid.org"))
        web.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(web)
        let label = UILabel()
        label.text = " SampleRenderer "
        label.font = .systemFont(ofSize: 9)
        label.textColor = .white
        label.backgroundColor = UIColor.systemPurple.withAlphaComponent(0.85)
        label.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(label)
        NSLayoutConstraint.activate([
            web.topAnchor.constraint(equalTo: view.topAnchor), web.bottomAnchor.constraint(equalTo: view.bottomAnchor),
            web.leadingAnchor.constraint(equalTo: view.leadingAnchor), web.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            label.topAnchor.constraint(equalTo: view.topAnchor), label.trailingAnchor.constraint(equalTo: view.trailingAnchor),
        ])
        DispatchQueue.main.async { listener.onAdLoaded(); listener.onAdDisplayed() }
        return view
    }

    func createInterstitialController(context: PlatformContext?, bid: PluginBid, listener: PluginInterstitialListener) -> PluginInterstitialController? { nil }
}

/// An extended-ID provider, like Prebid's `SampleExtendedIdProvider`: one made-up device id.
final class SampleExtendedIdProvider: NSObject, ExtendedIdProvider {
    private let userId = UUID().uuidString
    let providerInfo = ExtendedIdProviderInfo(name: "sample-id-provider.example", version: "1.0")
    func getExtendedIds() -> [any ExtendedId] {
        [ExternalUserId(source: providerInfo.name, uniqueIds: [ExternalUserIdUniqueId(id: userId, atype: 1)])]
    }
}

// MARK: - AdMob mediation

final class AdMobBanner: AdExample {
    private let adUnitId: String, configId: String, size: CGSize, formats: Set<AdUnitFormat>
    private var adUnit: MediationBannerAdUnit?
    private var utils: AdMobMediationBannerUtils?
    private var adView: GoogleMobileAds.BannerView?
    private var delegate: GAMBannerLog?

    init(adUnitId: String, configId: String, size: CGSize, formats: Set<AdUnitFormat>) {
        self.adUnitId = adUnitId; self.configId = configId; self.size = size; self.formats = formats
    }

    override func load(_ host: ExampleHost) {
        destroy()
        let view = GoogleMobileAds.BannerView(adSize: adSizeFor(cgSize: size))
        view.adUnitID = adUnitId
        view.rootViewController = host.viewController
        let delegate = GAMBannerLog(host, name: "AdMob")
        view.delegate = delegate
        self.delegate = delegate
        adView = view
        host.place(view, size: size)
        let request = Request()
        let utils = AdMobMediationBannerUtils(gadRequest: request, bannerView: view)
        let unit = MediationBannerAdUnit(configId: configId, adSize: PrebidMobileKMP.AdSize(width: Int32(size.width), height: Int32(size.height)), delegate: utils)
        unit.adUnitFormats = formats
        unit.refreshIntervalSeconds = Int32(host.refreshSeconds)
        self.utils = utils
        adUnit = unit
        unit.fetchDemand { [weak host] code in
            host?.logResult(code)
            view.load(request)
        }
    }

    override func destroy() {
        adUnit?.destroy()
        adView?.removeFromSuperview()
        adUnit = nil
        adView = nil
    }
}

final class AdMobInterstitial: AdExample {
    override var isFullScreen: Bool { true }
    private let adUnitId: String, configId: String, formats: Set<AdUnitFormat>
    private var adUnit: MediationInterstitialAdUnit?
    private var utils: AdMobMediationInterstitialUtils?
    private var ad: InterstitialAd?
    private var delegate: FullScreenLog?

    init(adUnitId: String, configId: String, formats: Set<AdUnitFormat>) { self.adUnitId = adUnitId; self.configId = configId; self.formats = formats }

    override func load(_ host: ExampleHost) {
        destroy()
        let request = Request()
        let utils = AdMobMediationInterstitialUtils(gadRequest: request)
        let unit = MediationInterstitialAdUnit(configId: configId, formats: formats, delegate: utils)
        self.utils = utils
        adUnit = unit
        unit.fetchDemand { [weak self, weak host] code in
            guard let self, let host else { return }
            host.logResult(code)
            InterstitialAd.load(with: self.adUnitId, request: request) { [weak self, weak host] ad, error in
                guard let self, let host else { return }
                if let error { return host.log("AdMob: failed \(error.localizedDescription)", .error) }
                host.log("AdMob: loaded by \(ad?.responseInfo.loadedAdNetworkResponseInfo?.adNetworkClassName ?? "?")", .success)
                let delegate = FullScreenLog(host, name: "AdMob")
                ad?.fullScreenContentDelegate = delegate
                self.delegate = delegate
                self.ad = ad
                host.setReady(true)
            }
        }
    }

    override func show(_ host: ExampleHost) {
        ad?.present(from: host.viewController)
        ad = nil
    }

    override func destroy() {
        adUnit?.destroy()
        adUnit = nil
        ad = nil
    }
}

final class AdMobRewarded: AdExample {
    override var isFullScreen: Bool { true }
    private let adUnitId: String, configId: String
    private var adUnit: MediationRewardedAdUnit?
    private var utils: AdMobMediationRewardedUtils?
    private var ad: RewardedAd?
    private var delegate: FullScreenLog?

    init(adUnitId: String, configId: String) { self.adUnitId = adUnitId; self.configId = configId }

    override func load(_ host: ExampleHost) {
        destroy()
        let request = Request()
        let utils = AdMobMediationRewardedUtils(gadRequest: request)
        let unit = MediationRewardedAdUnit(configId: configId, delegate: utils)
        self.utils = utils
        adUnit = unit
        unit.fetchDemand { [weak self, weak host] code in
            guard let self, let host else { return }
            host.logResult(code)
            RewardedAd.load(with: self.adUnitId, request: request) { [weak self, weak host] ad, error in
                guard let self, let host else { return }
                if let error { return host.log("AdMob: failed \(error.localizedDescription)", .error) }
                host.log("AdMob: loaded by \(ad?.responseInfo.loadedAdNetworkResponseInfo?.adNetworkClassName ?? "?")", .success)
                let delegate = FullScreenLog(host, name: "AdMob")
                ad?.fullScreenContentDelegate = delegate
                self.delegate = delegate
                self.ad = ad
                host.setReady(true)
            }
        }
    }

    override func show(_ host: ExampleHost) {
        guard let ad else { return }
        ad.present(from: host.viewController) { [weak host] in
            host?.log("AdMob: reward \(ad.adReward.type) \(ad.adReward.amount)", .success)
        }
        self.ad = nil
    }

    override func destroy() {
        adUnit?.destroy()
        adUnit = nil
        ad = nil
    }
}

// MARK: - MAX mediation

/// MAX's callbacks, logged.
final class MaxLog: NSObject, MAAdViewAdDelegate, MARewardedAdDelegate {
    weak var host: ExampleHost?
    init(_ host: ExampleHost) { self.host = host }
    func didLoad(_ ad: MAAd) { host?.log("MAX: loaded by \(ad.networkName)", .success); host?.setReady(true) }
    func didFailToLoadAd(forAdUnitIdentifier adUnitIdentifier: String, withError error: MAError) {
        host?.log("MAX: failed (\(error.code.rawValue)) \(error.message)", .error)
    }
    func didDisplay(_ ad: MAAd) { host?.log("MAX: displayed", .success) }
    func didHide(_ ad: MAAd) { host?.log("MAX: hidden"); host?.setReady(false) }
    func didClick(_ ad: MAAd) { host?.log("MAX: clicked") }
    func didFail(toDisplay ad: MAAd, withError error: MAError) { host?.log("MAX: display failed \(error.message)", .error) }
    func didExpand(_ ad: MAAd) { host?.log("MAX: expanded") }
    func didCollapse(_ ad: MAAd) { host?.log("MAX: collapsed") }
    func didRewardUser(for ad: MAAd, with reward: MAReward) { host?.log("MAX: reward \(reward.label) \(reward.amount)", .success) }
}

final class MaxBanner: AdExample {
    private let adUnitId: String, configId: String, size: CGSize
    private var adUnit: MediationBannerAdUnit?
    private var utils: MAXMediationBannerUtils?
    private var adView: MAAdView?
    private var delegate: MaxLog?

    init(adUnitId: String, configId: String, size: CGSize) { self.adUnitId = adUnitId; self.configId = configId; self.size = size }

    override func load(_ host: ExampleHost) {
        destroy()
        let view = MAAdView(adUnitIdentifier: adUnitId, adFormat: size.height >= 250 ? MAAdFormat.mrec : MAAdFormat.banner)
        let delegate = MaxLog(host)
        view.delegate = delegate
        self.delegate = delegate
        adView = view
        host.place(view, size: size)
        let utils = MAXMediationBannerUtils(adView: view)
        let unit = MediationBannerAdUnit(configId: configId, adSize: PrebidMobileKMP.AdSize(width: Int32(size.width), height: Int32(size.height)), delegate: utils)
        if size.height >= 250 { unit.adUnitFormats = [AdUnitFormat.video] }
        unit.refreshIntervalSeconds = Int32(host.refreshSeconds)
        self.utils = utils
        adUnit = unit
        unit.fetchDemand { [weak host] code in
            host?.logResult(code)
            view.loadAd()
        }
    }

    override func destroy() {
        adUnit?.destroy()
        adView?.removeFromSuperview()
        adUnit = nil
        adView = nil
    }
}

final class MaxInterstitial: AdExample {
    override var isFullScreen: Bool { true }
    private let adUnitId: String, configId: String, formats: Set<AdUnitFormat>
    private var adUnit: MediationInterstitialAdUnit?
    private var utils: MAXMediationInterstitialUtils?
    private var ad: MAInterstitialAd?
    private var delegate: MaxLog?

    init(adUnitId: String, configId: String, formats: Set<AdUnitFormat>) { self.adUnitId = adUnitId; self.configId = configId; self.formats = formats }

    override func load(_ host: ExampleHost) {
        destroy()
        let interstitial = MAInterstitialAd(adUnitIdentifier: adUnitId)
        let delegate = MaxLog(host)
        interstitial.delegate = delegate
        self.delegate = delegate
        ad = interstitial
        let utils = MAXMediationInterstitialUtils(interstitialAd: interstitial)
        let unit = MediationInterstitialAdUnit(configId: configId, formats: formats, delegate: utils)
        self.utils = utils
        adUnit = unit
        unit.fetchDemand { [weak host] code in
            host?.logResult(code)
            interstitial.load()
        }
    }

    override func show(_ host: ExampleHost) {
        guard let ad, ad.isReady else { return host.log("Not ready", .error) }
        ad.show()
    }

    override func destroy() {
        adUnit?.destroy()
        adUnit = nil
        ad = nil
    }
}

final class MaxRewarded: AdExample {
    override var isFullScreen: Bool { true }
    private let adUnitId: String, configId: String
    private var adUnit: MediationRewardedAdUnit?
    private var utils: MAXMediationRewardedUtils?
    private var ad: MARewardedAd?
    private var delegate: MaxLog?

    init(adUnitId: String, configId: String) { self.adUnitId = adUnitId; self.configId = configId }

    override func load(_ host: ExampleHost) {
        destroy()
        let rewarded = MARewardedAd.shared(withAdUnitIdentifier: adUnitId)
        let delegate = MaxLog(host)
        rewarded.delegate = delegate
        self.delegate = delegate
        ad = rewarded
        let utils = MAXMediationRewardedUtils(rewardedAd: rewarded)
        let unit = MediationRewardedAdUnit(configId: configId, delegate: utils)
        self.utils = utils
        adUnit = unit
        unit.fetchDemand { [weak host] code in
            host?.logResult(code)
            rewarded.load()
        }
    }

    override func show(_ host: ExampleHost) {
        guard let ad, ad.isReady else { return host.log("Not ready", .error) }
        ad.show()
    }

    override func destroy() {
        adUnit?.destroy()
        adUnit = nil
        ad = nil // MARewardedAd instances are shared by ad unit id; MAX keeps them.
    }
}

import WebKit
