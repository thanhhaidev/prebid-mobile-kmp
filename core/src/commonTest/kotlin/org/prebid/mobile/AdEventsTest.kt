package org.prebid.mobile

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.prebid.mobile.events.AdEvent
import org.prebid.mobile.events.AdEventApi
import org.prebid.mobile.events.AdEventFormat
import org.prebid.mobile.events.AdEventListener
import org.prebid.mobile.events.AdEventType
import org.prebid.mobile.events.AdEvents
import org.prebid.mobile.internal.AdFormat
import org.prebid.mobile.internal.AdUnitConfig
import org.prebid.mobile.internal.BidFetcher
import org.prebid.mobile.internal.HttpResponse
import org.prebid.mobile.internal.PrebidException
import org.prebid.mobile.internal.ViewabilityMeter
import kotlin.concurrent.Volatile
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Records events; written on the callback thread, read by the test. */
internal class RecordedEvents : AdEventListener {
    @Volatile var all: List<AdEvent> = emptyList()
    val types: List<AdEventType> get() = all.map { it.type }
    override fun onAdEvent(event: AdEvent) { all = all + event }
}

class AdEventsTest {
    private lateinit var platform: FakePlatform
    private lateinit var savedDispatcher: CoroutineDispatcher
    private val recorded = RecordedEvents()

    @BeforeTest
    fun setUp() {
        platform = setUpSdk()
        savedDispatcher = PrebidMobile.callbackDispatcher
        PrebidMobile.callbackDispatcher = Dispatchers.Default
        AdEvents.removeAllListeners()
        AdEvents.addListener(recorded)
    }

    @AfterTest
    fun tearDown() {
        AdEvents.removeAllListeners()
        PrebidMobile.callbackDispatcher = savedDispatcher
    }

    private suspend fun eventually(condition: () -> Boolean) = withContext(Dispatchers.Default) {
        withTimeout(20_000) { while (!condition()) delay(10) }
    }

    private fun bannerConfig() = AdUnitConfig("config-1", mutableSetOf(AdFormat.BANNER)).apply { sizes += AdSize(320, 50) }

    private fun winner(price: Double = 1.5) = auctionResponse(
        "appnexus" to listOf(bidJson(price, "appnexus", winner = true), bidJson(0.5, "rubicon", winner = false)),
    )

    @Test
    fun anAuctionReportsItsRequestAndWinner() = runTest {
        platform.http.reply(200, winner())
        val config = bannerConfig()
        BidFetcher.auction(config)
        eventually { recorded.all.size == 2 }

        val (request, response) = recorded.all
        assertEquals(listOf(AdEventType.AUCTION_REQUEST, AdEventType.AUCTION_RESPONSE), recorded.types)
        assertNotNull(request.auctionId)
        assertEquals(request.auctionId, response.auctionId)
        assertEquals(config.eventUnitId, response.adUnitId)
        assertEquals("config-1", response.configId)
        assertEquals(AdEventFormat.BANNER, response.format)
        assertEquals(AdEventApi.ORIGINAL, response.api)
        assertEquals("appnexus", response.bidder)
        assertEquals(1.5, response.price)
        assertEquals("USD", response.currency)
        assertEquals(320, response.width)
        assertEquals(50, response.height)
        assertEquals("crid-appnexus", response.creativeId)
        assertEquals(2, response.bidCount)
        assertNotNull(response.latencyMillis)
        assertNull(request.bidder)
        assertEquals(16, response.sessionId.length)
        assertEquals(request.sessionId, response.sessionId)

        val params = response.toMap()
        assertEquals("auction_response", params["event"])
        assertEquals("auction", params["stage"])
        assertEquals("appnexus", params["bidder"])
        assertEquals(1.5, params["price"])
        assertFalse("error_code" in params)
    }

    @Test
    fun noBidsTimeoutsAndErrorsAreAuctionEvents() = runTest {
        val config = bannerConfig()

        platform.http.reply(204, "")
        assertFailsWith<PrebidException> { BidFetcher.auction(config) }
        eventually { recorded.all.size == 2 }
        assertEquals(AdEventType.AUCTION_NO_BID, recorded.all[1].type)
        assertEquals(ResultCode.NO_BIDS, recorded.all[1].errorCode)

        platform.http.reply(200, """{"id": "r", "seatbid": []}""")
        BidFetcher.auction(config)
        eventually { recorded.all.size == 4 }
        assertEquals(AdEventType.AUCTION_NO_BID, recorded.all[3].type)
        assertEquals(0, recorded.all[3].bidCount)

        platform.http.fail()
        assertFailsWith<PrebidException> { BidFetcher.auction(config) }
        eventually { recorded.all.size == 6 }
        assertEquals(AdEventType.AUCTION_ERROR, recorded.all[5].type)
        assertEquals(ResultCode.NETWORK_ERROR, recorded.all[5].errorCode)

        PrebidMobile.timeoutMillis = 50
        platform.http.respond = { delay(2_000); HttpResponse(200, winner()) }
        assertFailsWith<PrebidException> { BidFetcher.auction(config) }
        eventually { recorded.all.size == 8 }
        assertEquals(AdEventType.AUCTION_TIMEOUT, recorded.all[7].type)

        // One auction id per request.
        assertEquals(4, recorded.all.mapNotNull { it.auctionId }.toSet().size)
    }

