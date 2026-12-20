// The iOS example of website/docs/migration.mdx, as written there.

import PrebidMobile
import UIKit

final class MigrationDocExample: NSObject, BannerViewDelegate {
    func bannerViewPresentationController() -> UIViewController? { nil }

    @MainActor
    func run(request: NSMutableDictionary, frame: CGRect) throws {
        try Prebid.initializeSDK(serverURL: "https://prebid-server-test-j.prebid.org/openrtb2/auction") { status, error in }
        Prebid.shared.prebidServerAccountId = "0689a263-318d-448b-a3d4-b02e8a709d9d"
        Targeting.shared.subjectToGDPR = true

        let adUnit = BannerAdUnit(configId: "prebid-demo-banner-320-50", size: CGSize(width: 320, height: 50))
        adUnit.fetchDemand(adObject: request) { resultCode in
            if resultCode == .prebidDemandFetchSuccess { /* load the ad */ }
        }

        let bannerView = BannerView(frame: frame, configID: "prebid-demo-banner-320-50", adSize: CGSize(width: 320, height: 50))
        bannerView.delegate = self
        bannerView.loadAd()
    }
}
