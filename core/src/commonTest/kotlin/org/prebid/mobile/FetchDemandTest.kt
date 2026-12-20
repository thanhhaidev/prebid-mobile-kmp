package org.prebid.mobile

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.prebid.mobile.internal.HttpResponse
import org.prebid.mobile.internal.TargetingApplication
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FetchDemandTest {
    private lateinit var platform: FakePlatform
    private val http get() = platform.http

    @BeforeTest
    fun setUp() {
        platform = setUpSdk()
    }

    @Test
    fun successReturnsKeywordsOfAllBidsAndWinnerEvents() = runTest {
        http.reply(
            200,
            auctionResponse(
                "appnexus" to listOf(bidJson(1.5, "appnexus", winner = true, exp = 120)),
                "rubicon" to listOf(bidJson(0.8, "rubicon", winner = false)),
            ),
        )
        PrebidMobile.addCustomHeader("X-Test", "1")

        val info = BannerAdUnit("config-1", 320, 50).fetchDemand()

        assertEquals(ResultCode.SUCCESS, info.resultCode)
        val keywords = info.targetingKeywords!!
        assertEquals("1.5", keywords["hb_pb"])
        assertEquals("appnexus", keywords["hb_bidder"])
        assertEquals("cache-appnexus", keywords["hb_cache_id"])
        assertEquals("0.8", keywords["hb_pb_rubicon"])
        assertEquals(120, info.exp)
        assertEquals("https://win/appnexus", info.events[BidInfo.EVENT_WIN])

        val request = http.requests.single()
        assertEquals("POST", request.method)
        assertEquals("https://pbs.example.com/openrtb2/auction", request.url)
        assertEquals("application/json", request.headers["Content-Type"])
        assertEquals("TestUA/1.0", request.headers["User-Agent"])
        assertEquals("1", request.headers["X-Test"])
    }

    @Test
    fun bidsWithoutDesignatedWinnerStillSucceed() = runTest {
        http.reply(200, auctionResponse("rubicon" to listOf(bidJson(0.8, "rubicon", winner = false))))
        val info = BannerAdUnit("c", 320, 50).fetchDemand()
        assertEquals(ResultCode.SUCCESS, info.resultCode)
        assertEquals("0.8", info.targetingKeywords!!["hb_pb_rubicon"])
        assertNull(info.targetingKeywords["hb_pb"])
    }

    @Test
    fun forceSdkToChooseWinnerTurnsBidsWithoutWinnerIntoNoBids() = runTest {
        http.reply(200, auctionResponse("rubicon" to listOf(bidJson(0.8, "rubicon", winner = false))))
        TargetingParams.forceSdkToChooseWinner = true
        try {
            assertEquals(ResultCode.NO_BIDS, BannerAdUnit("c", 320, 50).fetchDemand().resultCode)
        } finally {
            TargetingParams.forceSdkToChooseWinner = false
        }
    }

    @Test
    fun noBids() = runTest {
        http.reply(200, """{"id": "r", "seatbid": []}""")
        assertEquals(ResultCode.NO_BIDS, BannerAdUnit("c", 320, 50).fetchDemand().resultCode)

        http.reply(204, "")
        val info = BannerAdUnit("c", 320, 50).fetchDemand()
        assertEquals(ResultCode.NO_BIDS, info.resultCode)
        assertNull(info.targetingKeywords)
    }

    @Test
    fun filterOutUncachedBidsPromotesNextBestCachedBid() = runTest {
        PrebidMobile.filterOutUncachedBids = true
        http.reply(
            200,
            auctionResponse(
                "appnexus" to listOf(bidJson(2.0, "appnexus", winner = true, cacheId = null)),
                "rubicon" to listOf(bidJson(0.9, "rubicon", winner = false), bidJson(1.1, "ix", winner = false)),
            ),
        )
        val info = BannerAdUnit("c", 320, 50).fetchDemand()
        assertEquals(ResultCode.SUCCESS, info.resultCode)
        assertNull(info.targetingKeywords!!["hb_pb_appnexus"])
        assertEquals("1.1", info.targetingKeywords["hb_pb_ix"])
    }

    @Test
    fun filterOutUncachedBidsWithNothingCached() = runTest {
        PrebidMobile.filterOutUncachedBids = true
        http.reply(200, auctionResponse("appnexus" to listOf(bidJson(2.0, "appnexus", winner = true, cacheId = null))))
        assertEquals(ResultCode.NO_CACHED_BIDS, BannerAdUnit("c", 320, 50).fetchDemand().resultCode)
    }

    @Test
    fun serverErrorsMapToResultCodes() = runTest {
        val cases = mapOf(
            "Invalid request: Stored Request with ID=\"account-1\" not found." to ResultCode.INVALID_ACCOUNT_ID,
            "Invalid request: Stored Imp with ID=\"c\" not found." to ResultCode.INVALID_CONFIG_ID,
            "Invalid request: Request imp[0].banner.format[0] must define non-zero \"h\" and \"w\" properties." to ResultCode.INVALID_SIZE,
            "Something exploded" to ResultCode.PREBID_SERVER_ERROR,
        )
        for ((message, expected) in cases) {
            http.reply(400, message)
            assertEquals(expected, BannerAdUnit("c", 320, 50).fetchDemand().resultCode, message)
        }
        http.reply(200, "not json")
        assertEquals(ResultCode.PREBID_SERVER_ERROR, BannerAdUnit("c", 320, 50).fetchDemand().resultCode)
    }

    @Test
    fun timeoutAndNetworkError() = runTest {
        PrebidMobile.timeoutMillis = 500
        http.hang()
        assertEquals(ResultCode.TIMEOUT, BannerAdUnit("c", 320, 50).fetchDemand().resultCode)

        http.fail()
        assertEquals(ResultCode.NETWORK_ERROR, BannerAdUnit("c", 320, 50).fetchDemand().resultCode)
    }

    @Test
    fun validationHappensBeforeAnyRequest() = runTest {
        PrebidMobile.prebidServerAccountId = ""
        assertEquals(ResultCode.INVALID_ACCOUNT_ID, BannerAdUnit("c", 320, 50).fetchDemand().resultCode)
        PrebidMobile.prebidServerAccountId = "a"

        assertEquals(ResultCode.INVALID_CONFIG_ID, BannerAdUnit(" ", 320, 50).fetchDemand().resultCode)
        assertEquals(ResultCode.INVALID_SIZE, BannerAdUnit("c", 0, 50).fetchDemand().resultCode)
        assertEquals(ResultCode.INVALID_SIZE, InterstitialAdUnit("c", 120, 50).fetchDemand().resultCode)
        assertEquals(ResultCode.INVALID_NATIVE_REQUEST, NativeAdUnit("c").fetchDemand().resultCode)

        PrebidMobile.prebidServerHost = "pbs.example.com"
        assertEquals(ResultCode.INVALID_HOST_URL, BannerAdUnit("c", 320, 50).fetchDemand().resultCode)
        PrebidMobile.prebidServerHost = "https://pbs.example.com/openrtb2/auction"

        PrebidMobile.services = null
        assertEquals(ResultCode.SDK_NOT_INITIALIZED, BannerAdUnit("c", 320, 50).fetchDemand().resultCode)

        assertTrue(http.requests.isEmpty())
    }

    @Test
    fun nativeWinnerIsCachedLocally() = runTest {
        http.reply(200, auctionResponse("appnexus" to listOf(bidJson(1.0, "appnexus", winner = true, exp = 60))))
        val adUnit = NativeAdUnit("n").apply { nativeParameters.addAsset(NativeTitleAsset(25)) }

        val info = adUnit.fetchDemand()

        val cacheId = info.targetingKeywords!!["hb_cache_id_local"]
        assertNotNull(cacheId)
        assertEquals(cacheId, info.nativeCacheId)
        assertEquals(cacheId, adUnit.nativeCacheId)
        assertTrue(CacheManager.get(cacheId)!!.contains("\"bid-appnexus\""))
    }

    @Test
    fun keywordsReplaceThePreviousOnesInAdObject() {
        val adObject = mutableMapOf("publisher_key" to "keep")
        TargetingApplication.apply(adObject, mapOf("hb_pb" to "1.0", "hb_bidder_a" to "a"))
        TargetingApplication.apply(adObject, mapOf("hb_pb" to "2.0", "hb_bidder_b" to "b"))
        assertEquals(mapOf("publisher_key" to "keep", "hb_pb" to "2.0", "hb_bidder_b" to "b"), adObject)

        TargetingApplication.apply(adObject, null)
        assertEquals(mapOf("publisher_key" to "keep"), adObject)
        assertFalse(TargetingApplication.supports("a string"))
    }

    @Test
    fun customApplierWins() {
        val seen = ArrayList<Map<String, String>?>()
        class AdRequest
        val applier = object : TargetingApplier {
            override fun supports(adObject: Any) = adObject is AdRequest
            override fun apply(adObject: Any, keywords: Map<String, String>?, previousKeys: Set<String>) {
                seen += keywords
            }
        }
        TargetingAppliers.register(applier)
        try {
            TargetingApplication.apply(AdRequest(), mapOf("hb_pb" to "1"))
            assertEquals(listOf<Map<String, String>?>(mapOf("hb_pb" to "1")), seen)
        } finally {
            TargetingAppliers.unregister(applier)
        }
    }

    @Test
    fun initializeChecksStatusEndpoint() = runTest {
        http.respond = { HttpResponse(if (it.url.endsWith("/status")) 200 else 500, "") }
        assertEquals(InitializationStatus.SUCCEEDED, PrebidMobile.initialize(platform))
        assertEquals("https://pbs.example.com/status", http.requests.last().url)
        assertEquals("GET", http.requests.last().method)

        PrebidMobile.customStatusEndpoint = "https://pbs.example.com/health"
        assertEquals(InitializationStatus.SERVER_STATUS_WARNING, PrebidMobile.initialize(platform))

        PrebidMobile.shouldDisableStatusCheck = true
        val count = http.requests.size
        // As each native SDK: iOS says the check was skipped, Android that it succeeded.
        val skipped = if (org.prebid.mobile.internal.platformIsIos) InitializationStatus.SERVER_STATUS_SKIPPED else InitializationStatus.SUCCEEDED
        assertEquals(skipped, PrebidMobile.initialize(platform))
        assertEquals(count, http.requests.size)
    }

    @Test
    fun initializeStartsTheWarmUpWithoutWaitingForIt() = runTest {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        platform.onWarmUp = { started.complete(Unit); finish.await() }
        http.reply(200, "")

        assertEquals(InitializationStatus.SUCCEEDED, PrebidMobile.initialize(platform))
        withContext(Dispatchers.Default) { withTimeout(5_000) { started.await() } }
        finish.complete(Unit)
    }

    @Test
    fun initializePreloadsTheAdvertisingIdOnlyWithConsent() = runTest {
        http.reply(200, "")
        var preloads = 0
        val preloaded = CompletableDeferred<Unit>()
        platform.onPreloadAdvertising = { preloads++; preloaded.complete(Unit) }

        platform.storage.values["IABTCF_gdprApplies"] = 1
        PrebidMobile.initialize(platform)
        platform.storage.values["IABTCF_PurposeConsents"] = "0"
        PrebidMobile.initialize(platform)
        withContext(Dispatchers.Default) { delay(200) }
        assertEquals(0, preloads)

        platform.storage.values["IABTCF_PurposeConsents"] = "1"
        assertEquals(InitializationStatus.SUCCEEDED, PrebidMobile.initialize(platform))
        withContext(Dispatchers.Default) { withTimeout(5_000) { preloaded.await() } }
        assertEquals(1, preloads)
    }

    @Test
    fun bidRequestWaitsUntilTheDeviceIsReady() = runTest {
        val finish = CompletableDeferred<Unit>()
        platform.onPrepareDevice = { finish.await() }
        http.reply(200, auctionResponse("rubicon" to listOf(bidJson(0.8, "rubicon", winner = true))))

        val info = async { BannerAdUnit("c", 320, 50).fetchDemand() }
        runCurrent()
        assertEquals(0, http.requests.size)

        finish.complete(Unit)
        assertEquals(ResultCode.SUCCESS, info.await().resultCode)
        assertEquals(1, http.requests.size)
    }

    @Test
    fun autoRefreshIntervalIsClamped() {
        val adUnit = BannerAdUnit("c", 320, 50)
        adUnit.autoRefreshInterval = 5
        assertEquals(30, adUnit.autoRefreshInterval)
        adUnit.autoRefreshInterval = 500
        assertEquals(120, adUnit.autoRefreshInterval)
        adUnit.autoRefreshInterval = -1
        assertEquals(120, adUnit.autoRefreshInterval)
        adUnit.autoRefreshInterval = 0
        assertEquals(0, adUnit.autoRefreshInterval)
    }
}
