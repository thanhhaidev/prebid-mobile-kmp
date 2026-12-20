import UIKit
import PrebidMobile

// Sends the bid request of each scenario with prebid-mobile-ios to benchmarks/golden/record_requests.py, which keeps
// its body under the scenario's name. The scenarios match benchmarks/golden/native-android's GoldenActivity and prebid-mobile-kmp's GoldenRequestTest:
// the same settings, in the same order, with the iOS SDK's names.

let server = ProcessInfo.processInfo.environment["GOLDEN_SERVER"] ?? "http://127.0.0.1:8790"
let globalOrtb = """
{"app":{"content":{"id":"content-1","title":"Episode","episode":3,"data":[{"id":"d1","name":"pub","segment":[{"id":"s1"}]}]}},"user":{"data":[{"id":"ud","name":"provider","segment":[{"id":"seg"}]}]},"source":{"schain":{"complete":1,"ver":"1.0","nodes":[{"asi":"example.com","sid":"1","hp":1}]}},"regs":{"ext":{"dsa":{"dsarequired":1}}}}
"""
let impOrtb = #"{"bidfloor":0.5,"ext":{"data":{"section":"sports"}}}"#

/// Ad objects stay alive until their request is sent.
var keep: [AnyObject] = []

func reset() {
    let prebid = Prebid.shared
    prebid.prebidServerAccountId = "golden-account"
    prebid.storedAuctionResponse = nil
    prebid.clearStoredBidResponses()
    prebid.pbsDebug = false
    prebid.includeWinners = false
    prebid.includeBidderKeys = false
    prebid.shareGeoLocation = false
    prebid.shouldAssignNativeAssetID = false
    prebid.eidsPlacement = .openRTB26
    let targeting = Targeting.shared
    targeting.subjectToGDPR = nil
    targeting.gdprConsentString = nil
    targeting.subjectToCOPPA = nil
    targeting.clearUserKeywords()
    targeting.clearAppExtData()
    targeting.clearAccessControlList()
    targeting.clearExternalUserIds()
    targeting.publisherName = nil
    targeting.userExt = nil
    targeting.setGlobalORTBConfig(nil)
    targeting.sendSharedId = false
}

func fetch(_ unit: AdUnit) {
    keep.append(unit)
    unit.fetchDemand(completionBidInfo: { _ in })
}

func asset(title length: Int) -> NativeAssetTitle { NativeAssetTitle(length: length, required: true) }

func image(_ type: ImageAsset, _ size: Int) -> NativeAssetImage {
    let image = NativeAssetImage(minimumWidth: size, minimumHeight: size, required: true)
    image.type = type
    image.width = size
    image.height = size
    return image
}

