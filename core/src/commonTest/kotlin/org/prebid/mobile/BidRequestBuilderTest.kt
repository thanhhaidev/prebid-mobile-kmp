package org.prebid.mobile

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.prebid.mobile.internal.BidRequestBuilder
import org.prebid.mobile.internal.PrebidJson
import org.prebid.mobile.internal.RequestEnvironment
import org.prebid.mobile.internal.platformIsIos
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BidRequestBuilderTest {
    private lateinit var platform: FakePlatform

    @BeforeTest
    fun setUp() {
        platform = setUpSdk()
    }

    private suspend fun build(adUnit: AdUnit): JsonObject {
        return BidRequestBuilder.build(adUnit.config, RequestEnvironment.collect(platform), requestId = "req-1")
    }

    private fun JsonObject.path(vararg keys: String): Any? {
        var current: Any? = this
        for (key in keys) {
            current = when (current) {
                is JsonObject -> current[key]
                is JsonArray -> current[key.toInt()]
                else -> return null
            }
        }
        return (current as? JsonPrimitive)?.content ?: current
    }

    @Test
    fun bannerRequestHasImpAppDeviceAndPrebidExt() = runTest {
        val adUnit = BannerAdUnit("config-1", 320, 50).apply {
            addAdditionalSize(300, 250)
            gpid = "/1234/home"
            pbAdSlot = "home-slot"
        }
        val request = build(adUnit)

        assertEquals("req-1", request.path("id"))
        assertEquals("config-1", request.path("imp", "0", "ext", "prebid", "storedrequest", "id"))
        assertEquals("/1234/home", request.path("imp", "0", "ext", "gpid"))
        assertEquals("home-slot", request.path("imp", "0", "ext", "data", "pbadslot"))
        assertEquals("0", request.path("imp", "0", "instl"))
        assertEquals("1", request.path("imp", "0", "secure"))
        val formats = request["imp"]!!.jsonArray[0].jsonObject["banner"]!!.jsonObject["format"]!!.jsonArray
        assertEquals(listOf(320 to 50, 300 to 250), formats.map { it.jsonObject["w"]!!.jsonPrimitive.int to it.jsonObject["h"]!!.jsonPrimitive.int })
        assertNull(request.path("imp", "0", "video"))

        assertEquals("account-1", request.path("app", "publisher", "id"))
        assertEquals("com.example.app", request.path("app", "bundle"))
        assertEquals("4.2", request.path("app", "ver"))
        assertEquals("prebid-mobile", request.path("app", "ext", "prebid", "source"))
        assertEquals(PrebidMobile.sdkVersion, request.path("app", "ext", "prebid", "kmp", "version"))

        assertEquals("TestOS", request.path("device", "os"))
        assertEquals("Model-X", request.path("device", "model"))
        assertEquals("1080", request.path("device", "w"))
        assertEquals("4", request.path("device", "devicetype"))
        assertEquals("ifa-123", request.path("device", "ifa"))
        assertEquals("0", request.path("device", "lmt"))

        assertEquals("req-1", request.path("source", "tid"))
        assertEquals("account-1", request.path("ext", "prebid", "storedrequest", "id"))
        assertTrue(request.path("ext", "prebid", "cache", "bids") is JsonObject)
        assertNull(request.path("ext", "prebid", "cache", "vastxml"))
        assertEquals(JsonObject(emptyMap()), request.path("ext", "prebid", "targeting"))
        assertNull(request.path("test"))
    }

    @Test
    fun auctionSettingsAndStoredResponsesAndDebug() = runTest {
        PrebidMobile.auctionSettingsId = "settings-9"
        PrebidMobile.storedAuctionResponse = "stored-auction"
        PrebidMobile.addStoredBidResponse("appnexus", "resp-a")
        PrebidMobile.pbsDebug = true
        PrebidMobile.includeWinners = true
        PrebidMobile.includeBidderKeys = true
        TargetingParams.addBidderToAccessControlList("rubicon")

        val request = build(BannerAdUnit("config-1", 320, 50))

        assertEquals("settings-9", request.path("ext", "prebid", "storedrequest", "id"))
        assertEquals("stored-auction", request.path("ext", "prebid", "storedauctionresponse", "id"))
        assertEquals("stored-auction", request.path("imp", "0", "ext", "prebid", "storedauctionresponse", "id"))
        assertEquals("appnexus", request.path("ext", "prebid", "storedbidresponse", "0", "bidder"))
        assertEquals("1", request.path("test"))
        assertEquals("true", request.path("ext", "prebid", "targeting", "includewinners"))
        assertEquals("true", request.path("ext", "prebid", "targeting", "includebidderkeys"))
        assertEquals("rubicon", request.path("ext", "prebid", "data", "bidders", "0"))
    }

    @Test
    fun videoRequest() = runTest {
        val adUnit = InStreamVideoAdUnit("video-1", 640, 480).apply {
            videoParameters = VideoParameters(listOf("video/mp4")).apply {
                protocols = listOf(Signals.Protocols.VAST_2_0, Signals.Protocols.VAST_3_0)
                playbackMethod = listOf(Signals.PlaybackMethod.AutoPlaySoundOff)
                maxDuration = 30
                skippable = true
            }
        }
        val request = build(adUnit)
        val video = request["imp"]!!.jsonArray[0].jsonObject["video"]!!.jsonObject

        assertEquals("640", video["w"]!!.jsonPrimitive.content)
        assertEquals("1", video["placement"]!!.jsonPrimitive.content)
        assertEquals("[2,3]", video["protocols"].toString())
        assertEquals("[\"video/mp4\"]", video["mimes"].toString())
        assertEquals("1", video["skip"]!!.jsonPrimitive.content)
        assertEquals("[3]", video["delivery"].toString())
        // https video only on iOS, as each native SDK asks.
        assertEquals(if (platformIsIos) "1" else null, request.path("imp", "0", "secure"))
        assertNull(request.path("imp", "0", "banner"))
        assertTrue(request.path("ext", "prebid", "cache", "vastxml") is JsonObject)
    }

    @Test
    fun rewardedAndInterstitial() = runTest {
        val rewarded = build(RewardedVideoAdUnit("rw-1"))
        assertEquals("1", rewarded.path("imp", "0", "rwdd"))
        assertEquals("1", rewarded.path("imp", "0", "instl"))
        assertEquals("1", rewarded.path("imp", "0", "ext", "prebid", "is_rewarded_inventory"))

        val interstitial = build(InterstitialAdUnit("int-1", 50, 70))
        assertEquals("1", interstitial.path("imp", "0", "instl"))
        assertEquals("50", interstitial.path("device", "ext", "prebid", "interstitial", "minwidthperc"))
        assertEquals("70", interstitial.path("device", "ext", "prebid", "interstitial", "minheightperc"))
    }

    @Test
    fun nativeRequestIsSerializedString() = runTest {
        val adUnit = NativeAdUnit("native-1").apply {
            nativeParameters.contextType = NativeParameters.ContextType.SOCIAL_CENTRIC
            nativeParameters.placementType = NativeParameters.PlacementType.CONTENT_FEED
            nativeParameters.addAsset(NativeTitleAsset(90))
            nativeParameters.addAsset(NativeImageAsset(200, 200).apply { imageType = NativeImageAsset.ImageType.MAIN })
            nativeParameters.addAsset(NativeDataAsset(NativeDataAsset.DataType.SPONSORED, required = false))
            nativeParameters.addEventTracker(
                NativeEventTracker(NativeEventTracker.EventType.IMPRESSION, listOf(NativeEventTracker.TrackingMethod.IMAGE)),
            )
        }
        val request = build(adUnit)
        val native = request["imp"]!!.jsonArray[0].jsonObject["native"]!!.jsonObject
        assertEquals("1.2", native["ver"]!!.jsonPrimitive.content)
        val inner = PrebidJson.parseToJsonElement(native["request"]!!.jsonPrimitive.content).jsonObject
        assertEquals(2, inner["context"]!!.jsonPrimitive.int)
        assertEquals(1, inner["plcmttype"]!!.jsonPrimitive.int)
        val assets = inner["assets"]!!.jsonArray
        assertEquals(3, assets.size)
        assertEquals("{\"required\":1,\"title\":{\"len\":90}}", assets[0].toString())
        assertEquals(3, assets[1].jsonObject["img"]!!.jsonObject["type"]!!.jsonPrimitive.int)
        assertEquals(0, assets[2].jsonObject["required"]!!.jsonPrimitive.int)
        assertEquals("[{\"event\":1,\"methods\":[1]}]", inner["eventtrackers"].toString())

        PrebidMobile.shouldAssignNativeAssetID = true
        val withIds = PrebidJson.parseToJsonElement(build(adUnit).path("imp", "0", "native", "request") as String).jsonObject
        assertEquals(listOf(1, 2, 3), withIds["assets"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.int })
    }

    @Test
    fun firstPartyDataAndUserFields() = runTest {
        TargetingParams.addUserKeyword("sports")
        TargetingParams.addUserKeyword("news")
        TargetingParams.addExtData("section", "home")
        TargetingParams.storeUrl = "https://store/app"
        TargetingParams.bundleName = "com.override"
        TargetingParams.setUserLatLng(21.028511, 105.804817)
        TargetingParams.locationDecimalPrecision = 2
        TargetingParams.omidPartnerName = "Partner"

        val request = build(BannerAdUnit("c", 320, 50))

        assertEquals("sports,news", request.path("user", "keywords"))
        assertEquals("home", request.path("app", "ext", "data", "section", "0"))
        assertEquals("https://store/app", request.path("app", "storeurl"))
        assertEquals("com.override", request.path("app", "bundle"))
        assertEquals("21.03", request.path("user", "geo", "lat"))
        assertEquals("105.8", request.path("user", "geo", "lon"))
        assertEquals("Partner", request.path("source", "ext", "omidpn"))
    }

    @Test
    fun consentFromCmpStorageAndOverrides() = runTest {
        platform.storage.values += mapOf(
            "IABTCF_gdprApplies" to 1,
            "IABTCF_TCString" to "tc-string",
            "IABTCF_PurposeConsents" to "0111",
            "IABUSPrivacy_String" to "1YNN",
            "IABGPP_HDR_GppString" to "gpp-string",
            "IABGPP_GppSID" to "2_6",
        )
        TargetingParams.subjectToCOPPA = true

        var request = build(BannerAdUnit("c", 320, 50))
        assertEquals("1", request.path("regs", "ext", "gdpr"))
        assertEquals("tc-string", request.path("user", "ext", "consent"))
        assertEquals("1YNN", request.path("regs", "ext", "us_privacy"))
        assertEquals("1", request.path("regs", "coppa"))
        assertEquals("gpp-string", request.path("regs", "gpp"))
        assertEquals("[2,6]", request.path("regs", "gpp_sid").toString())
        // GDPR applies and purpose 1 is not consented: no device identifiers.
        assertNull(request.path("device", "ifa"))

        TargetingParams.purposeConsents = "1"
        TargetingParams.subjectToGDPR = false
        TargetingParams.gdprConsentString = "override"
        request = build(BannerAdUnit("c", 320, 50))
        assertEquals("0", request.path("regs", "ext", "gdpr"))
        assertEquals("override", request.path("user", "ext", "consent"))
        assertEquals("ifa-123", request.path("device", "ifa"))
    }

    @Test
    fun ortbConfigsMergeButCannotOverridePrivacyFields() = runTest {
        TargetingParams.globalOrtbConfig = """{"bcat": ["IAB25"], "regs": {"coppa": 0, "ext": {"foo": 1}}, "device": {"ifa": "evil", "ext": {"x": 1}}}"""
        val adUnit = BannerAdUnit("c", 320, 50).apply {
            impOrtbConfig = """{"bidfloor": 0.5, "banner": {"format": [{"w": 728, "h": 90}]}}"""
            globalOrtbConfig = """{"bcat": ["IAB26"]}"""
        }
        TargetingParams.subjectToCOPPA = true

        val request = build(adUnit)

        assertEquals("[\"IAB25\",\"IAB26\"]", request["bcat"].toString())
        assertEquals("1", request.path("regs", "coppa"))
        assertEquals("1", request.path("regs", "ext", "foo"))
        assertEquals("ifa-123", request.path("device", "ifa"))
        assertEquals("1", request.path("device", "ext", "x"))
        assertEquals("0.5", request.path("imp", "0", "bidfloor"))
        assertEquals(2, (request.path("imp", "0", "banner", "format") as JsonArray).size)
    }

    @Test
    fun eidsPlacement() = runTest {
        TargetingParams.externalUserIds = listOf(
            ExternalUserId("adserver.org", listOf(ExternalUserId.UniqueId("tdid-1", 1))),
            ExternalUserId("", listOf(ExternalUserId.UniqueId("dropped", 1))),
        )
        var request = build(BannerAdUnit("c", 320, 50))
        assertEquals("adserver.org", request.path("user", "eids", "0", "source"))
        assertEquals("adserver.org", request.path("user", "ext", "eids", "0", "source"))
        assertEquals(1, (request.path("user", "eids") as JsonArray).size)

        PrebidMobile.eidsPlacement = EidsPlacement.OPEN_RTB_2_6
        request = build(BannerAdUnit("c", 320, 50))
        assertEquals("tdid-1", request.path("user", "eids", "0", "uids", "0", "id"))
        assertNull(request.path("user", "ext"))

        PrebidMobile.eidsPlacement = EidsPlacement.OPEN_RTB_2_5
        request = build(BannerAdUnit("c", 320, 50))
        assertNull(request.path("user", "eids"))
        assertEquals("tdid-1", request.path("user", "ext", "eids", "0", "uids", "0", "id"))
    }

    @Test
    fun publisherUserExtIsNotChanged() = runTest {
        val userExt = mapOf("data" to "x")
        TargetingParams.userExt = userExt
        TargetingParams.externalUserIds = listOf(ExternalUserId("id5", listOf(ExternalUserId.UniqueId("u", 1))))
        build(BannerAdUnit("c", 320, 50))
        assertEquals(mapOf("data" to "x"), TargetingParams.userExt)
        assertFalse("eids" in TargetingParams.userExt!!)
    }
}
