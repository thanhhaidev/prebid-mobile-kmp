import UIKit

// iOS names of the rendering API: a `BannerView` that is a `UIView`, and the `delegate` protocols of the native SDK.
// Events come from the KMP `listener`s, which these delegates replace: setting `delegate` sets `listener`.

@objc public protocol BannerViewDelegate: NSObjectProtocol {
    func bannerViewPresentationController() -> UIViewController?
    @objc optional func bannerView(_ bannerView: BannerView, didReceiveAdWithAdSize adSize: CGSize)
    @objc optional func bannerView(_ bannerView: BannerView, didFailToReceiveAdWith error: Error)
    @objc optional func bannerViewWillPresentModal(_ bannerView: BannerView)
    @objc optional func bannerViewDidDismissModal(_ bannerView: BannerView)
    @objc optional func bannerViewWillLeaveApplication(_ bannerView: BannerView)
    @objc optional func bannerViewDidDisplay(_ bannerView: BannerView)
    /// The bid of the ad shown expired (its `exp`). A refreshing banner then loads a new ad.
    @objc optional func bannerViewDidExpire(_ bannerView: BannerView)
}

/// Events of a video bid playing in a `BannerView`.
@objc(PBMBannerViewVideoPlaybackDelegate) public protocol BannerViewVideoPlaybackDelegate: NSObjectProtocol {
    func videoPlaybackDidPause(_ banner: BannerView)
    func videoPlaybackDidResume(_ banner: BannerView)
    func videoPlaybackWasMuted(_ banner: BannerView)
    func videoPlaybackWasUnmuted(_ banner: BannerView)
    func videoPlaybackDidComplete(_ banner: BannerView)
}

/// The app's listener for the events of a plugin renderer: the plugin whose name `getPluginName()` gives gets it.
@objc public protocol PluginEventDelegate: NSObjectProtocol {
    func getPluginName() -> String
}

/// Holds a `PluginEventDelegate` as the KMP `PluginEventListener` the plugin renderer is given.
final class PluginEventDelegateBridge: NSObject, PluginEventListener {
    let delegate: PluginEventDelegate

    init(_ delegate: PluginEventDelegate) { self.delegate = delegate }

    var pluginRendererName: String { delegate.getPluginName() }
}

/// The rendering API banner as a view, like the native SDK's: add it to the hierarchy, set `delegate`, call `loadAd()`.
/// It shows the KMP `BannerView` (`banner`), which has every other setting.
@objcMembers
public class BannerView: UIView {
    public let banner: PrebidMobileKMP.BannerView
    public let configID: String
    /// The primary ad server (`GAMBannerEventHandler`), if the banner has one.
    public let eventHandler: BannerEventHandler?
    public weak var delegate: BannerViewDelegate?
    /// Events of a video bid playing in the banner. Weak, as in the native SDK.
    public weak var videoPlaybackDelegate: BannerViewVideoPlaybackDelegate?
    private var bridge: BannerListenerBridge?
    private var videoBridge: BannerVideoBridge?

    public convenience init(frame: CGRect, configID: String, adSize: CGSize) {
        let size = AdSize(width: Int32(adSize.width), height: Int32(adSize.height))
        self.init(frame: frame, configID: configID, banner: PrebidMobileKMP.BannerView(configId: configID, adSize: size), eventHandler: nil)
    }

    /// The auction result goes to the primary ad server first (`GAMBannerEventHandler`).
    public convenience init(frame: CGRect, configID: String, adSize: CGSize, eventHandler: BannerEventHandler) {
        self.init(frame: frame, configID: configID, banner: PrebidMobileKMP.BannerView(configId: configID, eventHandler: eventHandler), eventHandler: eventHandler)
    }

    public convenience init(configID: String, eventHandler: BannerEventHandler) {
        let size = eventHandler.adSizes.first.map { CGSize(width: Int($0.width), height: Int($0.height)) } ?? .zero
        self.init(frame: CGRect(origin: .zero, size: size), configID: configID, adSize: size, eventHandler: eventHandler)
    }