let scenarios: [(String, () -> Void)] = [
    ("banner", {
        let unit = BannerAdUnit(configId: "cfg-banner", size: CGSize(width: 320, height: 50))
        unit.addAdditionalSize(sizes: [CGSize(width: 300, height: 250)])
        let parameters = BannerParameters()
        parameters.api = [Signals.Api.MRAID_3, Signals.Api.OMID_1]
        unit.bannerParameters = parameters
        fetch(unit)
    }),
    ("interstitial", {
        fetch(InterstitialAdUnit(configId: "cfg-interstitial", minWidthPerc: 50, minHeightPerc: 70))
    }),
    ("interstitial_multiformat", {
        let unit = InterstitialAdUnit(configId: "cfg-interstitial-mf")
        unit.adFormats = [.banner, .video]
        fetch(unit)
    }),
    ("video_instream", {
        let unit = InstreamVideoAdUnit(configId: "cfg-video", size: CGSize(width: 640, height: 480))
        let parameters = VideoParameters(mimes: ["video/mp4", "video/webm"])
        parameters.protocols = [Signals.Protocols.VAST_2_0, Signals.Protocols.VAST_3_0, Signals.Protocols(integerLiteral: 11)]
        parameters.playbackMethod = [Signals.PlaybackMethod.AutoPlaySoundOff]
        parameters.api = [Signals.Api.VPAID_2, Signals.Api.OMID_1]
        parameters.placement = Signals.Placement.InStream
        parameters.plcmnt = Signals.Plcmnt.Instream
        parameters.startDelay = Signals.StartDelay.PreRoll
        parameters.minDuration = 5
        parameters.maxDuration = 30
        parameters.minBitrate = 300
        parameters.maxBitrate = 1500
        parameters.linearity = 1
        parameters.battr = [Signals.CreativeAttribute.AudioAd_Autoplay]
        unit.videoParameters = parameters
        fetch(unit)
    }),
    ("rewarded_video", { fetch(RewardedVideoAdUnit(configId: "cfg-rewarded")) }),
    ("native", {
        let sponsored = NativeAssetData(type: .sponsored, required: true)
        let description = NativeAssetData(type: .description, required: false)
        description.length = 140
        let unit = NativeRequest(
            configId: "cfg-native",
            assets: [asset(title: 90), image(.Icon, 20), image(.Main, 200), sponsored, description],
            eventTrackers: [NativeEventTracker(event: .Impression, methods: [.Image, .js])]
        )
        unit.context = .Social
        unit.contextSubType = .Social
        unit.placementType = .FeedContent
        unit.placementCount = 1
        unit.sequence = 0
        unit.asseturlsupport = 1
        unit.durlsupport = 1
        unit.privacy = 1
        fetch(unit)
    }),
    ("multiformat", {
        let banner = BannerParameters()
        banner.adSizes = [CGSize(width: 320, height: 50)]
        let video = VideoParameters(mimes: ["video/mp4"])
        video.adSize = CGSize(width: 320, height: 480)
        let native = NativeParameters()
        native.assets = [asset(title: 90)]
        let request = PrebidRequest(bannerParameters: banner, videoParameters: video, nativeParameters: native)
        request.setGPID("/1/multiformat")
        let unit = PrebidAdUnit(configId: "cfg-multiformat")
        keep.append(unit)
        unit.fetchDemand(request: request) { _ in }
    }),
    ("targeting", {
        let targeting = Targeting.shared
        targeting.subjectToGDPR = true
        targeting.gdprConsentString = "CONSENT-STRING"
        targeting.subjectToCOPPA = true
        targeting.addUserKeyword("news")
        targeting.addUserKeyword("sports")
        targeting.addAppExtData(key: "section", value: "home")
        targeting.addBidderToAccessControlList("appnexus")
        targeting.publisherName = "Golden Publisher"
        targeting.setGlobalORTBConfig(globalOrtb)
        let unit = BannerAdUnit(configId: "cfg-targeting", size: CGSize(width: 300, height: 250))
        unit.setGPID("/1/golden")
        unit.pbAdSlot = "golden-slot"
        unit.setImpORTBConfig(impOrtb)
        fetch(unit)
    }),
    ("user_ids", {
        Targeting.shared.setExternalUserIds([
            ExternalUserId(source: "adserver.org", uids: [UserUniqueID(uniqueId: "tdid-1", aType: 1)]),
            ExternalUserId(source: "liveramp.com", uids: [UserUniqueID(uniqueId: "ramp-1", aType: 3)]),
        ])
        Prebid.shared.eidsPlacement = .compatible
        fetch(BannerAdUnit(configId: "cfg-user-ids", size: CGSize(width: 320, height: 50)))
    }),
    ("server_settings", {
        let prebid = Prebid.shared
        prebid.storedAuctionResponse = "stored-response-1"
        prebid.addStoredBidResponse(bidder: "appnexus", responseId: "bid-response-1")
        prebid.pbsDebug = true
        prebid.includeWinners = true
        prebid.includeBidderKeys = true
        fetch(BannerAdUnit(configId: "cfg-server", size: CGSize(width: 320, height: 50)))
    }),
    ("rendering_banner", {
        let view = BannerView(
            frame: CGRect(x: 0, y: 0, width: 320, height: 50),
            configID: "cfg-rendering-banner",
            adSize: CGSize(width: 320, height: 50)
        )
        keep.append(view)
        view.loadAd()
    }),
    ("rendering_interstitial", {
        let unit = InterstitialRenderingAdUnit(configID: "cfg-rendering-interstitial")
        keep.append(unit)
        unit.loadAd()
    }),
    ("rendering_rewarded", {
        let unit = RewardedAdUnit(configID: "cfg-rendering-rewarded")
        keep.append(unit)
        unit.loadAd()
    }),
]

func get(_ path: String) -> String? {
    let done = DispatchSemaphore(value: 0)
    var text: String?
    URLSession.shared.dataTask(with: URL(string: server + path)!) { data, _, _ in
        text = data.flatMap { String(data: $0, encoding: .utf8) }
        done.signal()
    }.resume()
    done.wait()
    return text
}

/// One scenario at a time: the next resets the shared settings only once the server has this one's request.
func run(_ index: Int) {
    guard index < scenarios.count else {
        DispatchQueue.global().async { _ = get("/done"); exit(0) }
        return
    }
    let (name, start) = scenarios[index]
    DispatchQueue.global().async {
        _ = get("/scenario/\(name)")
        DispatchQueue.main.async { reset(); start() }
        for _ in 0..<100 where get("/received") != "yes" { usleep(100_000) }
        print("GOLDEN \(name)")
        DispatchQueue.main.async { run(index + 1) }
    }
}

final class AppDelegate: UIResponder, UIApplicationDelegate {
    var window: UIWindow?

    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        window = UIWindow(frame: UIScreen.main.bounds)
        window?.rootViewController = UIViewController()
        window?.makeKeyAndVisible()
        if ProcessInfo.processInfo.environment["GOLDEN_MODE"] == "responses" { recordOmCalls() }
        // As an app does: initializing registers the SDK's own renderer, which the rendering requests list.
        Prebid.shared.shouldDisableStatusCheck = true
        try! Prebid.initializeSDK(serverURL: server + "/openrtb2/auction") { status, _ in
            print("GOLDEN initialized \(status.rawValue)")
            Prebid.shared.prebidServerAccountId = "golden-account"
            let responses = ProcessInfo.processInfo.environment["GOLDEN_MODE"] == "responses"
            DispatchQueue.main.async { responses ? runResponses(0) : run(0) }
        }
        return true
    }

    /// The golden ads' clicks lead here (golden://landing): the app stays on the scenario.
    func application(_ app: UIApplication, open url: URL, options: [UIApplication.OpenURLOptionsKey: Any] = [:]) -> Bool { true }
}

UIApplicationMain(CommandLine.argc, CommandLine.unsafeArgv, nil, NSStringFromClass(AppDelegate.self))
