import UIKit
import PrebidMobile

let bench = Bench(name: "native")
var unit: BannerAdUnit!

func startBench() {
    Prebid.shared.prebidServerAccountId = "bench"
    let t0 = Bench.now()
    try! Prebid.initializeSDK(serverURL: "http://127.0.0.1:8765/openrtb2/auction", gadMobileAdsVersion: nil) { _, _ in
        DispatchQueue.main.async {
            bench.initMs = Bench.now() - t0
            unit = BannerAdUnit(configId: "bench-banner", size: CGSize(width: 320, height: 50))
            bench.run { done in unit.fetchDemand(completionBidInfo: { info in done(info.resultCode == .prebidDemandFetchSuccess) }) }
        }
    }
}

UIApplicationMain(CommandLine.argc, CommandLine.unsafeArgv, nil, NSStringFromClass(AppDelegate.self))