    private init(frame: CGRect, configID: String, banner: PrebidMobileKMP.BannerView, eventHandler: BannerEventHandler?) {
        self.banner = banner
        self.configID = configID
        self.eventHandler = eventHandler
        super.init(frame: frame)
        banner.view.frame = bounds
        banner.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        addSubview(banner.view)
        // The native SDK's label, which UI tests look for.
        accessibilityLabel = "PrebidBannerView"
        let bridge = BannerListenerBridge(owner: self)
        self.bridge = bridge
        banner.listener = bridge
        let videoBridge = BannerVideoBridge(owner: self)
        self.videoBridge = videoBridge
        banner.videoListener = videoBridge
    }

    /// As the native banner's: the ad's view while it shows one, else nothing, so an empty banner has no children.
    public override var accessibilityElements: [Any]? {
        get { banner.view.subviews.isEmpty ? [] : [banner.view] }
        set {}
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("BannerView is made in code") }

    deinit { banner.destroy() }

    public func loadAd() { banner.loadAd() }

    public func stopRefresh() { banner.stopRefresh() }

    /// Seconds between refreshes, 30 to 120; 0 turns refresh off.
    public var refreshInterval: TimeInterval {
        get { TimeInterval(banner.refreshIntervalSeconds) }
        set { banner.refreshIntervalSeconds = Int32(newValue) }
    }

    public var adFormats: Set<AdFormat> {
        get { banner.adUnitFormats }
        set { banner.adUnitFormats = newValue }
    }

    public var adPosition: AdPosition {
        get { banner.adPosition }
        set { banner.adPosition = newValue }
    }

    @available(*, deprecated, message: "Use `adFormats` instead.")
    public var adFormat: AdFormat {
        get { adFormats.contains(.video) ? .video : .banner }
        set { adFormats = [newValue] }
    }

    /// `imp.banner` settings (`api`); made on first use, as the native SDK always has one.
    public var bannerParameters: BannerParameters {
        get {
            if let parameters = banner.bannerParameters { return parameters }
            let parameters = BannerParameters()
            banner.bannerParameters = parameters
            return parameters
        }
        set { banner.bannerParameters = newValue }
    }

    /// Sets `Prebid.shared.storedAuctionResponse`, as the native SDK does.
    public func setStoredAuctionResponse(storedAuction: String) {
        PrebidMobile.shared.storedAuctionResponse = storedAuction
    }

    public var videoParameters: VideoParameters {
        get {
            if let parameters = banner.videoParameters { return parameters }
            let parameters = VideoParameters(mimes: [])
            banner.videoParameters = parameters
            return parameters
        }
        set { banner.videoParameters = newValue }
    }

    public var pbAdSlot: String? {
        get { banner.pbAdSlot }
        set { banner.pbAdSlot = newValue }
    }

    public func setImpORTBConfig(_ ortbConfig: String?) { banner.impOrtbConfig = ortbConfig }

    public func getImpORTBConfig() -> String? { banner.impOrtbConfig }

    public func setGlobalORTBConfig(_ ortbConfig: String?) { banner.globalOrtbConfig = ortbConfig }

    public func getGlobalORTBConfig() -> String? { banner.globalOrtbConfig }

    /// A video bid starts muted (the default) or with sound.
    public var isMuted: Bool {
        get { banner.isMuted }
        set { banner.isMuted = newValue }
    }

    /// A video bid shows its sound button (the default).
    public var isSoundButtonVisible: Bool {
        get { banner.isSoundButtonVisible }
        set { banner.isSoundButtonVisible = newValue }
    }

    /// The winning bid of the ad shown; nil when none, or when the ad server's own ad won.
    public var lastBidResponse: BidResponse? { banner.bidResponse }

