// Code written for prebid-mobile-ios, as its documentation and demo app write it: it compiles against Prebid Mobile
// KMP through the `PrebidMobile` Swift module, with no change but the package.

import UIKit
import PrebidMobile

func nativeSetUp() throws {
    Prebid.shared.prebidServerAccountId = "0689a263-318d-448b-a3d4-b02e8a709d9d"
    Prebid.shared.timeoutMillis = 3000
    Prebid.shared.shareGeoLocation = true
    Prebid.shared.pbsDebug = true
    Prebid.shared.storedAuctionResponse = "response-prebid-banner-320-50"
    Prebid.shared.includeWinners = true
    Prebid.shared.includeBidderKeys = true
    Prebid.shared.addStoredBidResponse(bidder: "appnexus", responseId: "221144")

    try Prebid.initializeSDK(serverURL: "https://prebid-server-test-j.prebid.org/openrtb2/auction")
    try Prebid.initializeSDK(serverURL: "https://prebid-server-test-j.prebid.org/openrtb2/auction") { status, error in
        switch status {
        case .succeeded: print("Prebid SDK successfully initialized")
        case .serverStatusWarning: print("Prebid Server status checking failed: \(String(describing: error))")
        default: print("Initialization failed: \(String(describing: error))")
        }
    }
    try Prebid.initializeSDK(serverURL: "https://prebid-server-test-j.prebid.org/openrtb2/auction", gadMobileAdsVersion: "13.13.0") { _, _ in }
    print(Prebid.shared.version)

    Targeting.shared.subjectToGDPR = true
    Targeting.shared.gdprConsentString = "BOMyQRvOMyQRvABABBAAABAAAAAAEA"
    Targeting.shared.purposeConsents = "100000000000000000000000"
    Targeting.shared.subjectToCOPPA = false
    Targeting.shared.storeURL = "https://apps.apple.com/app/id1234567890"
    Targeting.shared.domain = "example.com"
    Targeting.shared.addAppExtData(key: "category", value: "sports")
    Targeting.shared.addAppKeyword("sports")
    Targeting.shared.addUserKeyword("news")
    Targeting.shared.addBidderToAccessControlList("appnexus")
    Targeting.shared.setLatitude(52.52, longitude: 13.40)
    Targeting.shared.locationPrecision = 2
    Targeting.shared.addExternalUserId(ExternalUserId(source: "adserver.org", uids: [UserUniqueID(uniqueId: "111111", aType: 1)]))
    Targeting.shared.removeExternalUserId("adserver.org")
    if let gdpr = Targeting.shared.subjectToGDPR, gdpr, Targeting.shared.getDeviceAccessConsent() == true {
        print(Targeting.shared.getPurposeConsent(index: 0) ?? false, Targeting.shared.isAllowedAccessDeviceData())
    }
}

func nativeOriginalApi(gamRequest: AnyObject) {
    let adUnit = BannerAdUnit(configId: "prebid-demo-banner-320-50", size: CGSize(width: 320, height: 50))
    adUnit.setAutoRefreshMillis(time: 30000)
    adUnit.pbAdSlot = "/21808260008/prebid_demo_app_original_api_banner"
    adUnit.setGPID("/21808260008/prebid_demo_app_original_api_banner")
    adUnit.setImpORTBConfig("{\"bidfloor\":0.01}")

    let parameters = BannerParameters()
    parameters.api = [Signals.Api.MRAID_2, Signals.Api.OMID_1]
    adUnit.bannerParameters = parameters

    adUnit.fetchDemand(adObject: gamRequest) { resultCode in
        switch resultCode {
        case .prebidDemandFetchSuccess: print("Prebid demand fetch successful")
        case .prebidDemandNoBids: print("No bids")
        default: print("Prebid demand fetch failed: \(resultCode.rawValue)")
        }
    }
    adUnit.fetchDemand(completionBidInfo: { bidInfo in
        guard bidInfo.resultCode == .prebidDemandFetchSuccess else { return }
        print(bidInfo.targetingKeywords ?? [:], bidInfo.nativeAdCacheId ?? "", BidInfo.EVENT_WIN)
    })

    let videoBanner = BannerAdUnit(configId: "prebid-demo-video-outstream", size: CGSize(width: 300, height: 250))
    videoBanner.adFormats = [.video]
    let videoParameters = VideoParameters(mimes: ["video/mp4"])
    videoParameters.protocols = [Signals.Protocols.VAST_2_0]
    videoParameters.playbackMethod = [Signals.PlaybackMethod.AutoPlaySoundOff]
    videoParameters.placement = Signals.Placement.InBanner
    videoParameters.plcmnt = Signals.Plcmt.AccompanyingContent
    videoBanner.videoParameters = videoParameters

    let interstitial = InterstitialAdUnit(configId: "prebid-demo-display-interstitial-320-480", minWidthPerc: 50, minHeightPerc: 70)
    interstitial.adFormats = [.banner, .video]
    _ = InterstitialAdUnit(configId: "prebid-demo-display-interstitial-320-480")
    _ = RewardedVideoAdUnit(configId: "prebid-demo-video-rewarded-320-480-original-api")
    let instream = InstreamVideoAdUnit(configId: "prebid-demo-video-interstitial-320-480-original-api", size: CGSize(width: 320, height: 480))
    instream.videoParameters = videoParameters
}

