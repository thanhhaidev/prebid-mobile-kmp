// A file that imports both SDKs: the names Google Mobile Ads also declares are qualified as with the native SDK.
// Typechecked by scripts/swift_typecheck.sh when third_party/ios-sdks holds GoogleMobileAds.xcframework.

@preconcurrency import PrebidMobile
import GoogleMobileAds
import UIKit

@MainActor
func bothSDKs(frame: CGRect) {
    let prebidBanner = PrebidMobile.BannerView(frame: frame, configID: "prebid-demo-banner-320-50", adSize: CGSize(width: 320, height: 50))
    let size: PrebidMobile.AdSize = PrebidMobile.AdSize(width: 320, height: 50)
    let formats: Set<PrebidMobile.AdFormat> = [.banner, .video]
    let gamBanner = GoogleMobileAds.BannerView(adSize: AdSizeBanner)
    _ = (prebidBanner, size, formats, gamBanner, PrebidBannerView.self, PrebidAdSize.self)
}
