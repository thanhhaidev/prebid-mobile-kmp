import UIKit
@preconcurrency import PrebidMobileKMP
import GoogleMobileAds

/// How the app integrates Prebid: the "Integration Kind" filter of Prebid's demo apps.
enum IntegrationKind: String, CaseIterable {
    case gamOriginal = "GAM (Original API)"
    case gam = "GAM"
    case inApp = "In-App"
    case adMob = "AdMob"
    case max = "MAX"

    var color: UIColor {
        switch self {
        case .gamOriginal: return .systemBlue
        case .gam: return .systemTeal
        case .inApp: return .systemOrange
        case .adMob: return .systemPurple
        case .max: return .systemRed
        }
    }
}

enum ExampleFormat: String, CaseIterable {
    case displayBanner = "Display Banner"
    case videoBanner = "Video Banner"
    case displayInterstitial = "Display Interstitial"
    case videoInterstitial = "Video Interstitial"
    case displayRewarded = "Display Rewarded"
    case videoRewarded = "Video Rewarded"
    case native = "Native"
    case multiformat = "Multiformat"
}

/// One screen of the demo: `make` creates the ad, which the example screen loads, shows and destroys.
struct Example {
    let title: String
    let kind: IntegrationKind
    let format: ExampleFormat
    let details: String
    let make: () -> AdExample
}

/// The examples, with the config ids of Prebid's public test server and the ad units of Prebid's own iOS demo app.
/// Not here (not ported to the KMP SDK yet): GAM in-stream video (IMA), native through the rendering API, AdMob and
/// MAX native.
enum Catalog {
    private static let gam = "/21808260008/"
    private static let banner: Set<AdUnitFormat> = [AdUnitFormat.banner]
    private static let video: Set<AdUnitFormat> = [AdUnitFormat.video]
    private static let admobBanner = "ca-app-pub-5922967660082475/9483570409"
    private static let admobInterstitial = "ca-app-pub-5922967660082475/3383099861"
    private static let admobRewarded = "ca-app-pub-5922967660082475/5628505938"

