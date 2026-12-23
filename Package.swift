// swift-tools-version:5.9
// The iOS side of Prebid Mobile KMP as a Swift package: the Kotlin framework, the `PrebidMobile` module (the Kotlin
// framework under the native iOS SDK's names, so `import PrebidMobile` code compiles unchanged) and the thin Swift
// adapters for GAM, AdMob and MAX (the products of the native iOS SDK, same module and class names).
//
// Two ways to resolve it:
// - A release tag: `release` below names the version, and the binaries are the zips attached to that GitHub release
//   (.github/workflows/release.yml fills it in and tags the commit). Google Mobile Ads and AppLovin come from their
//   vendors' own Swift packages.
// - A checkout for development (`release` nil, or PREBID_KMP_LOCAL=1): the framework this checkout builds,
//   `./gradlew :prebid-mobile-kmp:assemblePrebidMobileKMPReleaseXCFramework`, and the vendors' xcframeworks in
//   third_party/ios-sdks (`scripts/fetch_ios_sdks.sh`).

import PackageDescription

/// The release this manifest belongs to, and the SHA-256 checksums (`swift package compute-checksum`) of its zips.
let release: (version: String, kmpChecksum: String, omsdkChecksum: String)? = (version: "1.0.0", kmpChecksum: "aa6e0bb0d835cfb16c74d21ab40c17a7ec184c7c6e18974dd7deadc07f7fa094", omsdkChecksum: "1c90467f2b59679eb5fb6cde29b638842b91b0e68f6bc3a56fa6ac72b6f14df5")

let local = release == nil || Context.environment["PREBID_KMP_LOCAL"] != nil
let repository = "https://github.com/thanhhaidev/prebid-mobile-kmp"

var binaries: [Target]
var dependencies: [Package.Dependency] = []
let googleMobileAds: Target.Dependency
let appLovin: Target.Dependency

if let release, !local {
    let base = "\(repository)/releases/download/\(release.version)"
    binaries = [
        .binaryTarget(name: "PrebidMobileKMP", url: "\(base)/PrebidMobileKMP.xcframework.zip", checksum: release.kmpChecksum),
        .binaryTarget(name: "PrebidMobileOMSDK", url: "\(base)/OMSDK_Prebidorg.xcframework.zip", checksum: release.omsdkChecksum),
    ]
    dependencies = [
        .package(url: "https://github.com/googleads/swift-package-manager-google-mobile-ads.git", from: "13.13.0"),
        .package(url: "https://github.com/AppLovin/AppLovin-MAX-Swift-Package.git", from: "13.7.1"),
    ]
    googleMobileAds = .product(name: "GoogleMobileAds", package: "swift-package-manager-google-mobile-ads")
    appLovin = .product(name: "AppLovinSDK", package: "AppLovin-MAX-Swift-Package")
} else {
    binaries = [
        .binaryTarget(name: "PrebidMobileKMP", path: "core/build/XCFrameworks/release/PrebidMobileKMP.xcframework"),
        .binaryTarget(name: "PrebidMobileOMSDK", path: "third_party/omsdk/ios/OMSDK_Prebidorg.xcframework"),
        .binaryTarget(name: "GoogleMobileAds", path: "third_party/ios-sdks/gma/GoogleMobileAds.xcframework"),
        .binaryTarget(name: "AppLovinSDK", path: "third_party/ios-sdks/applovin/AppLovinSDK.xcframework"),
    ]
    googleMobileAds = "GoogleMobileAds"
    appLovin = "AppLovinSDK"
}

let package = Package(
    name: "PrebidMobileKMP",
    platforms: [.iOS(.v15)],
    products: [
        .library(name: "PrebidMobile", targets: ["PrebidMobile"]),
        .library(name: "PrebidMobileKMP", targets: ["PrebidMobileKMP", "PrebidMobileOMSDK"]),
        .library(name: "PrebidMobileGAMEventHandlers", targets: ["PrebidMobileGAMEventHandlers"]),
        .library(name: "PrebidMobileAdMobAdapters", targets: ["PrebidMobileAdMobAdapters"]),
        .library(name: "PrebidMobileMAXAdapters", targets: ["PrebidMobileMAXAdapters"]),
    ],
    dependencies: dependencies,
    targets: binaries + [
        .target(
            name: "PrebidMobile",
            dependencies: ["PrebidMobileKMP", "PrebidMobileOMSDK"],
            path: "ios/PrebidMobile"
        ),
        .target(
            name: "PrebidMobileGAMEventHandlers",
            dependencies: ["PrebidMobileKMP", "PrebidMobileOMSDK", googleMobileAds],
            path: "adapters/ios/PrebidMobileGAMEventHandlers"
        ),
        .target(
            name: "PrebidMobileAdMobAdapters",
            dependencies: ["PrebidMobileKMP", "PrebidMobileOMSDK", googleMobileAds],
            path: "adapters/ios/PrebidMobileAdMobAdapters"
        ),
        .target(
            name: "PrebidMobileMAXAdapters",
            dependencies: ["PrebidMobileKMP", "PrebidMobileOMSDK", appLovin],
            path: "adapters/ios/PrebidMobileMAXAdapters"
        ),
    ]
)

if local {
    // A release brings Google Mobile Ads and AppLovin as the vendors' own packages, so an app that imports them itself
    // finds their products by name. A checkout has them as binary targets instead: vend those under the same product
    // names, so the app resolves the same way.
    package.products += [
        .library(name: "GoogleMobileAds", targets: ["GoogleMobileAds"]),
        .library(name: "AppLovinSDK", targets: ["AppLovinSDK"]),
    ]
}
