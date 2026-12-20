import CoreGraphics
import Foundation

// iOS names of the original API ad units (`BannerAdUnit`, `InterstitialAdUnit`...).

extension AdUnit {
    @objc public func fetchDemand(completionBidInfo: @escaping (_ bidInfo: BidInfo) -> Void) {
        fetchDemandBidInfo(completion: completionBidInfo)
    }

    @objc public func setGPID(_ gpid: String?) { self.gpid = gpid }

    @objc public func getGPID() -> String? { gpid }

    @objc public func setImpORTBConfig(_ ortbConfig: String?) { impOrtbConfig = ortbConfig }

    @objc public func getImpORTBConfig() -> String? { impOrtbConfig }

    public func setGlobalOrtbConfig(_ ortbConfig: String?) { globalOrtbConfig = ortbConfig }

    @objc public func getGlobalOrtbConfig() -> String? { globalOrtbConfig }

    /// Auto refresh, in milliseconds (`autoRefreshInterval` is in seconds).
    @objc public func setAutoRefreshMillis(time: Double) { autoRefreshInterval = Int32(time / 1000) }
}

extension BannerAdUnit {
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

    @objc public convenience init(configId: String, size: CGSize) {
        self.init(configId: configId, width: Int32(size.width), height: Int32(size.height), formats: [.banner])
    }
}

extension InterstitialAdUnit {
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

    @objc public convenience init(configId: String) {
        self.init(configId: configId, formats: [.banner])
    }

    /// Reports the impression of the Prebid creative the ad server shows full screen: the native name of
    /// `activateInterstitialPrebidImpressionTracker()`.
    @objc public func activatePrebidImpressionTracker() {
        activateInterstitialPrebidImpressionTracker()
    }
}

extension InStreamVideoAdUnit {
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

    @objc public convenience init(configId: String, size: CGSize) {
        self.init(configId: configId, width: Int32(size.width), height: Int32(size.height))
    }
}

extension BidInfo {
    @objc public static var EVENT_WIN: String { BidInfo.Companion.shared.EVENT_WIN }
    @objc public static var EVENT_IMP: String { BidInfo.Companion.shared.EVENT_IMP }

    @objc public var nativeAdCacheId: String? { nativeCacheId }

    /// True when the top bid failed to cache and a cheaper cached bid took its place (`isTopBidFiltered`).
    @objc public var topBidFiltered: Bool { isTopBidFiltered }
}

extension AdPosition {
    @objc public static var fullScreen: AdPosition { .fullscreen }
}

extension Position {
    @objc public static var topCenter: Position { .top }
    @objc public static var bottomCenter: Position { .bottom }
}

extension VideoParameters {
    /// `plcmt` under its iOS name.
    @objc public var plcmnt: Signals.Plcmt? {
        get { plcmt }
        set { plcmt = newValue }
    }
}

extension BannerParameters {
    @objc public var interstitialMinWidthPerc: NSNumber? {
        get { interstitialMinWidthPercentage.map { NSNumber(value: $0.intValue) } }
        set { interstitialMinWidthPercentage = newValue.map { KotlinInt(int: $0.int32Value) } }
    }

    @objc public var interstitialMinHeightPerc: NSNumber? {
        get { interstitialMinHeightPercentage.map { NSNumber(value: $0.intValue) } }
        set { interstitialMinHeightPercentage = newValue.map { KotlinInt(int: $0.int32Value) } }
    }
}

extension RewardedVideoAdUnit {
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
}