    /// Sizes other than `adSize` the banner accepts.
    public var additionalSizes: [CGSize]? {
        get { banner.additionalSizes.map { CGSize(width: Int($0.width), height: Int($0.height)) } }
        set { banner.additionalSizes = (newValue ?? []).map { AdSize(width: Int32($0.width), height: Int32($0.height)) } }
    }

    public func setPluginEventDelegate(_ pluginEventDelegate: PluginEventDelegate) {
        banner.pluginEventListener = PluginEventDelegateBridge(pluginEventDelegate)
    }
}

private final class BannerVideoBridge: NSObject, BannerVideoListener {
    weak var owner: BannerView?

    init(owner: BannerView) { self.owner = owner }

    func onVideoCompleted() { owner.map { $0.videoPlaybackDelegate?.videoPlaybackDidComplete($0) } }
    func onVideoPaused() { owner.map { $0.videoPlaybackDelegate?.videoPlaybackDidPause($0) } }
    func onVideoResumed() { owner.map { $0.videoPlaybackDelegate?.videoPlaybackDidResume($0) } }
    func onVideoMuted() { owner.map { $0.videoPlaybackDelegate?.videoPlaybackWasMuted($0) } }
    func onVideoUnMuted() { owner.map { $0.videoPlaybackDelegate?.videoPlaybackWasUnmuted($0) } }
}

private final class BannerListenerBridge: NSObject, BannerViewListener, AdExpirationListener {
    weak var owner: BannerView?

    init(owner: BannerView) { self.owner = owner }

    func onAdLoaded() {
        guard let owner else { return }
        // As the native SDK: the ad's size, not the view's, for apps that size the banner's slot to it.
        let size = owner.banner.creativeSize.map { CGSize(width: Int($0.width), height: Int($0.height)) }
        owner.delegate?.bannerView?(owner, didReceiveAdWithAdSize: size ?? owner.banner.view.bounds.size)
    }

    func onAdDisplayed() {
        guard let owner else { return }
        owner.delegate?.bannerViewDidDisplay?(owner)
    }

    func onAdFailed(error: PrebidAdError) {
        guard let owner else { return }
        owner.delegate?.bannerView?(owner, didFailToReceiveAdWith: prebidError(error))
    }

    func onAdClicked() {
        guard let owner else { return }
        owner.delegate?.bannerViewWillPresentModal?(owner)
    }

    func onAdClosed() {
        guard let owner else { return }
        owner.delegate?.bannerViewDidDismissModal?(owner)
    }

    func onAdExpired() {
        guard let owner else { return }
        owner.delegate?.bannerViewDidExpire?(owner)
    }
}

// MARK: - Interstitial

@objc public protocol InterstitialAdUnitDelegate: NSObjectProtocol {
    @objc optional func interstitialDidReceiveAd(_ interstitial: InterstitialRenderingAdUnit)
    @objc optional func interstitial(_ interstitial: InterstitialRenderingAdUnit, didFailToReceiveAdWithError error: Error?)
    @objc optional func interstitialWillPresentAd(_ interstitial: InterstitialRenderingAdUnit)
    @objc optional func interstitialDidDisplayAd(_ interstitial: InterstitialRenderingAdUnit)
    @objc optional func interstitialDidDismissAd(_ interstitial: InterstitialRenderingAdUnit)
    @objc optional func interstitialWillLeaveApplication(_ interstitial: InterstitialRenderingAdUnit)
    @objc optional func interstitialDidClickAd(_ interstitial: InterstitialRenderingAdUnit)
    /// The bid of the loaded ad expired before it was shown; it can still be shown, or replaced with `loadAd()`.
    @objc optional func interstitialDidExpireAd(_ interstitial: InterstitialRenderingAdUnit)
}

extension InterstitialRenderingAdUnit {
    @objc public convenience init(configID: String) {
        self.init(configId: configID)
    }

    @objc public convenience init(configID: String, minSizePercentage: CGSize) {
        self.init(configId: configID)
        self.minSizePercentage = AdSize(width: Int32(minSizePercentage.width), height: Int32(minSizePercentage.height))
    }