    static let examples: [Example] = [
        // GAM, original API: Prebid sets the keywords, GAM renders the Prebid Universal Creative.
        Example(title: "GAM (Original API) Display Banner 320x50", kind: .gamOriginal, format: .displayBanner,
                details: "BannerAdUnit + AdManagerBannerView") {
            OriginalBanner(adUnitId: gam + "prebid_demo_app_original_api_banner", configId: "prebid-demo-banner-320-50", size: CGSize(width: 320, height: 50))
        },
        Example(title: "GAM (Original API) Display Banner 320x50 [Filter Uncached Bids]", kind: .gamOriginal, format: .displayBanner,
                details: "PrebidMobile.filterOutUncachedBids") {
            OriginalBanner(adUnitId: gam + "prebid_demo_app_original_api_banner", configId: "prebid-demo-banner-320-50",
                           size: CGSize(width: 320, height: 50), filterUncachedBids: true)
        },
        Example(title: "GAM (Original API) Video Banner 300x250", kind: .gamOriginal, format: .videoBanner,
                details: "BannerAdUnit (video) + AdManagerBannerView") {
            OriginalBanner(adUnitId: gam + "prebid-demo-original-api-video-banner", configId: "prebid-demo-video-outstream-original-api",
                           size: CGSize(width: 300, height: 250), formats: video)
        },
        Example(title: "GAM (Original API) Multiformat Banner 300x250", kind: .gamOriginal, format: .multiformat,
                details: "PrebidAdUnit with banner and video") {
            OriginalMultiformatBanner(adUnitId: gam + "prebid-demo-original-banner-multiformat",
                                      configIds: ["prebid-demo-banner-300-250", "prebid-demo-video-outstream-original-api"], native: false)
        },
        Example(title: "GAM (Original API) Multiformat (Banner + Video + Native Styles)", kind: .gamOriginal, format: .multiformat,
                details: "PrebidAdUnit with banner, video and native") {
            OriginalMultiformatBanner(adUnitId: gam + "prebid-demo-multiformat-native-styles",
                                      configIds: ["prebid-demo-banner-300-250", "prebid-demo-video-outstream-original-api", "prebid-demo-banner-native-styles"],
                                      native: true)
        },
        Example(title: "GAM (Original API) Display Interstitial 320x480", kind: .gamOriginal, format: .displayInterstitial,
                details: "InterstitialAdUnit + AdManagerInterstitialAd") {
            OriginalInterstitial(adUnitId: gam + "prebid-demo-app-original-api-display-interstitial",
                                 configId: "prebid-demo-display-interstitial-320-480", formats: banner)
        },
        Example(title: "GAM (Original API) Video Interstitial 320x480", kind: .gamOriginal, format: .videoInterstitial,
                details: "InterstitialAdUnit (video) + AdManagerInterstitialAd") {
            OriginalInterstitial(adUnitId: gam + "prebid-demo-app-original-api-video-interstitial",
                                 configId: "prebid-demo-video-interstitial-320-480-original-api", formats: video)
        },
        Example(title: "GAM (Original API) Multiformat Interstitial 320x480", kind: .gamOriginal, format: .multiformat,
                details: "PrebidAdUnit, interstitial with banner and video") {
            OriginalMultiformatInterstitial(adUnitId: gam + "prebid-demo-intestitial-multiformat",
                                            configIds: ["prebid-demo-display-interstitial-320-480", "prebid-demo-video-interstitial-320-480-original-api"])
        },
        Example(title: "GAM (Original API) Video Rewarded 320x480", kind: .gamOriginal, format: .videoRewarded,
                details: "RewardedVideoAdUnit + RewardedAd") {
            OriginalRewarded(adUnitId: gam + "prebid-demo-app-original-api-video-interstitial", configId: "prebid-demo-video-rewarded-320-480-original-api")
        },
        Example(title: "GAM (Original API) Native In-App", kind: .gamOriginal, format: .native,
                details: "NativeAdUnit + GAM custom native format, rendered by the app") {
            OriginalNativeInApp(adUnitId: gam + "apollo_custom_template_native_ad_unit", configId: "prebid-demo-banner-native-styles", formatId: "11934135")
        },

        // GAM as primary ad server, Prebid renders its bid when GAM's line item wins (rendering API).
        Example(title: "GAM Display Banner 320x50", kind: .gam, format: .displayBanner, details: "BannerView + GAMBannerEventHandler") {
            RenderingBanner(configId: "prebid-demo-banner-320-50", size: CGSize(width: 320, height: 50), gamAdUnit: gam + "prebid_oxb_320x50_banner")
        },
        Example(title: "GAM Video Banner 300x250", kind: .gam, format: .videoBanner, details: "BannerView (video) + GAMBannerEventHandler") {
            RenderingBanner(configId: "prebid-demo-video-outstream", size: CGSize(width: 300, height: 250), formats: video,
                            gamAdUnit: gam + "prebid_oxb_300x250_banner")
        },
        Example(title: "GAM Display Interstitial 320x480", kind: .gam, format: .displayInterstitial,
                details: "InterstitialRenderingAdUnit + GAMInterstitialEventHandler") {
            RenderingInterstitial(configId: "prebid-demo-display-interstitial-320-480", formats: banner, gamAdUnit: gam + "prebid_oxb_html_interstitial")
        },
        Example(title: "GAM Video Interstitial 320x480", kind: .gam, format: .videoInterstitial,
                details: "InterstitialRenderingAdUnit (video) + GAMInterstitialEventHandler") {
            RenderingInterstitial(configId: "prebid-demo-video-interstitial-320-480", formats: video, gamAdUnit: gam + "prebid_oxb_interstitial_video")
        },
        Example(title: "GAM Display Rewarded 320x480", kind: .gam, format: .displayRewarded, details: "RewardedAdUnit + GAMRewardedEventHandler") {
            RenderingRewarded(configId: "prebid-demo-banner-rewarded-time", gamAdUnit: gam + "prebid_oxb_rewarded_video_test")
        },
        Example(title: "GAM Video Rewarded 320x480", kind: .gam, format: .videoRewarded, details: "RewardedAdUnit + GAMRewardedEventHandler") {
            RenderingRewarded(configId: "prebid-demo-video-rewarded-endcard-time", gamAdUnit: gam + "prebid_oxb_rewarded_video_test")
        },

        // In-App: Prebid renders, no ad server.
        Example(title: "In-App Display Banner 320x50", kind: .inApp, format: .displayBanner, details: "BannerView") {
            RenderingBanner(configId: "prebid-demo-banner-320-50", size: CGSize(width: 320, height: 50))
        },
        Example(title: "In-App Display Banner MRAID Expand", kind: .inApp, format: .displayBanner, details: "MRAID 2.0 expand creative") {
            RenderingBanner(configId: "prebid-demo-mraid-expand-1-part", size: CGSize(width: 320, height: 50))
        },
        Example(title: "In-App Display Banner MRAID Resize", kind: .inApp, format: .displayBanner, details: "MRAID 2.0 resize creative") {
            RenderingBanner(configId: "prebid-demo-mraid-resize", size: CGSize(width: 320, height: 50))
        },
        Example(title: "In-App Display Banner MRAID Resize With Errors", kind: .inApp, format: .displayBanner,
                details: "MRAID resize calls that must fail") {
            RenderingBanner(configId: "prebid-demo-mraid-resize-with-errors", size: CGSize(width: 320, height: 50))
        },
        Example(title: "In-App Display Banner Plugin Renderer 320x50", kind: .inApp, format: .displayBanner,
                details: "A plugin renderer (SampleRenderer) draws the bid") {
            RenderingBanner(configId: "prebid-demo-display-banner-320-50-custom-ad-view-renderer", size: CGSize(width: 320, height: 50), pluginRenderer: true)
        },
        Example(title: "In-App Display Banner Extended ID Provider 320x50", kind: .inApp, format: .displayBanner,
                details: "An ExtendedIdProvider adds its EIDs to the request") {
            RenderingBanner(configId: "prebid-demo-banner-320-50", size: CGSize(width: 320, height: 50), extendedIds: true)
        },
        Example(title: "In-App Video Banner 300x250", kind: .inApp, format: .videoBanner, details: "BannerView (video, outstream)") {
            RenderingBanner(configId: "prebid-demo-video-outstream", size: CGSize(width: 300, height: 250), formats: video)
        },
        Example(title: "In-App Display Interstitial 320x480", kind: .inApp, format: .displayInterstitial, details: "InterstitialRenderingAdUnit") {
            RenderingInterstitial(configId: "prebid-demo-display-interstitial-320-480", formats: banner)
        },
        Example(title: "In-App Video Interstitial 320x480", kind: .inApp, format: .videoInterstitial, details: "InterstitialRenderingAdUnit (video)") {
            RenderingInterstitial(configId: "prebid-demo-video-interstitial-320-480", formats: video)
        },
        Example(title: "In-App Video Interstitial Vertical", kind: .inApp, format: .videoInterstitial, details: "Portrait video") {
            RenderingInterstitial(configId: "prebid-demo-video-interstitial-vertical", formats: video)
        },
        Example(title: "In-App Video Interstitial Landscape", kind: .inApp, format: .videoInterstitial, details: "Landscape video with end card") {
            RenderingInterstitial(configId: "prebid-demo-video-interstitial-landscape-with-end-card", formats: video)
        },
        Example(title: "In-App Display Rewarded 320x480", kind: .inApp, format: .displayRewarded, details: "RewardedAdUnit, HTML creative") {
            RenderingRewarded(configId: "prebid-demo-banner-rewarded-time")
        },
        Example(title: "In-App Video Rewarded 320x480", kind: .inApp, format: .videoRewarded, details: "RewardedAdUnit, video with end card") {
            RenderingRewarded(configId: "prebid-demo-video-rewarded-endcard-time")
        },
        Example(title: "In-App Native", kind: .inApp, format: .native, details: "NativeAdUnit + PrebidNativeAd, rendered by the app") {
            InAppNative(configId: "prebid-demo-banner-native-styles")
        },

        // AdMob mediation: the Prebid adapters render the bid when AdMob's waterfall picks it.
        Example(title: "AdMob Display Banner 320x50", kind: .adMob, format: .displayBanner, details: "MediationBannerAdUnit + PrebidAdMobBannerAdapter") {
            AdMobBanner(adUnitId: admobBanner, configId: "prebid-demo-banner-320-50", size: CGSize(width: 320, height: 50), formats: banner)
        },
        Example(title: "AdMob Video Banner 300x250", kind: .adMob, format: .videoBanner, details: "MediationBannerAdUnit (video) + PrebidAdMobBannerAdapter") {
            AdMobBanner(adUnitId: admobBanner, configId: "prebid-demo-video-outstream", size: CGSize(width: 300, height: 250), formats: video)
        },
        Example(title: "AdMob Display Interstitial 320x480", kind: .adMob, format: .displayInterstitial,
                details: "MediationInterstitialAdUnit + PrebidAdMobInterstitialAdapter") {
            AdMobInterstitial(adUnitId: admobInterstitial, configId: "prebid-demo-display-interstitial-320-480", formats: banner)
        },
        Example(title: "AdMob Video Interstitial 320x480", kind: .adMob, format: .videoInterstitial,
                details: "MediationInterstitialAdUnit (video) + PrebidAdMobInterstitialAdapter") {
            AdMobInterstitial(adUnitId: admobInterstitial, configId: "prebid-demo-video-interstitial-320-480", formats: video)
        },
        Example(title: "AdMob Display Rewarded 320x480", kind: .adMob, format: .displayRewarded, details: "MediationRewardedAdUnit + PrebidAdMobRewardedAdapter") {
            AdMobRewarded(adUnitId: admobRewarded, configId: "prebid-demo-banner-rewarded-time")
        },
        Example(title: "AdMob Video Rewarded 320x480", kind: .adMob, format: .videoRewarded, details: "MediationRewardedAdUnit + PrebidAdMobRewardedAdapter") {
            AdMobRewarded(adUnitId: admobRewarded, configId: "prebid-demo-video-rewarded-endcard-time")
        },

        // AppLovin MAX mediation.
        Example(title: "MAX Display Banner 320x50", kind: .max, format: .displayBanner, details: "MediationBannerAdUnit + PrebidMAXMediationAdapter") {
            MaxBanner(adUnitId: "5419948894cdf762", configId: "prebid-demo-banner-320-50", size: CGSize(width: 320, height: 50))
        },
        Example(title: "MAX Video Banner 300x250", kind: .max, format: .videoBanner, details: "MREC") {
            MaxBanner(adUnitId: "2f88579e8f07bc23", configId: "prebid-demo-video-outstream", size: CGSize(width: 300, height: 250))
        },
        Example(title: "MAX Display Interstitial 320x480", kind: .max, format: .displayInterstitial, details: "MediationInterstitialAdUnit") {
            MaxInterstitial(adUnitId: "98e49039f26d7f00", configId: "prebid-demo-display-interstitial-320-480", formats: banner)
        },
        Example(title: "MAX Video Interstitial 320x480", kind: .max, format: .videoInterstitial, details: "MediationInterstitialAdUnit (video)") {
            MaxInterstitial(adUnitId: "98e49039f26d7f00", configId: "prebid-demo-video-interstitial-320-480", formats: video)
        },
        Example(title: "MAX Video Rewarded 320x480", kind: .max, format: .videoRewarded, details: "MediationRewardedAdUnit") {
            MaxRewarded(adUnitId: "f7a08e702c6bec54", configId: "prebid-demo-video-rewarded-endcard-time")
        },
    ]
}
