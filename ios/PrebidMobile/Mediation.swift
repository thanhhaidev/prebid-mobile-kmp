import CoreGraphics
import Foundation

// iOS names of the mediation ad units (AdMob, MAX). The `mediationDelegate` is the adapter's
// `AdMobMediationBannerUtils`, `MAXMediationInterstitialUtils`...

extension MediationBaseAdUnit {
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

extension MediationBannerAdUnit {
    @objc public convenience init(configID: String, size: CGSize, mediationDelegate: PrebidMediationDelegate) {
        self.init(configId: configID, adSize: AdSize(width: Int32(size.width), height: Int32(size.height)), delegate: mediationDelegate)
    }

    @objc public var configID: String { configId }

    /// Seconds between refreshes, 30 to 120; 0 turns refresh off.
    @objc public var refreshInterval: TimeInterval {
        get { TimeInterval(refreshIntervalSeconds) }
        set { refreshIntervalSeconds = Int32(newValue) }
    }

    @objc public var adFormats: Set<AdFormat> {
        get { adUnitFormats }
        set { adUnitFormats = newValue }
    }

    @objc public func adObjectDidFailToLoadAd(adObject: AnyObject, with error: Error) { onAdFailed() }
}

extension MediationInterstitialAdUnit {
    @objc public convenience init(configId: String, mediationDelegate: PrebidMediationDelegate) {
        self.init(configId: configId, formats: [.banner], delegate: mediationDelegate)
    }

    public convenience init(configId: String, minSizePercentage: CGSize?, mediationDelegate: PrebidMediationDelegate) {
        self.init(configId: configId, formats: [.banner], delegate: mediationDelegate)
        self.minSizePercentage = minSizePercentage.map { AdSize(width: Int32($0.width), height: Int32($0.height)) }
    }

    /// Seconds before a video can be skipped when its VAST has no `skipoffset`.
    @objc public var skipDelay: Double {
        get { Double(skipDelaySeconds) }
        set { skipDelaySeconds = Int32(newValue) }
    }
}

extension MediationRewardedAdUnit {
    @objc public convenience init(configId: String, mediationDelegate: PrebidMediationDelegate) {
        self.init(configId: configId, delegate: mediationDelegate)
    }
}

private final class FetchBidInfoBridge: NSObject, OnFetchDemandResult {
    private let completion: (BidInfo) -> Void
    init(_ completion: @escaping (BidInfo) -> Void) { self.completion = completion }
    func onComplete(bidInfo: BidInfo) { completion(bidInfo) }
}

extension MediationNativeAdUnit {
    @objc public func addNativeAssets(_ assets: [NativeAsset]) { assets.forEach { addAsset(asset: $0) } }
    @objc public func addEventTracker(_ eventTrackers: [NativeEventTracker]) { eventTrackers.forEach { addEventTracker(tracker: $0) } }
    @objc public func setContextType(_ contextType: ContextType) { nativeParameters.contextType = contextType }
    @objc public func setPlacementType(_ placementType: PlacementType) { nativeParameters.placementType = placementType }
    @objc public func setPlacementCount(_ placementCount: Int) { nativeParameters.placementCount = KotlinInt(int: Int32(placementCount)) }
    @objc public func setContextSubType(_ contextSubType: ContextSubType) { nativeParameters.contextSubtype = contextSubType }
    @objc public func setSequence(_ sequence: Int) { nativeParameters.seq = KotlinInt(int: Int32(sequence)) }
    @objc public func setAssetURLSupport(_ assetURLSupport: Int) { nativeParameters.aUrlSupport = assetURLSupport == 1 }
    @objc public func setDURLSupport(_ dURLSupport: Int) { nativeParameters.dUrlSupport = dURLSupport == 1 }
    @objc public func setPrivacy(_ privacy: Int) { nativeParameters.privacy = privacy == 1 }
    @objc public func setExt(_ ext: [String: Any]) { nativeParameters.ext = ext }

    /// Calls `completion` with the auction's `ResultCode`.
    public func fetchDemand(completion: ((ResultCode) -> Void)?) {
        fetchDemandBidInfo(listener: FetchBidInfoBridge { completion?($0.resultCode) })
    }

    @objc public func fetchDemandBidInfo(completion: @escaping (_ bidInfo: BidInfo) -> Void) {
        fetchDemandBidInfo(listener: FetchBidInfoBridge(completion))
    }
}