    @Test
    fun nothingIsSentWithoutConsent() = runTest {
        platform.http.reply(200, winner())

        TargetingParams.subjectToCOPPA = true
        assertFalse(AdEvents.isAllowedByConsent)
        BidFetcher.auction(bannerConfig())
        TargetingParams.subjectToCOPPA = null

        // GDPR applies: TCF purpose 7 (measure ad performance) needs consent or legitimate interest.
        TargetingParams.subjectToGDPR = true
        assertFalse(AdEvents.isAllowedByConsent, "no TCF data")
        TargetingParams.purposeConsents = "111111000"
        assertFalse(AdEvents.isAllowedByConsent)
        BidFetcher.auction(bannerConfig())
        delay(100)
        assertTrue(recorded.all.isEmpty())

        platform.storage.putString("IABTCF_PurposeLegitimateInterests", "0000001")
        assertTrue(AdEvents.isAllowedByConsent, "legitimate interest")
        platform.storage.putString("IABTCF_PurposeLegitimateInterests", null)
        TargetingParams.purposeConsents = "1111111"
        assertTrue(AdEvents.isAllowedByConsent)
        BidFetcher.auction(bannerConfig())
        eventually { recorded.all.size == 2 }

        TargetingParams.subjectToGDPR = false
        TargetingParams.purposeConsents = null
        assertTrue(AdEvents.isAllowedByConsent, "GDPR doesn't apply")
    }

    @Test
    fun listenersCanBeRemovedAndOneFailingDoesNotStopTheOthers() = runTest {
        val failing = AdEventListener { error("listener bug") }
        AdEvents.removeAllListeners()
        AdEvents.addListener(failing)
        AdEvents.addListener(recorded)
        AdEvents.addListener(recorded) // twice: once
        platform.http.reply(200, winner())
        BidFetcher.auction(bannerConfig())
        eventually { recorded.all.size == 2 }

        AdEvents.removeListener(recorded)
        AdEvents.removeListener(failing)
        BidFetcher.auction(bannerConfig())
        delay(100)
        assertEquals(2, recorded.all.size)
    }

    @Test
    fun aKotlinFlowCollectorTurnsTheStreamOn() = runTest {
        AdEvents.removeAllListeners()
        platform.http.reply(200, winner())
        val first = async(Dispatchers.Default) { AdEvents.events.first() }
        eventually { AdEvents.isActive }
        BidFetcher.auction(bannerConfig())
        // Real time: runTest's virtual clock would time out before the Default dispatcher delivers.
        val event = withContext(Dispatchers.Default) { withTimeout(5_000) { first.await() } }
        assertEquals(AdEventType.AUCTION_REQUEST, event.type)
    }

    @Test
    fun originalAdUnitsCarryTheirIds() = runTest {
        platform.http.reply(200, winner())
        val adUnit = BannerAdUnit("config-1", 320, 50)
        adUnit.fetchDemand(mutableMapOf<String, String>()) {}
        eventually { recorded.types.size == 2 }
        assertTrue(recorded.all.all { it.api == AdEventApi.ORIGINAL && it.adUnitId == adUnit.config.eventUnitId })
        adUnit.stopAutoRefresh()
    }

    @Test
    fun viewabilityFollowsTheMrcRules() {
        val meter = ViewabilityMeter(ViewabilityMeter.DISPLAY_MILLIS)
        assertFalse(meter.update(0.6, 0))
        assertFalse(meter.update(0.6, 500))
        // Below half: the second starts again.
        assertFalse(meter.update(0.4, 700))
        assertFalse(meter.update(0.6, 800))
        assertFalse(meter.update(0.6, 1_700))
        assertTrue(meter.update(0.9, 1_800))
        assertFalse(meter.update(0.9, 2_500), "viewable once")
        meter.finish(3_000)
        // In view 0–700, 800–3000.
        assertEquals(2_900, meter.timeInViewMillis)
        assertEquals(0.9, meter.maxExposure)

        val video = ViewabilityMeter(ViewabilityMeter.VIDEO_MILLIS)
        assertFalse(video.update(1.0, 0))
        assertFalse(video.update(1.0, 1_999))
        assertTrue(video.update(0.5, 2_000))
    }

    @Test
    fun eventIdsAreRandomAndPerAdUnit() {
        val a = bannerConfig()
        val b = bannerConfig()
        assertNotEquals(a.eventUnitId, b.eventUnitId)
        assertTrue(Regex("[0-9a-f]{16}").matches(a.eventUnitId))
    }
}
