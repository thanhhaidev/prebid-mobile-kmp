package org.prebid.kmp.demo

import org.prebid.kmp.demo.examples.AdMobBanner
import org.prebid.kmp.demo.examples.AdMobInterstitial
import org.prebid.kmp.demo.examples.AdMobRewarded
import org.prebid.kmp.demo.examples.InAppNative
import org.prebid.kmp.demo.examples.MaxBanner
import org.prebid.kmp.demo.examples.MaxInterstitial
import org.prebid.kmp.demo.examples.MaxRewarded
import org.prebid.kmp.demo.examples.OriginalBanner
import org.prebid.kmp.demo.examples.OriginalInterstitial
import org.prebid.kmp.demo.examples.OriginalMultiformatBanner
import org.prebid.kmp.demo.examples.OriginalMultiformatInterstitial
import org.prebid.kmp.demo.examples.OriginalNativeInApp
import org.prebid.kmp.demo.examples.OriginalNativeStyles
import org.prebid.kmp.demo.examples.OriginalRewarded
import org.prebid.kmp.demo.examples.RenderingBanner
import org.prebid.kmp.demo.examples.RenderingInterstitial
import org.prebid.kmp.demo.examples.RenderingRewarded
import org.prebid.mobile.AdSize
import org.prebid.mobile.AdUnitFormat

/** How the app integrates Prebid: the "Integration Kind" filter of Prebid's demo apps. */
enum class IntegrationKind(val title: String, val color: Int) {
    GAM_ORIGINAL("GAM (Original API)", 0xFF1E5AA8.toInt()),
    GAM("GAM", 0xFF0F8A6C.toInt()),
    IN_APP("In-App", 0xFFE67E22.toInt()),
    ADMOB("AdMob", 0xFF8E44AD.toInt()),
    MAX("MAX", 0xFFC0392B.toInt()),
}

enum class AdFormat(val title: String) {
    DISPLAY_BANNER("Display Banner"),
    VIDEO_BANNER("Video Banner"),
    DISPLAY_INTERSTITIAL("Display Interstitial"),
    VIDEO_INTERSTITIAL("Video Interstitial"),
    DISPLAY_REWARDED("Display Rewarded"),
    VIDEO_REWARDED("Video Rewarded"),
    NATIVE("Native"),
    MULTIFORMAT("Multiformat"),
}

/** One screen of the demo: [create] makes the ad, which the example screen loads, shows and destroys. */
class Example(
    val title: String,
    val kind: IntegrationKind,
    val format: AdFormat,
    val details: String,
    val create: () -> AdExample,
)

/**
 * The examples, with the config ids of Prebid's public test server and the ad units of Prebid's own demo apps.
 * Not here (not ported to the KMP SDK yet): GAM in-stream video (IMA), native through the rendering API, AdMob and
 * MAX native.
 */
object Catalog {
    private const val GAM = "/21808260008/"
    private val BANNER = setOf(AdUnitFormat.BANNER)
    private val VIDEO = setOf(AdUnitFormat.VIDEO)

