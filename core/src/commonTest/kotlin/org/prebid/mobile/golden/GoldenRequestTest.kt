package org.prebid.mobile.golden

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.prebid.mobile.AdSize
import org.prebid.mobile.internal.AdUnitConfig
import org.prebid.mobile.AdUnitFormat
import org.prebid.mobile.BannerAdUnit
import org.prebid.mobile.BannerController
import org.prebid.mobile.BannerParameters
import org.prebid.mobile.BannerUi
import org.prebid.mobile.EidsPlacement
import org.prebid.mobile.ExternalUserId
import org.prebid.mobile.FakePlatform
import org.prebid.mobile.InStreamVideoAdUnit
import org.prebid.mobile.InterstitialAdUnit
import org.prebid.mobile.InterstitialController
import org.prebid.mobile.InterstitialUi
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
import org.prebid.mobile.api.original.MultiformatAdUnit
import org.prebid.mobile.api.original.PrebidRequest
import org.prebid.mobile.internal.BidRequestBuilder
import org.prebid.mobile.internal.PrebidJson
import org.prebid.mobile.internal.RequestEnvironment
import org.prebid.mobile.internal.platformIsIos
import org.prebid.mobile.setUpSdk
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

/**
 * Each scenario's bid request against the one the native SDK of the platform the test runs on sends for it: on the
 * JVM prebid-mobile-android's (NativeAndroidRequests.kt, recorded by scripts/update_golden_requests.sh from
 * benchmarks/golden/native-android), on iOS prebid-mobile-ios's (NativeIosRequests.kt,
 * scripts/update_golden_requests_ios.sh, benchmarks/golden/native-ios). The scenarios here and in those apps set the
 * same things in the same order.
 *
 * Compared: everything but what the device and the app decide (`device`, `app.bundle`, `app.name`, `app.ver`) and
 * the random ids (`id`, `imp.id`, `source.tid`), which [ignored] lists. A difference KMP keeps on purpose is in
 * `androidDifferences` or `iosDifferences`, with its reason.
 */
class GoldenRequestTest {
    private lateinit var platform: FakePlatform

    @BeforeTest
    fun setUp() {
        platform = setUpSdk()
        PrebidMobile.prebidServerAccountId = "golden-account"
        PrebidMobile.eidsPlacement = EidsPlacement.OPEN_RTB_2_6
    }

    @Test
    fun everyScenarioHasANativeRequest() {
        assertEquals(nativeAndroidRequests.keys.sorted(), scenarios.keys.sorted())
        assertEquals(nativeIosRequests.keys.sorted(), scenarios.keys.sorted())
    }

    @Test fun banner() = check("banner")
    @Test fun interstitial() = check("interstitial")
    @Test fun interstitialMultiformat() = check("interstitial_multiformat")
    @Test fun videoInstream() = check("video_instream")
    @Test fun rewardedVideo() = check("rewarded_video")
    @Test fun native() = check("native")
    @Test fun multiformat() = check("multiformat")
    @Test fun targeting() = check("targeting")
    @Test fun userIds() = check("user_ids")
    @Test fun serverSettings() = check("server_settings")
    @Test fun renderingBanner() = check("rendering_banner")
    @Test fun renderingInterstitial() = check("rendering_interstitial")
    @Test fun renderingRewarded() = check("rendering_rewarded")