    /// `eventHandler` is a `GAMInterstitialEventHandler`; anything else, or nil, means no primary ad server.
    @objc public convenience init(configID: String, eventHandler: AnyObject?) {
        if let handler = eventHandler as? InterstitialEventHandler {
            self.init(configId: configID, adUnitFormats: [.banner, .video], eventHandler: handler)
        } else {
            self.init(configId: configID)
        }
    }

    /// Weak, as in the native SDK. Replaces `listener`.
    @objc public var delegate: InterstitialAdUnitDelegate? {
        get { (listener as? InterstitialListenerBridge)?.delegate }
        set { listener = newValue.map { InterstitialListenerBridge(unit: self, delegate: $0) } }
    }

    @objc public var isReady: Bool { isLoaded }

    @objc public var adFormats: Set<AdFormat> {
        get { adUnitFormats }
        set { adUnitFormats = newValue }
    }

    /// Seconds before a video can be skipped when its VAST has no `skipoffset`; whole seconds are kept.
    @objc public var skipDelay: Double {
        get { Double(__kmpSkipDelay) }
        set { __kmpSkipDelay = Int32(newValue) }
    }

    /// `imp.video` settings, created on first use as natively.
    @objc public var videoParameters: VideoParameters {
        get {
            if let parameters = __kmpVideoParameters { return parameters }
            let parameters = VideoParameters(mimes: [])
            __kmpVideoParameters = parameters
            return parameters
        }
        set { __kmpVideoParameters = newValue }
    }

    @objc public func show(from controller: UIViewController) { show(controller: controller) }

    @objc public func setImpORTBConfig(_ ortbConfig: String?) { impOrtbConfig = ortbConfig }

    @objc public func getImpORTBConfig() -> String? { impOrtbConfig }

    @objc public func setGlobalORTBConfig(_ ortbConfig: String?) { globalOrtbConfig = ortbConfig }

    @objc public func getGlobalORTBConfig() -> String? { globalOrtbConfig }

    /// The winning bid of the loaded ad, or nil.
    @objc public var lastBidResponse: BidResponse? { bidResponse }

    @objc public func setPluginEventDelegate(_ pluginEventDelegate: PluginEventDelegate) {
        pluginEventListener = PluginEventDelegateBridge(pluginEventDelegate)
    }
}

private final class InterstitialListenerBridge: NSObject, InterstitialAdUnitListener, AdExpirationListener {
    weak var unit: InterstitialRenderingAdUnit?
    weak var delegate: InterstitialAdUnitDelegate?

    init(unit: InterstitialRenderingAdUnit, delegate: InterstitialAdUnitDelegate) {
        self.unit = unit
        self.delegate = delegate
    }

    func onAdLoaded() { unit.map { delegate?.interstitialDidReceiveAd?($0) } }
    func onAdDisplayed() {
        guard let unit else { return }
        delegate?.interstitialWillPresentAd?(unit)
        delegate?.interstitialDidDisplayAd?(unit)
    }
    func onAdFailed(error: PrebidAdError) { unit.map { delegate?.interstitial?($0, didFailToReceiveAdWithError: prebidError(error)) } }
    func onAdClicked() { unit.map { delegate?.interstitialDidClickAd?($0) } }
    func onAdClosed() { unit.map { delegate?.interstitialDidDismissAd?($0) } }
    func onAdExpired() { unit.map { delegate?.interstitialDidExpireAd?($0) } }
}

// MARK: - Rewarded