func nativeNativeAds() -> NativeRequest {
    let image = NativeAssetImage(minimumWidth: 200, minimumHeight: 200, required: true)
    image.type = ImageAsset.Main
    let icon = NativeAssetImage(minimumWidth: 20, minimumHeight: 20, required: true)
    icon.type = ImageAsset.Icon
    let title = NativeAssetTitle(length: 90, required: true)
    let body = NativeAssetData(type: DataAsset.description, required: true)
    let cta = NativeAssetData(type: DataAsset.ctatext, required: true)
    let sponsored = NativeAssetData(type: DataAsset.sponsored, required: true)
    let tracker = NativeEventTracker(event: EventType.Impression, methods: [EventTracking.Image, EventTracking.js])

    let nativeUnit = NativeRequest(configId: "prebid-demo-banner-native-styles", assets: [title, icon, image, sponsored, body, cta], eventTrackers: [tracker])
    nativeUnit.context = ContextType.Social
    nativeUnit.placementType = PlacementType.FeedContent
    nativeUnit.contextSubType = ContextSubType.Social
    nativeUnit.fetchDemand { bidInfo in
        guard let cacheId = bidInfo.nativeAdCacheId, let ad = NativeAd.create(cacheId: cacheId) else { return }
        print(ad.title, ad.callToAction)
    }
    return nativeUnit
}

final class NativeNamesController: UIViewController, BannerViewDelegate, InterstitialAdUnitDelegate, RewardedAdUnitDelegate, NativeAdEventDelegate {
    private var bannerView: BannerView!
    private var interstitial: InterstitialRenderingAdUnit!
    private var rewarded: RewardedAdUnit!

    override func viewDidLoad() {
        super.viewDidLoad()
        let size = CGSize(width: 320, height: 50)
        bannerView = BannerView(frame: CGRect(origin: .zero, size: size), configID: "prebid-demo-banner-320-50", adSize: size)
        bannerView.delegate = self
        bannerView.adFormats = [.banner]
        bannerView.refreshInterval = 30
        view.addSubview(bannerView)
        bannerView.loadAd()

        interstitial = InterstitialRenderingAdUnit(configID: "prebid-demo-display-interstitial-320-480")
        interstitial.delegate = self
        interstitial.adFormats = [.banner, .video]
        interstitial.loadAd()

        rewarded = RewardedAdUnit(configID: "prebid-demo-video-rewarded-320-480")
        rewarded.delegate = self
        rewarded.loadAd()
    }

    func bannerViewPresentationController() -> UIViewController? { self }
    func bannerView(_ bannerView: BannerView, didReceiveAdWithAdSize adSize: CGSize) { print(adSize) }
    func bannerView(_ bannerView: BannerView, didFailToReceiveAdWith error: Error) { print(error.localizedDescription) }

    func interstitialDidReceiveAd(_ interstitial: InterstitialRenderingAdUnit) {
        if interstitial.isReady { interstitial.show(from: self) }
    }
    func interstitial(_ interstitial: InterstitialRenderingAdUnit, didFailToReceiveAdWithError error: Error?) {}

    func rewardedAdDidReceiveAd(_ rewardedAd: RewardedAdUnit) { rewardedAd.show(from: self) }
    func rewardedAdUserDidEarnReward(_ rewardedAd: RewardedAdUnit, reward: PrebidReward) { print(reward.type, reward.count) }

    func adWasClicked(ad: NativeAd) {}
}