    val examples: List<Example> = listOf(
        // GAM, original API: Prebid sets the keywords, GAM renders the Prebid Universal Creative.
        Example("GAM (Original API) Display Banner 320x50", IntegrationKind.GAM_ORIGINAL, AdFormat.DISPLAY_BANNER,
            "BannerAdUnit + AdManagerAdView") {
            OriginalBanner("${GAM}prebid_demo_app_original_api_banner", "prebid-ita-banner-320-50", listOf(AdSize(320, 50)))
        },
        Example("GAM (Original API) Display Banner 300x250", IntegrationKind.GAM_ORIGINAL, AdFormat.DISPLAY_BANNER,
            "BannerAdUnit + AdManagerAdView") {
            OriginalBanner("${GAM}prebid_demo_app_original_api_banner_300x250_order", "prebid-demo-banner-300-250", listOf(AdSize(300, 250)))
        },
        Example("GAM (Original API) Display Banner Multisize", IntegrationKind.GAM_ORIGINAL, AdFormat.DISPLAY_BANNER,
            "BannerAdUnit with 320x50 and 728x90") {
            OriginalBanner("${GAM}prebid_demo_app_original_api_banner_multisize", "prebid-demo-banner-multisize",
                listOf(AdSize(320, 50), AdSize(728, 90)))
        },
        Example("GAM (Original API) Display Banner 320x50 [Filter Uncached Bids]", IntegrationKind.GAM_ORIGINAL,
            AdFormat.DISPLAY_BANNER, "PrebidMobile.filterOutUncachedBids") {
            OriginalBanner("${GAM}prebid_demo_app_original_api_banner", "prebid-ita-banner-320-50", listOf(AdSize(320, 50)),
                filterUncachedBids = true)
        },
        Example("GAM (Original API) Video Banner 300x250", IntegrationKind.GAM_ORIGINAL, AdFormat.VIDEO_BANNER,
            "BannerAdUnit (video) + AdManagerAdView") {
            OriginalBanner("${GAM}prebid-demo-original-api-video-banner", "prebid-demo-video-outstream-original-api",
                listOf(AdSize(300, 250)), formats = VIDEO)
        },
        Example("GAM (Original API) Multiformat Banner 300x250", IntegrationKind.GAM_ORIGINAL, AdFormat.MULTIFORMAT,
            "PrebidAdUnit with banner and video") {
            OriginalMultiformatBanner("${GAM}prebid-demo-original-banner-multiformat",
                listOf("prebid-demo-banner-300-250", "prebid-demo-video-outstream-original-api"), native = false)
        },
        Example("GAM (Original API) Multiformat (Banner + Video + Native Styles)", IntegrationKind.GAM_ORIGINAL,
            AdFormat.MULTIFORMAT, "PrebidAdUnit with banner, video and native") {
            OriginalMultiformatBanner("${GAM}prebid-demo-multiformat-native-styles",
                listOf("prebid-demo-banner-300-250", "prebid-demo-video-outstream-original-api", "prebid-demo-banner-native-styles"),
                native = true)
        },
        Example("GAM (Original API) Display Interstitial 320x480", IntegrationKind.GAM_ORIGINAL, AdFormat.DISPLAY_INTERSTITIAL,
            "InterstitialAdUnit + AdManagerInterstitialAd") {
            OriginalInterstitial("${GAM}prebid-demo-app-original-api-display-interstitial", "prebid-demo-display-interstitial-320-480", BANNER)
        },
        Example("GAM (Original API) Video Interstitial 320x480", IntegrationKind.GAM_ORIGINAL, AdFormat.VIDEO_INTERSTITIAL,
            "InterstitialAdUnit (video) + AdManagerInterstitialAd") {
            OriginalInterstitial("${GAM}prebid-demo-app-original-api-video-interstitial", "prebid-demo-video-interstitial-320-480-original-api", VIDEO)
        },
        Example("GAM (Original API) Multiformat Interstitial 320x480", IntegrationKind.GAM_ORIGINAL, AdFormat.MULTIFORMAT,
            "PrebidAdUnit, interstitial with banner and video") {
            OriginalMultiformatInterstitial("${GAM}prebid-demo-intestitial-multiformat",
                listOf("prebid-demo-display-interstitial-320-480", "prebid-demo-video-interstitial-320-480-original-api"))
        },
        Example("GAM (Original API) Video Rewarded 320x480", IntegrationKind.GAM_ORIGINAL, AdFormat.VIDEO_REWARDED,
            "RewardedVideoAdUnit + RewardedAd") {
            OriginalRewarded("${GAM}prebid-demo-app-original-api-video-interstitial", "prebid-demo-video-rewarded-320-480-original-api")
        },
        Example("GAM (Original API) Native In-App", IntegrationKind.GAM_ORIGINAL, AdFormat.NATIVE,
            "NativeAdUnit + GAM custom native format, rendered by the app") {
            OriginalNativeInApp("${GAM}apollo_custom_template_native_ad_unit", "prebid-demo-banner-native-styles", "11934135")
        },
        Example("GAM (Original API) Native Styles", IntegrationKind.GAM_ORIGINAL, AdFormat.NATIVE,
            "NativeAdUnit + AdManagerAdView (fluid), rendered by GAM") {
            OriginalNativeStyles("${GAM}prebid-demo-original-native-styles", "prebid-demo-banner-native-styles")
        },

        // GAM as primary ad server, Prebid renders its bid when GAM's line item wins (rendering API).
        Example("GAM Display Banner 320x50", IntegrationKind.GAM, AdFormat.DISPLAY_BANNER, "BannerView + GamBannerEventHandler") {
            RenderingBanner("prebid-demo-banner-320-50", AdSize(320, 50), gamAdUnit = "${GAM}prebid_oxb_320x50_banner")
        },
        Example("GAM Video Banner 300x250", IntegrationKind.GAM, AdFormat.VIDEO_BANNER, "BannerView (video) + GamBannerEventHandler") {
            RenderingBanner("prebid-demo-video-outstream", AdSize(300, 250), VIDEO, gamAdUnit = "${GAM}prebid_oxb_300x250_banner")
        },
        Example("GAM Display Interstitial 320x480", IntegrationKind.GAM, AdFormat.DISPLAY_INTERSTITIAL,
            "InterstitialRenderingAdUnit + GamInterstitialEventHandler") {
            RenderingInterstitial("prebid-demo-display-interstitial-320-480", BANNER, gamAdUnit = "${GAM}prebid_oxb_html_interstitial")
        },
        Example("GAM Video Interstitial 320x480", IntegrationKind.GAM, AdFormat.VIDEO_INTERSTITIAL,
            "InterstitialRenderingAdUnit (video) + GamInterstitialEventHandler") {
            RenderingInterstitial("prebid-demo-video-interstitial-320-480", VIDEO,
                gamAdUnit = "${GAM}prebid-demo-app-original-api-video-interstitial")
        },
        Example("GAM Video Rewarded 320x480", IntegrationKind.GAM, AdFormat.VIDEO_REWARDED, "RewardedAdUnit + GamRewardedEventHandler") {
            RenderingRewarded("prebid-demo-video-rewarded-endcard-time-close-button",
                gamAdUnit = "${GAM}prebid-demo-app-original-api-video-interstitial")
        },

        // In-App: Prebid renders, no ad server.
        Example("In-App Display Banner 320x50", IntegrationKind.IN_APP, AdFormat.DISPLAY_BANNER, "BannerView") {
            RenderingBanner("prebid-demo-banner-320-50", AdSize(320, 50))
        },
        Example("In-App Display Banner MRAID Expand", IntegrationKind.IN_APP, AdFormat.DISPLAY_BANNER, "MRAID 2.0 expand creative") {
            RenderingBanner("prebid-demo-mraid-expand-1-part", AdSize(320, 50))
        },
        Example("In-App Display Banner MRAID Resize", IntegrationKind.IN_APP, AdFormat.DISPLAY_BANNER, "MRAID 2.0 resize creative") {
            RenderingBanner("prebid-demo-mraid-resize", AdSize(320, 50))
        },
        Example("In-App Display Banner MRAID Resize With Errors", IntegrationKind.IN_APP, AdFormat.DISPLAY_BANNER,
            "MRAID resize calls that must fail") {
            RenderingBanner("prebid-demo-mraid-resize-with-errors", AdSize(320, 50))
        },
        Example("In-App Display Banner Plugin Renderer 320x50", IntegrationKind.IN_APP, AdFormat.DISPLAY_BANNER,
            "A plugin renderer (SampleRenderer) draws the bid") {
            RenderingBanner("prebid-demo-display-banner-320-50-custom-ad-view-renderer", AdSize(320, 50), pluginRenderer = true)
        },
        Example("In-App Display Banner Extended ID Provider 320x50", IntegrationKind.IN_APP, AdFormat.DISPLAY_BANNER,
            "An ExtendedIdProvider adds its EIDs to the request") {
            RenderingBanner("prebid-demo-banner-320-50", AdSize(320, 50), extendedIds = true)
        },
        Example("In-App Video Banner 300x250", IntegrationKind.IN_APP, AdFormat.VIDEO_BANNER, "BannerView (video, outstream)") {
            RenderingBanner("prebid-demo-video-outstream", AdSize(300, 250), VIDEO)
        },
        Example("In-App Display Interstitial 320x480", IntegrationKind.IN_APP, AdFormat.DISPLAY_INTERSTITIAL, "InterstitialRenderingAdUnit") {
            RenderingInterstitial("prebid-demo-display-interstitial-320-480", BANNER)
        },
        Example("In-App Video Interstitial 320x480", IntegrationKind.IN_APP, AdFormat.VIDEO_INTERSTITIAL, "InterstitialRenderingAdUnit (video)") {
            RenderingInterstitial("prebid-demo-video-interstitial-320-480", VIDEO)
        },
        Example("In-App Video Interstitial With End Card 320x480", IntegrationKind.IN_APP, AdFormat.VIDEO_INTERSTITIAL,
            "VAST with a companion end card") {
            RenderingInterstitial("prebid-demo-video-interstitial-320-480-with-end-card", VIDEO)
        },
        Example("In-App Video Interstitial Vertical", IntegrationKind.IN_APP, AdFormat.VIDEO_INTERSTITIAL, "Portrait video") {
            RenderingInterstitial("prebid-demo-video-interstitial-vertical", VIDEO)
        },
        Example("In-App Video Interstitial Landscape", IntegrationKind.IN_APP, AdFormat.VIDEO_INTERSTITIAL, "Landscape video with end card") {
            RenderingInterstitial("prebid-demo-video-interstitial-landscape-with-end-card", VIDEO)
        },
        Example("In-App Display Rewarded 320x480", IntegrationKind.IN_APP, AdFormat.DISPLAY_REWARDED, "RewardedAdUnit, HTML creative") {
            RenderingRewarded("prebid-demo-banner-rewarded-time")
        },
        Example("In-App Video Rewarded 320x480", IntegrationKind.IN_APP, AdFormat.VIDEO_REWARDED, "RewardedAdUnit, video with end card") {
            RenderingRewarded("prebid-demo-video-rewarded-endcard-time-close-button")
        },
        Example("In-App Native", IntegrationKind.IN_APP, AdFormat.NATIVE, "NativeAdUnit + PrebidNativeAd, rendered by the app") {
            InAppNative("prebid-demo-banner-native-styles")
        },

        // AdMob mediation: the Prebid adapters render the bid when AdMob's waterfall picks it.
        Example("AdMob Display Banner 320x50", IntegrationKind.ADMOB, AdFormat.DISPLAY_BANNER, "MediationBannerAdUnit + PrebidBannerAdapter") {
            AdMobBanner("ca-app-pub-1875909575462531/3793078260", "prebid-demo-banner-320-50", AdSize(320, 50))
        },
        Example("AdMob Display Interstitial 320x480", IntegrationKind.ADMOB, AdFormat.DISPLAY_INTERSTITIAL,
            "MediationInterstitialAdUnit + PrebidInterstitialAdapter") {
            AdMobInterstitial("ca-app-pub-1875909575462531/6393291067", "prebid-demo-display-interstitial-320-480", BANNER)
        },
        Example("AdMob Video Interstitial 320x480", IntegrationKind.ADMOB, AdFormat.VIDEO_INTERSTITIAL,
            "MediationInterstitialAdUnit (video) + PrebidInterstitialAdapter") {
            AdMobInterstitial("ca-app-pub-1875909575462531/6393291067", "prebid-demo-video-interstitial-320-480", VIDEO)
        },
        Example("AdMob Video Rewarded 320x480", IntegrationKind.ADMOB, AdFormat.VIDEO_REWARDED, "MediationRewardedAdUnit + PrebidRewardedAdapter") {
            AdMobRewarded("ca-app-pub-1875909575462531/1908212572", "prebid-demo-video-rewarded-endcard-time-close-button")
        },

        // AppLovin MAX mediation.
        Example("MAX Display Banner 320x50", IntegrationKind.MAX, AdFormat.DISPLAY_BANNER, "MediationBannerAdUnit + PrebidMaxMediationAdapter") {
            MaxBanner("3d8a0bcbb6d571d5", "prebid-demo-banner-320-50", AdSize(320, 50))
        },
        Example("MAX Display Banner 300x250", IntegrationKind.MAX, AdFormat.DISPLAY_BANNER, "MREC") {
            MaxBanner("550e6c2fe979a641", "prebid-demo-banner-300-250", AdSize(300, 250))
        },
        Example("MAX Display Interstitial 320x480", IntegrationKind.MAX, AdFormat.DISPLAY_INTERSTITIAL, "MediationInterstitialAdUnit") {
            MaxInterstitial("393697e649678807", "prebid-demo-display-interstitial-320-480")
        },
        Example("MAX Video Rewarded 320x480", IntegrationKind.MAX, AdFormat.VIDEO_REWARDED, "MediationRewardedAdUnit") {
            MaxRewarded("897f2fc59d617715", "prebid-demo-video-rewarded-endcard-time-close-button")
        },
    )
}
