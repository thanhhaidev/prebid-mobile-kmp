package org.prebid.golden

import android.app.Activity
import android.os.Bundle
import android.util.Log
import org.prebid.mobile.AdSize
import org.prebid.mobile.BannerAdUnit
import org.prebid.mobile.BannerParameters
import org.prebid.mobile.EidsPlacement
import org.prebid.mobile.ExternalUserId
import org.prebid.mobile.InStreamVideoAdUnit
import org.prebid.mobile.InterstitialAdUnit
import org.prebid.mobile.NativeAdUnit
import org.prebid.mobile.NativeDataAsset
import org.prebid.mobile.NativeEventTracker
import org.prebid.mobile.NativeImageAsset
import org.prebid.mobile.NativeParameters
import org.prebid.mobile.NativeTitleAsset
import org.prebid.mobile.PrebidMobile
import org.prebid.mobile.RewardedVideoAdUnit
import org.prebid.mobile.Signals
import org.prebid.mobile.TargetingParams
import org.prebid.mobile.VideoParameters
import org.prebid.mobile.api.data.AdUnitFormat
import org.prebid.mobile.api.original.PrebidRequest
import org.prebid.mobile.api.rendering.BannerView
import org.prebid.mobile.api.rendering.RewardedAdUnit
import org.prebid.mobile.configuration.AdUnitConfiguration
import org.prebid.mobile.rendering.networking.modelcontrollers.BidRequester
import org.prebid.mobile.rendering.networking.modelcontrollers.Requester
import org.prebid.mobile.rendering.networking.parameters.AdRequestInput
import org.prebid.mobile.rendering.networking.urlBuilder.URLComponents
import org.prebid.mobile.rendering.sdk.ManagersResolver
import org.prebid.mobile.rendering.sdk.PrebidContextHolder
import java.io.File
import java.util.EnumSet
import org.prebid.mobile.api.rendering.InterstitialAdUnit as RenderingInterstitialAdUnit

/**
 * Builds the bid request of each scenario with prebid-mobile-android, through the path the SDK sends
 * (`BidRequester` → `URLBuilder` → the request body), and writes it to `files/golden/<scenario>.json`.
 *
 * Keep the scenarios in step with prebid-mobile-kmp's `GoldenRequestTest`: the same settings, in the same order.
 */
class GoldenActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // As an app does: initializing registers the SDK's own renderer, which the rendering requests list.
        PrebidMobile.setDisableStatusCheck(true)
        PrebidMobile.initializeSdk(applicationContext, HOST) { status ->
            Log.i(TAG, "initialized: $status")
            record()
        }
    }

    private fun record() {
        PrebidContextHolder.setContext(applicationContext)
        ManagersResolver.getInstance().prepare(applicationContext)
        val out = File(filesDir, "golden").apply { deleteRecursively(); mkdirs() }
        for ((name, scenario) in scenarios()) {
            reset()
            val json = try {
                requestBody(scenario())
            } catch (e: Throwable) {
                Log.e(TAG, "$name failed", e)
                continue
            }
            File(out, "$name.json").writeText(json)
            Log.i(TAG, "$name: ${json.length} chars")
        }
        Log.i(TAG, "DONE")
    }

    private fun requestBody(config: AdUnitConfiguration): String {
        val requester = BidRequester(config, AdRequestInput(), null)
        val build = Requester::class.java.getDeclaredMethod("buildUrlComponent").apply { isAccessible = true }
        return (build.invoke(requester) as URLComponents).queryArgString
    }

    private fun reset() {
        PrebidMobile.setPrebidServerAccountId(ACCOUNT)
        PrebidMobile.setStoredAuctionResponse(null)
        PrebidMobile.clearStoredBidResponses()
        PrebidMobile.setPbsDebug(false)
        PrebidMobile.setIncludeWinnersFlag(false)
        PrebidMobile.setIncludeBidderKeysFlag(false)
        PrebidMobile.setShareGeoLocation(false)
        PrebidMobile.assignNativeAssetID(false)
        PrebidMobile.setEidsPlacement(EidsPlacement.OPEN_RTB_2_6)
        TargetingParams.setSubjectToGDPR(null)
        TargetingParams.setGDPRConsentString(null)
        TargetingParams.setSubjectToCOPPA(null)
        TargetingParams.clearUserKeywords()
        TargetingParams.clearExtData()
        TargetingParams.clearAccessControlList()
        TargetingParams.clearExternalUserIds()
        TargetingParams.setPublisherName(null)
        TargetingParams.setUserExt(null)
        TargetingParams.setGlobalOrtbConfig(null)
        TargetingParams.setSendSharedId(false)
    }

    private fun scenarios(): List<Pair<String, () -> AdUnitConfiguration>> = listOf(
        "banner" to {
            BannerAdUnit("cfg-banner", 320, 50).apply {
                addAdditionalSize(300, 250)
                bannerParameters = BannerParameters().apply { api = listOf(Signals.Api.MRAID_3, Signals.Api.OMID_1) }
            }.configuration
        },
        "interstitial" to { InterstitialAdUnit("cfg-interstitial", 50, 70).configuration },
        "interstitial_multiformat" to {
            InterstitialAdUnit("cfg-interstitial-mf", EnumSet.of(AdUnitFormat.BANNER, AdUnitFormat.VIDEO)).configuration
        },
        "video_instream" to {
            InStreamVideoAdUnit("cfg-video", 640, 480).apply {
                videoParameters = VideoParameters(listOf("video/mp4", "video/webm")).apply {
                    protocols = listOf(Signals.Protocols.VAST_2_0, Signals.Protocols.VAST_3_0, Signals.Protocols(11))
                    playbackMethod = listOf(Signals.PlaybackMethod.AutoPlaySoundOff)
                    api = listOf(Signals.Api.VPAID_2, Signals.Api.OMID_1)
                    placement = Signals.Placement.InStream
                    plcmt = Signals.Plcmt.InStream
                    startDelay = Signals.StartDelay.PreRoll
                    minDuration = 5
                    maxDuration = 30
                    minBitrate = 300
                    maxBitrate = 1500
                    linearity = 1
                    battr = listOf(Signals.CreativeAttribute.AudioAd_Autoplay)
                }
            }.configuration
        },
        "rewarded_video" to { RewardedVideoAdUnit("cfg-rewarded").configuration },
        "native" to {
            NativeAdUnit("cfg-native").apply {
                setContextType(NativeAdUnit.CONTEXT_TYPE.SOCIAL_CENTRIC)
                setContextSubType(NativeAdUnit.CONTEXTSUBTYPE.GENERAL_SOCIAL)
                setPlacementType(NativeAdUnit.PLACEMENTTYPE.CONTENT_FEED)
                setPlacementCount(1)
                setSeq(0)
                setAUrlSupport(true)
                setDUrlSupport(true)
                setPrivacy(true)
                addAsset(NativeTitleAsset().apply { setLength(90); isRequired = true })
                addAsset(NativeImageAsset(20, 20, 20, 20).apply { imageType = NativeImageAsset.IMAGE_TYPE.ICON; isRequired = true })
                addAsset(NativeImageAsset(200, 200, 200, 200).apply { imageType = NativeImageAsset.IMAGE_TYPE.MAIN; isRequired = true })
                addAsset(NativeDataAsset().apply { dataType = NativeDataAsset.DATA_TYPE.SPONSORED; isRequired = true })
                addAsset(NativeDataAsset().apply { dataType = NativeDataAsset.DATA_TYPE.DESC; len = 140 })
                addEventTracker(
                    NativeEventTracker(
                        NativeEventTracker.EVENT_TYPE.IMPRESSION,
                        arrayListOf(NativeEventTracker.EVENT_TRACKING_METHOD.IMAGE, NativeEventTracker.EVENT_TRACKING_METHOD.JS),
                    )
                )
            }.configuration
        },
        "multiformat" to {
            val request = PrebidRequest().apply {
                setBannerParameters(BannerParameters().apply { adSizes = setOf(AdSize(320, 50)) })
                setVideoParameters(VideoParameters(listOf("video/mp4")).apply { adSize = AdSize(320, 480) })
                setNativeParameters(NativeParameters(listOf(NativeTitleAsset().apply { setLength(90); isRequired = true })))
                setGpid("/1/multiformat")
            }
            val facade = Class.forName("org.prebid.mobile.api.original.MultiformatAdUnitFacade")
                .getDeclaredConstructor(String::class.java, PrebidRequest::class.java)
                .apply { isAccessible = true }
                .newInstance("cfg-multiformat", request)
            (facade as org.prebid.mobile.AdUnit).configuration
        },
        "targeting" to {
            TargetingParams.setSubjectToGDPR(true)
            TargetingParams.setGDPRConsentString("CONSENT-STRING")
            TargetingParams.setSubjectToCOPPA(true)
            TargetingParams.addUserKeyword("news")
            TargetingParams.addUserKeyword("sports")
            TargetingParams.addExtData("section", "home")
            TargetingParams.addBidderToAccessControlList("appnexus")
            TargetingParams.setPublisherName("Golden Publisher")
            TargetingParams.setGlobalOrtbConfig(GLOBAL_ORTB)
            BannerAdUnit("cfg-targeting", 300, 250).apply {
                gpid = "/1/golden"
                pbAdSlot = "golden-slot"
                impOrtbConfig = IMP_ORTB
            }.configuration
        },
        "user_ids" to {
            TargetingParams.setExternalUserIds(
                listOf(
                    ExternalUserId("adserver.org", listOf(ExternalUserId.UniqueId("tdid-1", 1))),
                    ExternalUserId("liveramp.com", listOf(ExternalUserId.UniqueId("ramp-1", 3))),
                )
            )
            PrebidMobile.setEidsPlacement(EidsPlacement.COMPATIBLE)
            BannerAdUnit("cfg-user-ids", 320, 50).configuration
        },
        "server_settings" to {
            PrebidMobile.setStoredAuctionResponse("stored-response-1")
            PrebidMobile.addStoredBidResponse("appnexus", "bid-response-1")
            PrebidMobile.setPbsDebug(true)
            PrebidMobile.setIncludeWinnersFlag(true)
            PrebidMobile.setIncludeBidderKeysFlag(true)
            BannerAdUnit("cfg-server", 320, 50).configuration
        },
        "rendering_banner" to { bannerConfig(BannerView(this, "cfg-rendering-banner", AdSize(320, 50))) },
        "rendering_interstitial" to { interstitialConfig(RenderingInterstitialAdUnit(this, "cfg-rendering-interstitial")) },
        "rendering_rewarded" to { interstitialConfig(RewardedAdUnit(this, "cfg-rendering-rewarded")) },
    )

    private fun bannerConfig(view: BannerView): AdUnitConfiguration =
        BannerView::class.java.getDeclaredField("adUnitConfig").apply { isAccessible = true }.get(view) as AdUnitConfiguration

    private fun interstitialConfig(adUnit: Any): AdUnitConfiguration =
        Class.forName("org.prebid.mobile.api.rendering.BaseInterstitialAdUnit").getDeclaredField("config")
            .apply { isAccessible = true }.get(adUnit) as AdUnitConfiguration

    companion object {
        private const val TAG = "Golden"
        private const val ACCOUNT = "golden-account"
        private const val HOST = "https://pbs.example.com/openrtb2/auction"
        private const val GLOBAL_ORTB = """{"app":{"content":{"id":"content-1","title":"Episode","episode":3,"data":[{"id":"d1","name":"pub","segment":[{"id":"s1"}]}]}},"user":{"data":[{"id":"ud","name":"provider","segment":[{"id":"seg"}]}]},"source":{"schain":{"complete":1,"ver":"1.0","nodes":[{"asi":"example.com","sid":"1","hp":1}]}},"regs":{"ext":{"dsa":{"dsarequired":1}}}}"""
        private const val IMP_ORTB = """{"bidfloor":0.5,"ext":{"data":{"section":"sports"}}}"""
    }
}