    private val scenarios: Map<String, () -> AdUnitConfig> = mapOf(
        "banner" to {
            BannerAdUnit("cfg-banner", 320, 50).apply {
                addAdditionalSize(300, 250)
                bannerParameters = BannerParameters().apply { api = listOf(Signals.Api.MRAID_3, Signals.Api.OMID_1) }
            }.config
        },
        "interstitial" to { InterstitialAdUnit("cfg-interstitial", 50, 70).config },
        "interstitial_multiformat" to {
            InterstitialAdUnit("cfg-interstitial-mf", setOf(AdUnitFormat.BANNER, AdUnitFormat.VIDEO)).config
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
            }.config
        },
        "rewarded_video" to { RewardedVideoAdUnit("cfg-rewarded").config },
        "native" to {
            NativeAdUnit("cfg-native").apply {
                setContextType(NativeParameters.ContextType.SOCIAL_CENTRIC)
                setContextSubType(NativeParameters.ContextSubtype.GENERAL_SOCIAL)
                setPlacementType(NativeParameters.PlacementType.CONTENT_FEED)
                setPlacementCount(1)
                setSeq(0)
                setAUrlSupport(true)
                setDUrlSupport(true)
                setPrivacy(true)
                addAsset(NativeTitleAsset().apply { length = 90; isRequired = true })
                addAsset(NativeImageAsset(20, 20, 20, 20).apply { imageType = NativeImageAsset.ImageType.ICON; isRequired = true })
                addAsset(NativeImageAsset(200, 200, 200, 200).apply { imageType = NativeImageAsset.ImageType.MAIN; isRequired = true })
                addAsset(NativeDataAsset().apply { dataType = NativeDataAsset.DataType.SPONSORED; isRequired = true })
                addAsset(NativeDataAsset().apply { dataType = NativeDataAsset.DataType.DESC; len = 140 })
                addEventTracker(
                    NativeEventTracker(
                        NativeEventTracker.EventType.IMPRESSION,
                        listOf(NativeEventTracker.TrackingMethod.IMAGE, NativeEventTracker.TrackingMethod.JS),
                    )
                )
            }.config
        },
        "multiformat" to {
            val request = PrebidRequest().apply {
                bannerParameters = BannerParameters().apply { adSizes = setOf(AdSize(320, 50)) }
                videoParameters = VideoParameters(listOf("video/mp4")).apply { adSize = AdSize(320, 480) }
                nativeParameters = NativeParameters(listOf(NativeTitleAsset().apply { length = 90; isRequired = true }))
                gpid = "/1/multiformat"
            }
            MultiformatAdUnit("cfg-multiformat", request).config
        },
        "targeting" to {
            TargetingParams.subjectToGDPR = true
            TargetingParams.gdprConsentString = "CONSENT-STRING"
            TargetingParams.subjectToCOPPA = true
            TargetingParams.addUserKeyword("news")
            TargetingParams.addUserKeyword("sports")
            TargetingParams.addExtData("section", "home")
            TargetingParams.addBidderToAccessControlList("appnexus")
            TargetingParams.publisherName = "Golden Publisher"
            TargetingParams.globalOrtbConfig = GLOBAL_ORTB
            BannerAdUnit("cfg-targeting", 300, 250).apply {
                gpid = "/1/golden"
                pbAdSlot = "golden-slot"
                impOrtbConfig = IMP_ORTB
            }.config
        },
        "user_ids" to {
            TargetingParams.externalUserIds = listOf(
                ExternalUserId("adserver.org", listOf(ExternalUserId.UniqueId("tdid-1", 1))),
                ExternalUserId("liveramp.com", listOf(ExternalUserId.UniqueId("ramp-1", 3))),
            )
            PrebidMobile.eidsPlacement = EidsPlacement.COMPATIBLE
            BannerAdUnit("cfg-user-ids", 320, 50).config
        },
        "server_settings" to {
            PrebidMobile.storedAuctionResponse = "stored-response-1"
            PrebidMobile.addStoredBidResponse("appnexus", "bid-response-1")
            PrebidMobile.pbsDebug = true
            PrebidMobile.includeWinners = true
            PrebidMobile.includeBidderKeys = true
            BannerAdUnit("cfg-server", 320, 50).config
        },
        "rendering_banner" to { BannerController("cfg-rendering-banner", AdSize(320, 50), UnusedBannerUi).config },
        "rendering_interstitial" to {
            InterstitialController(
                "cfg-rendering-interstitial", UnusedInterstitialUi, setOf(AdUnitFormat.BANNER, AdUnitFormat.VIDEO), rewarded = false,
            ).config
        },
        "rendering_rewarded" to {
            InterstitialController(
                "cfg-rendering-rewarded", UnusedInterstitialUi, setOf(AdUnitFormat.BANNER, AdUnitFormat.VIDEO), rewarded = true,
            ).config
        },
    )

    private fun check(name: String) = runTest {
        val config = scenarios.getValue(name)()
        val kmp = normalize(BidRequestBuilder.build(config, RequestEnvironment.collect(platform), requestId = "req-1"))
        val native = normalize(PrebidJson.parseToJsonElement(nativeSdk.requests.getValue(name)))
        val differences = diff("", native, kmp).filter { (path, _) ->
            nativeSdk.differences.none { path.matches(it.path) && (it.scenarios == null || name in it.scenarios) }
        }
        if (differences.isNotEmpty()) {
            fail("$name: the request differs from ${nativeSdk.name}'s\n" +
                differences.joinToString("\n") { (path, text) -> "  $path: $text" })
        }
    }

    /**
     * Without [ignored] paths and empty objects (Android sends `"user": {}`, which says nothing), and with
     * `imp.native.request`, a JSON string, read as JSON so its fields compare one by one. Comma-separated
     * `keywords` compare as sets: iOS keeps them in a `Set`, so their order changes from run to run.
     */
    private fun normalize(element: JsonElement, path: String = ""): JsonElement? = when {
        ignored.any { path.matches(it) } -> null
        element is JsonObject ->
            JsonObject(element.mapNotNull { (k, v) -> normalize(v, "$path.$k")?.let { k to it } }.toMap()).takeIf { it.isNotEmpty() }
        element is JsonArray -> JsonArray(element.mapIndexedNotNull { i, v -> normalize(v, "$path[$i]") })
        element is JsonPrimitive && element.isString && path.matches(Regex("""\.imp\[\d+]\.native\.request""")) ->
            normalize(PrebidJson.parseToJsonElement(element.content), path)
        element is JsonPrimitive && element.isString && path.endsWith(".keywords") ->
            JsonPrimitive(element.content.split(",").sorted().joinToString(","))
        else -> element
    }

    /** `path` to "native …, KMP …" for each value that differs; a missing key reads as `absent`. */
    private fun diff(path: String, native: JsonElement?, kmp: JsonElement?): List<Pair<String, String>> = when {
        native is JsonObject && kmp is JsonObject ->
            (native.keys + kmp.keys).sorted().flatMap { diff("$path.$it", native[it], kmp[it]) }
        native is JsonArray && kmp is JsonArray && native.size == kmp.size ->
            native.indices.flatMap { diff("$path[$it]", native[it], kmp[it]) }
        same(native, kmp) -> emptyList()
        else -> listOf(path to "native ${native ?: "absent"}, KMP ${kmp ?: "absent"}")
    }

    /** Numbers compare by value: Android writes 2.0 where Kotlin writes 2. */
    private fun same(a: JsonElement?, b: JsonElement?): Boolean {
        if (a == b) return true
        if (a !is JsonPrimitive || b !is JsonPrimitive || a.isString || b.isString) return false
        val x = a.content.toDoubleOrNull()
        return x != null && x == b.content.toDoubleOrNull()
    }

    private companion object {
        const val GLOBAL_ORTB = """{"app":{"content":{"id":"content-1","title":"Episode","episode":3,"data":[{"id":"d1","name":"pub","segment":[{"id":"s1"}]}]}},"user":{"data":[{"id":"ud","name":"provider","segment":[{"id":"seg"}]}]},"source":{"schain":{"complete":1,"ver":"1.0","nodes":[{"asi":"example.com","sid":"1","hp":1}]}},"regs":{"ext":{"dsa":{"dsarequired":1}}}}"""
        const val IMP_ORTB = """{"bidfloor":0.5,"ext":{"data":{"section":"sports"}}}"""

        /** Set by the device and the app, or random. */
        val ignored = listOf(
            Regex("""\.device"""),
            Regex("""\.app\.(bundle|name|ver)"""),
            Regex("""\.id"""),
            Regex("""\.imp\[\d+]\.id"""),
            Regex("""\.source\.tid"""),
        )

        /** A path where KMP's request differs from the native SDK's on purpose, in [scenarios] or in all of them. */
        class Expected(val path: Regex, val reason: String, val scenarios: Set<String>? = null)

        val androidDifferences = listOf(
            Expected(
                Regex("""\.app\.ext\.prebid\.kmp(\..+)?"""),
                "app.ext.prebid.kmp.version names Prebid Mobile KMP and its own version; source and version stay the native ones",
            ),
            Expected(
                Regex("""\.imp\[\d+]\.native\.request\.(plcmtcnt|aurlsupport|durlsupport)"""),
                "Android leaves out these fields even when set; iOS sends them, and so does KMP",
            ),
            Expected(
                Regex("""\.imp\[\d+]\.video\.plcmt"""),
                "3 (interstitial) for full-screen video in the original API too, as iOS; Android sends it only in the rendering API",
                setOf("interstitial_multiformat", "rewarded_video"),
            ),
        )

        val iosDifferences = listOf(
            Expected(
                Regex("""\.app\.ext\.prebid\.kmp(\..+)?"""),
                "app.ext.prebid.kmp.version names Prebid Mobile KMP and its own version; source and version stay the native ones",
            ),
            Expected(
                Regex("""\.imp\[\d+]\.ext\.prebid\.storedbidresponse"""),
                "Prebid Server reads stored bid responses from the impression; iOS sends them only at the request " +
                    "level. KMP sends both, as Android",
            ),
            Expected(
                Regex("""\.imp\[\d+]\.native\.request\.ver"""),
                "1.2 in the native request too, as Android; iOS sends it only beside it",
            ),
            Expected(
                Regex("""\.imp\[\d+]\.(rwdd|ext\.prebid\.is_rewarded_inventory|banner)|\.ext\.prebid\.targeting"""),
                "RewardedVideoAdUnit: rewarded, banner or video, as Android. iOS asks for an interstitial video",
                setOf("rewarded_video"),
            ),
            Expected(
                Regex("""\.imp\[\d+]\.banner\.format"""),
                "The banner's own sizes, as Android; iOS adds the video size to them",
                setOf("multiformat"),
            ),
            Expected(
                Regex("""\.imp\[\d+]\.native\.request\.(plcmtcnt|aurlsupport|durlsupport|privacy)"""),
                "Not set: KMP, as Android, leaves out what iOS sends as the OpenRTB default (1, 0, 0, 0)",
                setOf("multiformat"),
            ),
            Expected(
                Regex("""\.ext\.prebid\.targeting"""),
                "Rendering API: KMP reads the format from the bid, as Android, and doesn't ask for hb_format",
                setOf("rendering_interstitial", "rendering_rewarded"),
            ),
            Expected(
                Regex("""\.imp\[\d+]\.video\.linearity"""),
                "Rendering API: linear (1), the only video the SDK plays, as Android; iOS leaves it out",
                setOf("rendering_interstitial", "rendering_rewarded"),
            ),
        )

        class NativeSdk(val name: String, val requests: Map<String, String>, val differences: List<Expected>)

        val nativeSdk = if (platformIsIos) NativeSdk("prebid-mobile-ios", nativeIosRequests, iosDifferences)
            else NativeSdk("prebid-mobile-android", nativeAndroidRequests, androidDifferences)
    }

    private object UnusedBannerUi : BannerUi {
        override val container: Any get() = error("unused")
        override fun createSurface(session: org.prebid.mobile.internal.rendering.DisplaySession) = error("unused")
        override fun show(surface: org.prebid.mobile.internal.rendering.CreativeSurface) = error("unused")
        override fun createPlayer(url: String) = error("unused")
        override fun showVideo(player: org.prebid.mobile.internal.video.VideoPlayer, muted: Boolean, host: org.prebid.mobile.InlineVideoHost) = error("unused")
        override fun setMuted(muted: Boolean) = error("unused")
        override fun showPluginView(view: org.prebid.mobile.PlatformView) = error("unused")
    }

    private object UnusedInterstitialUi : InterstitialUi {
        override val context: org.prebid.mobile.PlatformContext? get() = null
        override fun createPlayer(url: String) = error("unused")
        override fun present(presenter: Any?, host: org.prebid.mobile.internal.rendering.FullScreenHost) = error("unused")
    }
}
