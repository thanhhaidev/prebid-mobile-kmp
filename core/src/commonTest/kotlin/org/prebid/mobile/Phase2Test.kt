package org.prebid.mobile

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.prebid.mobile.internal.BidRequestBuilder
import org.prebid.mobile.internal.GeoSnapshot
import org.prebid.mobile.internal.HttpResponse
import org.prebid.mobile.internal.PrebidJson
import org.prebid.mobile.internal.RequestEnvironment
import org.prebid.mobile.internal.SkAdNetworkSnapshot
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Phase2Test {
    private lateinit var platform: FakePlatform
    private val http get() = platform.http

    @BeforeTest
    fun setUp() {
        platform = setUpSdk()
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

    private fun lastRequest(): JsonObject = PrebidJson.parseToJsonElement(http.requests.last { it.method == "POST" }.body!!).jsonObject

    // region PrebidAdUnit

    @Test
    fun prebidRequestWithoutFormatsIsInvalid() = runTest {
        val info = PrebidAdUnit("multi").fetchDemand(PrebidRequest())
        assertEquals(ResultCode.INVALID_PREBID_REQUEST_OBJECT, info.resultCode)
        assertTrue(http.requests.isEmpty())
    }

    @Test
    fun multiformatRequestHasEveryFormatAndIncludeFormat() = runTest {
        http.reply(200, auctionResponse("appnexus" to listOf(bidJson(1.0, "appnexus", winner = true))))
        val request = PrebidRequest().apply {
            bannerParameters = BannerParameters().apply { adSizes = setOf(AdSize(320, 50)) }
            videoParameters = VideoParameters(listOf("video/mp4")).apply { adSize = AdSize(640, 480) }
            nativeParameters = NativeParameters().apply { addAsset(NativeTitleAsset(90)) }
            gpid = "/1/multi"
            adPosition = AdPosition.HEADER
        }

        val info = PrebidAdUnit("multi").fetchDemand(request)

        assertEquals(ResultCode.SUCCESS, info.resultCode)
        val json = lastRequest()
        assertEquals("multi", json.path("imp", "0", "ext", "prebid", "storedrequest", "id"))
        assertEquals("320", json.path("imp", "0", "banner", "format", "0", "w"))
        assertEquals("4", json.path("imp", "0", "banner", "pos"))
        assertEquals("640", json.path("imp", "0", "video", "w"))
        assertTrue(json.path("imp", "0", "native", "request") is String)
        assertEquals("/1/multi", json.path("imp", "0", "ext", "gpid"))
        assertEquals("true", json.path("ext", "prebid", "targeting", "includeformat"))
        // Native is in the request, so the winner is cached locally, as BidInfo.create does on Android.
        assertTrue(info.targetingKeywords!!.containsKey("hb_cache_id_local"))
    }

    @Test
    fun rewardedInterstitialRequest() = runTest {
        http.reply(200, auctionResponse("appnexus" to listOf(bidJson(1.0, "appnexus", winner = true))))
        val request = PrebidRequest().apply {
            bannerParameters = BannerParameters().apply {
                interstitialMinWidthPercentage = 60
                interstitialMinHeightPercentage = 70
            }
            videoParameters = VideoParameters(listOf("video/mp4"))
            isRewarded = true
        }
        assertTrue(request.isInterstitial)

        PrebidAdUnit("rw").fetchDemand(request)

        val json = lastRequest()
        assertEquals("1", json.path("imp", "0", "instl"))
        assertEquals("1", json.path("imp", "0", "rwdd"))
        assertEquals("7", json.path("imp", "0", "video", "pos"))
        assertEquals("5", json.path("imp", "0", "video", "placement"))
        assertEquals("60", json.path("device", "ext", "prebid", "interstitial", "minwidthperc"))
    }

    @Test
    fun bidInfoDescribesTheWinner() = runTest {
        PrebidMobile.filterOutUncachedBids = true
        http.reply(
            200,
            auctionResponse(
                "appnexus" to listOf(bidJson(3.0, "appnexus", winner = true, cacheId = null)),
                "rubicon" to listOf(bidJson(1.25, "rubicon", winner = false)),
            ),
        )
        val info = BannerAdUnit("c", 320, 50).fetchDemand()
        assertEquals(ResultCode.SUCCESS, info.resultCode)
        assertTrue(info.isTopBidFiltered)
        assertEquals(1.25, info.price)
        assertEquals("USD", info.currency)
        assertEquals("crid-rubicon", info.creativeId)
        assertEquals("ad-rubicon", info.adId)
        assertEquals("resp-1", info.requestId)
        assertEquals("https://win/rubicon", info.events[BidInfo.EVENT_WIN])
    }

    // endregion

    // region IDs

    @Test
    fun sharedIdIsSentAndKeptForTheSession() = runTest {
        TargetingParams.sendSharedId = true
        val first = BidRequestBuilder.build(BannerAdUnit("c", 320, 50).config, RequestEnvironment.collect(platform))
        val second = BidRequestBuilder.build(BannerAdUnit("c", 320, 50).config, RequestEnvironment.collect(platform))

        assertEquals("pubcid.org", first.path("user", "eids", "0", "source"))
        val id = first.path("user", "eids", "0", "uids", "0", "id")
        assertEquals(id, second.path("user", "eids", "0", "uids", "0", "id"))
        assertEquals(id, TargetingParams.sharedId.uniqueIds.first().id)
        // No purpose 1 consent: not written to storage.
        assertNull(platform.storage.values["PB_SharedIdKey"])

        TargetingParams.resetSharedId()
        assertNotEquals(id, TargetingParams.sharedId.uniqueIds.first().id)
    }

    @Test
    fun sharedIdIsPersistedWithConsentAndReused() {
        platform.storage.values["IABTCF_PurposeConsents"] = "1"
        platform.storage.values["PB_SharedIdKey"] = "stored-id"
        assertEquals("stored-id", TargetingParams.sharedId.uniqueIds.first().id)

        TargetingParams.resetSharedId()
        assertNull(platform.storage.values["PB_SharedIdKey"])
        val fresh = TargetingParams.sharedId.uniqueIds.first().id
        assertEquals(fresh, platform.storage.values["PB_SharedIdKey"])
    }

    @Test
    fun extendedIdProviders() = runTest {
        TargetingParams.externalUserIds = listOf(ExternalUserId("id5-sync.com", listOf(ExternalUserId.UniqueId("static", 1))))
        val good = object : ExtendedIdProvider {
            override val providerInfo = org.prebid.mobile.api.eid.ExtendedIdProvider.Info("good", "")
            override fun getExtendedIds() = listOf(
                ExternalUserId("liveramp.com", listOf(ExternalUserId.UniqueId("lr", 3))),
                ExternalUserId("id5-sync.com", listOf(ExternalUserId.UniqueId("duplicate", 1))),
            )
        }
        val broken = object : ExtendedIdProvider {
            override val providerInfo = org.prebid.mobile.api.eid.ExtendedIdProvider.Info("broken", "")
            override fun getExtendedIds(): List<ExternalUserId> = error("secret-id")
        }
        TargetingParams.registerExtendedIdProvider(broken)
        TargetingParams.registerExtendedIdProvider(good)

        val json = BidRequestBuilder.build(BannerAdUnit("c", 320, 50).config, RequestEnvironment.collect(platform))
        val eids = json.path("user", "eids") as JsonArray
        assertEquals(listOf("id5-sync.com", "liveramp.com"), eids.map { it.jsonObject["source"].toString().trim('"') })
        assertEquals("static", json.path("user", "eids", "0", "uids", "0", "id"))

        TargetingParams.unregisterExtendedIdProvider(good)
        assertEquals(listOf<ExtendedIdProvider>(broken), TargetingParams.extendedIdProviders)
    }

    // endregion

    // region Location, timeout, events

    @Test
    fun locationIsSentOnlyWhenShared() = runTest {
        platform.geo = GeoSnapshot(21.0285123, 105.8048123)
        var json = BidRequestBuilder.build(BannerAdUnit("c", 320, 50).config, RequestEnvironment.collect(platform))
        assertNull(json.path("device", "geo"))

        PrebidMobile.shareGeoLocation = true
        TargetingParams.locationDecimalPrecision = 3
        json = BidRequestBuilder.build(BannerAdUnit("c", 320, 50).config, RequestEnvironment.collect(platform))
        assertEquals("21.029", json.path("device", "geo", "lat"))
        assertEquals("105.805", json.path("device", "geo", "lon"))
        assertEquals("1", json.path("device", "geo", "type"))

        platform.geo = null
        json = BidRequestBuilder.build(BannerAdUnit("c", 320, 50).config, RequestEnvironment.collect(platform))
        assertNull(json.path("device", "geo"))
    }

    @Test
    fun tmaxRequestAdjustsTheDefaultTimeoutOnce() = runTest {
        val withTmax = """{"id": "r", "seatbid": [{"bid": [${bidJson(1.0, "a", winner = true)}]}], "ext": {"tmaxrequest": 600}}"""
        http.reply(200, withTmax)
        assertEquals(2_000, PrebidMobile.timeoutMillis)
        BannerAdUnit("c", 320, 50).fetchDemand()
        val adjusted = PrebidMobile.timeoutMillis
        assertTrue(adjusted in 800..2_000, "timeout $adjusted")

        http.reply(200, withTmax.replace("600", "50"))
        BannerAdUnit("c", 320, 50).fetchDemand()
        assertEquals(adjusted, PrebidMobile.timeoutMillis)
    }

    @Test
    fun publisherTimeoutIsNeverAdjusted() = runTest {
        PrebidMobile.timeoutMillis = 5_000
        http.reply(200, """{"id": "r", "seatbid": [{"bid": [${bidJson(1.0, "a", winner = true)}]}], "ext": {"tmaxrequest": 300}}""")
        BannerAdUnit("c", 320, 50).fetchDemand()
        assertEquals(5_000, PrebidMobile.timeoutMillis)
    }

    @Test
    fun eventDelegateSeesRequestAndResponse() = runTest {
        val seen = CompletableDeferred<Pair<String, String>>()
        PrebidMobile.eventDelegate = PrebidEventDelegate { request, response -> seen.complete(request to response) }
        val body = auctionResponse("appnexus" to listOf(bidJson(1.0, "appnexus", winner = true)))
        http.reply(200, body)

        BannerAdUnit("config-x", 320, 50).fetchDemand()

        val (request, response) = withContext(Dispatchers.Default) { withTimeout(5_000) { seen.await() } }
        assertTrue("config-x" in request)
        assertEquals(body, response)
    }

    @Test
    fun nativeAdUnitLeavesTheWinNoticeToTheAd() = runTest {
        val fired = CompletableDeferred<String>()
        val body = auctionResponse("appnexus" to listOf(bidJson(1.0, "appnexus", winner = true, type = "native")))
        http.respond = {
            if (it.method == "GET") fired.complete(it.url)
            HttpResponse(200, body)
        }
        val adUnit = NativeAdUnit("n").apply { nativeParameters.addAsset(NativeTitleAsset(25)) }

        assertEquals(ResultCode.SUCCESS, adUnit.fetchDemand().resultCode)
        withContext(Dispatchers.Default) { kotlinx.coroutines.delay(300) }
        // As iOS: `PrebidNativeAd.create` sends it, once the ad server picked Prebid (ImpressionAndNativeTest).
        assertFalse(fired.isCompleted, "no win notice from fetchDemand")
    }

    @Test
    fun bannerDoesNotFireWinNotice() = runTest {
        http.reply(200, auctionResponse("appnexus" to listOf(bidJson(1.0, "appnexus", winner = true))))
        BannerAdUnit("c", 320, 50).fetchDemand()
        assertFalse(http.requests.any { it.method == "GET" })
    }

    // endregion

    // region SKAdNetwork

    private suspend fun impExt(): JsonObject {
        val env = RequestEnvironment.collect(platform)
        val request = BidRequestBuilder.build(BannerAdUnit("c", 320, 50).config, env)
        return request.path("imp", "0", "ext") as JsonObject
    }

    @Test
    fun skAdNetworkIdsAreSentWithSourceApp() = runTest {
        platform.skadn = SkAdNetworkSnapshot(listOf("cstr6suwn9.skadnetwork", "su67r6k2v3.skadnetwork"), listOf("2.2", "3.0", "4.0"))
        assertNull(impExt()["skadn"], "no sourceapp, no skadn (as on iOS)")

        TargetingParams.sourceapp = "1234567890"
        val skadn = impExt()["skadn"] as JsonObject
        assertEquals("1234567890", skadn.path("sourceapp"))
        assertEquals("su67r6k2v3.skadnetwork", skadn.path("skadnetids", "1"))
        assertEquals("4.0", skadn.path("versions", "2"))
        assertNull(skadn["skoverlay"])
    }

    @Test
    fun noSkAdNetworkWithoutIds() = runTest {
        TargetingParams.sourceapp = "1234567890"
        assertNull(impExt()["skadn"])
        platform.skadn = SkAdNetworkSnapshot(emptyList(), listOf("4.0"))
        assertNull(impExt()["skadn"])
    }

    // endregion
}