@objc public protocol RewardedAdUnitDelegate: NSObjectProtocol {
    @objc optional func rewardedAdDidReceiveAd(_ rewardedAd: RewardedAdUnit)
    @objc optional func rewardedAdUserDidEarnReward(_ rewardedAd: RewardedAdUnit, reward: PrebidReward)
    @objc optional func rewardedAd(_ rewardedAd: RewardedAdUnit, didFailToReceiveAdWithError error: Error?)
    @objc optional func rewardedAdWillPresentAd(_ rewardedAd: RewardedAdUnit)
    @objc optional func rewardedAdDidDisplayAd(_ rewardedAd: RewardedAdUnit)
    @objc optional func rewardedAdDidDismissAd(_ rewardedAd: RewardedAdUnit)
    @objc optional func rewardedAdWillLeaveApplication(_ rewardedAd: RewardedAdUnit)
    @objc optional func rewardedAdDidClickAd(_ rewardedAd: RewardedAdUnit)
    /// The bid of the loaded ad expired before it was shown; it can still be shown, or replaced with `loadAd()`.
    @objc optional func rewardedAdDidExpire(_ rewardedAd: RewardedAdUnit)
}

extension RewardedAdUnit {
    @objc public convenience init(configID: String) {
        self.init(configId: configID)
    }

    /// `imp.video` settings, created on first use as natively.
    @objc public var videoParameters: VideoParameters {
        get {
            if let parameters = __kmpVideoParameters { return parameters }
            let parameters = VideoParameters(mimes: [])
            __kmpVideoParameters = parameters
            return parameters
        }
        set { __kmpVideoParameters = newValue }
    }

    /// `eventHandler` is a `GAMRewardedAdEventHandler`; anything else, or nil, means no primary ad server.
    @objc public convenience init(configID: String, eventHandler: AnyObject?) {
        if let handler = eventHandler as? RewardedEventHandler {
            self.init(configId: configID, eventHandler: handler)
        } else {
            self.init(configId: configID)
        }
    }

    /// Weak, as in the native SDK. Replaces `listener`.
    @objc public var delegate: RewardedAdUnitDelegate? {
        get { (listener as? RewardedListenerBridge)?.delegate }
        set { listener = newValue.map { RewardedListenerBridge(unit: self, delegate: $0) } }
    }

    @objc public var isReady: Bool { isLoaded }

    @objc public func show(from controller: UIViewController) { show(controller: controller) }

    @objc public func setImpORTBConfig(_ ortbConfig: String?) { impOrtbConfig = ortbConfig }

    @objc public func getImpORTBConfig() -> String? { impOrtbConfig }

    @objc public func setGlobalORTBConfig(_ ortbConfig: String?) { globalOrtbConfig = ortbConfig }

    @objc public func getGlobalORTBConfig() -> String? { globalOrtbConfig }

    /// The winning bid of the loaded ad, or nil.
    @objc public var lastBidResponse: BidResponse? { bidResponse }

    @objc public func setPluginEventDelegate(_ pluginEventDelegate: PluginEventDelegate) {
        pluginEventListener = PluginEventDelegateBridge(pluginEventDelegate)
    }
}

private final class RewardedListenerBridge: NSObject, RewardedAdUnitListener, AdExpirationListener {
    weak var unit: RewardedAdUnit?
    weak var delegate: RewardedAdUnitDelegate?

    init(unit: RewardedAdUnit, delegate: RewardedAdUnitDelegate) {
        self.unit = unit
        self.delegate = delegate
    }

    func onAdLoaded() { unit.map { delegate?.rewardedAdDidReceiveAd?($0) } }
    func onAdDisplayed() {
        guard let unit else { return }
        delegate?.rewardedAdWillPresentAd?(unit)
        delegate?.rewardedAdDidDisplayAd?(unit)
    }
    func onAdFailed(error: PrebidAdError) { unit.map { delegate?.rewardedAd?($0, didFailToReceiveAdWithError: prebidError(error)) } }
    func onAdClicked() { unit.map { delegate?.rewardedAdDidClickAd?($0) } }
    func onAdClosed() { unit.map { delegate?.rewardedAdDidDismissAd?($0) } }
    func onAdExpired() { unit.map { delegate?.rewardedAdDidExpire?($0) } }

    func onUserEarnedReward(reward: Reward?) {
        guard let unit else { return }
        delegate?.rewardedAdUserDidEarnReward?(unit, reward: reward ?? Reward(type: "", count: 0, extJson: nil))
    }
}
