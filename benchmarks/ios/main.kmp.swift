import UIKit
import PrebidMobileKMP

let bench = Bench(name: "kmp")
var unit: BannerAdUnit!

final class Listener: NSObject, OnFetchDemandResult {
    let done: (Bool) -> Void
    init(_ done: @escaping (Bool) -> Void) { self.done = done }
    func onComplete(bidInfo: BidInfo) { done(bidInfo.resultCode == ResultCode.success) }
}

func startBench() {
    PrebidMobile.shared.prebidServerAccountId = "bench"
    PrebidMobile.shared.prebidServerHost = "http://127.0.0.1:8765/openrtb2/auction"
    let t0 = Bench.now()
    PrebidMobile.shared.initializeSdk(completion: { _ in
        DispatchQueue.main.async {
            bench.initMs = Bench.now() - t0
            unit = BannerAdUnit(configId: "bench-banner", width: 320, height: 50, formats: [AdUnitFormat.banner])
            bench.run { done in unit.fetchDemand(listener: Listener(done)) }
        }
    })
}

UIApplicationMain(CommandLine.argc, CommandLine.unsafeArgv, nil, NSStringFromClass(AppDelegate.self))
