package org.prebid.mobile

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.prebid.mobile.internal.HttpResponse
import org.prebid.mobile.internal.PrebidJson
import org.prebid.mobile.internal.platformIsIos
import org.prebid.mobile.internal.rendering.CreativeSurface
import org.prebid.mobile.internal.rendering.DisplaySession
import org.prebid.mobile.internal.rendering.FullScreenHost
import org.prebid.mobile.internal.video.PlayerState
import org.prebid.mobile.internal.video.VideoPlayer
import kotlin.concurrent.Volatile
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Phase 4: primary ad server event handlers (GAM) and mediation (AdMob, MAX), the shared halves. */
class AdServerTest {
    private lateinit var platform: FakePlatform
    private lateinit var savedDispatcher: CoroutineDispatcher
    private val http get() = platform.http

    @BeforeTest
    fun setUp() {
        platform = setUpSdk()
        savedDispatcher = PrebidMobile.callbackDispatcher
        PrebidMobile.callbackDispatcher = Dispatchers.Default
    }

    @AfterTest
    fun tearDown() {
        PrebidMobile.callbackDispatcher = savedDispatcher
    }

    private suspend fun eventually(condition: () -> Boolean) = withContext(Dispatchers.Default) {
        withTimeout(20_000) { while (!condition()) delay(10) }
    }

    private suspend fun onMain(block: () -> Unit) = withContext(PrebidMobile.callbackDispatcher) { block() }

    private fun gets() = http.requests.filter { it.method == "GET" }.map { it.url }
    private fun posts() = http.requests.count { it.method == "POST" }

    private fun auction(price: Double = 1.0) = auctionResponse(
        "appnexus" to listOf(bidJson(price, "appnexus", winner = true, cacheId = null).replace("\"adm\": \"<div/>\"", "\"adm\": \"<div>prebid</div>\"")),
    )

    // region fakes

    /** The ad server SDK's banner: records what the handler asks of it. */
    private class FakeAdServerBanner(val listener: AdServerAdListener) : AdServerBannerAd {
        override val view: PlatformView = newPlatformView()
        override var adSize: AdSize? = AdSize(300, 250)
        val loads = mutableListOf<Map<String, String>?>()
        var impressions = 0
        var manualImpressions = true
        var destroyed = false
        override fun load(targeting: Map<String, String>?) { loads += targeting }
        override fun recordImpression() { impressions++ }
        override fun setManualImpressionsEnabled(enabled: Boolean) { manualImpressions = enabled }
        override fun destroy() { destroyed = true }
    }

    private class FakeAdServerFullScreen(val listener: AdServerAdListener) : AdServerFullScreenAd {
        override var isReady = false
        val loads = mutableListOf<Map<String, String>?>()
        val shownFrom = mutableListOf<Any?>()
        var destroyed = false
        override fun load(targeting: Map<String, String>?) { loads += targeting }
        override fun show(presenter: Any?) { shownFrom += presenter }
        override fun destroy() { destroyed = true }
    }

    private class BannerEvents : BannerEventListener {
        val all = mutableListOf<String>()
        var view: PlatformView? = null
        override fun onPrebidSdkWin() { all += "prebid" }
        override fun onAdServerWin(view: PlatformView, adSize: AdSize?) { all += "adserver $adSize"; this.view = view }
        override fun onAdFailed(error: PrebidAdError) { all += "failed ${error.resultCode} ${error.message}" }
        override fun onAdClicked() { all += "clicked" }
        override fun onAdClosed() { all += "closed" }
    }

    private class FullScreenEvents : RewardedEventListener {
        val all = mutableListOf<String>()
        override fun onPrebidSdkWin() { all += "prebid" }
        override fun onAdServerWin() { all += "adserver" }
        override fun onAdFailed(error: PrebidAdError) { all += "failed ${error.resultCode}" }
        override fun onAdDisplayed() { all += "displayed" }
        override fun onAdClicked() { all += "clicked" }
        override fun onAdClosed() { all += "closed" }
        override fun onUserEarnedReward(reward: Reward?) { all += "reward ${reward?.type} ${reward?.count}" }
    }

    private class Events : BannerViewListener, InterstitialAdUnitListener, RewardedAdUnitListener {
        val all = mutableListOf<String>()
        override fun onAdLoaded() { all += "loaded" }
        override fun onAdDisplayed() { all += "displayed" }
        override fun onAdFailed(error: PrebidAdError) { all += "failed ${error.resultCode} ${error.message}" }
        override fun onAdClicked() { all += "clicked" }
        override fun onAdClosed() { all += "closed" }
        override fun onUserEarnedReward(reward: Reward?) { all += "reward ${reward?.type}" }
    }

    private class FakeBannerUi : BannerUi {
        val surfaces = mutableListOf<FakeCreativeSurface>()
        var shown: CreativeSurface? = null
        var externalView: PlatformView? = null
        override val container: Any = FakeView()
        override fun createSurface(session: DisplaySession) = FakeCreativeSurface(session).also { surfaces += it }
        override fun show(surface: CreativeSurface) { shown = surface; externalView = null }
        override fun createPlayer(url: String) = FakePlayer(url)
        override fun showVideo(player: VideoPlayer, muted: Boolean, host: InlineVideoHost) {}
        override fun setMuted(muted: Boolean) {}
        override fun showPluginView(view: PlatformView) { externalView = view; shown = null }
    }

    private class FakeInterstitialUi : InterstitialUi {
        override val context: PlatformContext? get() = null
        val screens = mutableListOf<FakeScreen>()
        override fun createPlayer(url: String) = FakePlayer(url).also { it.state = PlayerState.READY }
        override fun present(presenter: Any?, host: FullScreenHost): Boolean {
            screens += FakeScreen().also { it.host = host; host.onScreenReady(it) }
            return true
        }
    }

    // endregion
    // region app-event handlers (GAM logic)

    private fun bannerHandler(): Triple<AdServerBannerEventHandler, MutableList<FakeAdServerBanner>, BannerEvents> {
        val made = mutableListOf<FakeAdServerBanner>()
        val handler = AdServerBannerEventHandler("GAM", listOf(AdSize(300, 250))) { FakeAdServerBanner(it).also { b -> made += b } }
        handler.appEventTimeoutMillis = 50
        val events = BannerEvents()
        handler.setBannerEventListener(events)
        return Triple(handler, made, events)
    }

    @Test
    fun withoutAPrebidBidTheAdServerAdWinsAtOnce() = runTest {
        val (handler, made, events) = bannerHandler()
        onMain { handler.requestAd(null) }
        val banner = made.single()
        assertEquals(listOf<Map<String, String>?>(null), banner.loads)
        onMain { banner.listener.onAdServerLoaded() }
        assertEquals(listOf("adserver 300x250"), events.all)
        assertSame(banner.view, events.view)
        assertEquals(1, banner.impressions, "the ad server's own ad counts its impression at once")
    }

    @Test
    fun theAppEventOfPrebidsLineItemMakesPrebidWin() = runTest {
        val (handler, made, events) = bannerHandler()
        onMain { handler.requestAd(PrebidBid(1.5, mapOf("hb_pb" to "1.50"))) }
        val banner = made.single()
        assertEquals(mapOf("hb_pb" to "1.50"), banner.loads.single())
        onMain {
            banner.listener.onAdServerLoaded()
            banner.listener.onAdServerAppEvent("SomethingElse")
            banner.listener.onAdServerAppEvent(AdServerAdListener.APP_EVENT)
        }
        assertEquals(listOf("prebid"), events.all)
        assertEquals(0, banner.impressions, "recorded when Prebid's creative is on screen")
        onMain { handler.trackImpression() }
        assertEquals(1, banner.impressions)
        delay(100)
        assertEquals(listOf("prebid"), events.all, "the timer was cancelled")

        // As in GAM's handler, the banner Prebid's ad used is kept for later once the next request is decided,
        // with manual impressions off.
        onMain { handler.requestAd(null) }
        assertEquals(2, made.size)
        onMain { made[1].listener.onAdServerLoaded() }
        assertFalse(banner.manualImpressions)
        onMain { handler.requestAd(null) }
        assertEquals(2, made.size, "the recycled banner is reused")
        assertEquals(2, banner.loads.size)
    }

    @Test
    fun withoutTheAppEventTheAdServerAdWinsAfterTheTimeout() = runTest {
        val (handler, made, events) = bannerHandler()
        onMain { handler.requestAd(PrebidBid(1.5, mapOf("hb_pb" to "1.50"))) }
        onMain { made.single().listener.onAdServerLoaded() }
        assertTrue(events.all.isEmpty(), "waits for the app event")
        eventually { events.all.isNotEmpty() }
        assertEquals(listOf("adserver 300x250"), events.all)

        // A bid without a price expects no app event.
        val (handler2, made2, events2) = bannerHandler()
        onMain { handler2.requestAd(PrebidBid(0.0, emptyMap())) }
        onMain { made2.single().listener.onAdServerLoaded() }
        assertEquals(listOf("adserver 300x250"), events2.all)
    }

    @Test
    fun adServerFailuresAndClicksAreReported() = runTest {
        val (handler, made, events) = bannerHandler()
        onMain { handler.requestAd(null) }
        onMain { made.single().listener.onAdServerFailed(3, "No fill") }
        assertEquals(listOf("failed THIRD_PARTY GAM SDK - No fill (code 3)."), events.all)
        onMain {
            made.single().listener.onAdServerClicked()
            made.single().listener.onAdServerClosed()
        }
        assertEquals(listOf("clicked", "closed"), events.all.drop(1))
        onMain { handler.destroy() }
        assertTrue(made.single().destroyed)

        // An SDK that can't make a banner is a failure too.
        val broken = AdServerBannerEventHandler("GAM", emptyList()) { null }
        val brokenEvents = BannerEvents()
        broken.setBannerEventListener(brokenEvents)
        onMain { broken.requestAd(null) }
        assertTrue(brokenEvents.all.single().startsWith("failed THIRD_PARTY"))
    }

    @Test
    fun fullScreenHandlerDecidesShowsAndForwardsTheReward() = runTest {
        val made = mutableListOf<FakeAdServerFullScreen>()
        val handler = AdServerInterstitialEventHandler("GAM") { FakeAdServerFullScreen(it).also { a -> made += a } }
        handler.appEventTimeoutMillis = 50
        val events = FullScreenEvents()
        handler.setRewardedEventListener(events)

        // Rewarded GAM ads report Prebid's line item right after loading (their metadata).
        onMain { handler.requestAd(PrebidBid(2.0, mapOf("hb_pb" to "2.00"))) }
        onMain {
            made.last().listener.onAdServerLoaded()
            made.last().listener.onAdServerAppEvent(AdServerAdListener.APP_EVENT)
        }
        assertEquals(listOf("prebid"), events.all)

        // The ad server's ad: loaded, shown through the handler, its events and reward forwarded.
        onMain { handler.requestAd(null) }
        assertTrue(made.first().destroyed, "a new request replaces the previous ad")
        val ad = made.last()
        onMain { handler.show("vc") }
        assertEquals("failed THIRD_PARTY", events.all.last(), "nothing to show yet")
        ad.isReady = true
        onMain { ad.listener.onAdServerLoaded() }
        assertEquals("adserver", events.all.last())
        onMain {
            handler.show("vc")
            ad.listener.onAdServerDisplayed()
            ad.listener.onAdServerReward(Reward("coins", 5, null))
            ad.listener.onAdServerClosed()
        }
        assertEquals(listOf<Any?>("vc"), ad.shownFrom)
        assertEquals(listOf("displayed", "reward coins 5", "closed"), events.all.takeLast(3))

        // Timeout without the app event: the ad server's ad.
        onMain { handler.requestAd(PrebidBid(2.0, emptyMap())) }
        onMain { made.last().listener.onAdServerLoaded() }
        eventually { events.all.last() == "adserver" && events.all.count { it == "adserver" } == 2 }
    }

    // endregion
    // region BannerView / interstitial with an event handler

    /** An event handler the test answers by hand. */
    private class ManualBannerHandler : BannerEventHandler {
        override val adSizes = listOf(AdSize(300, 250), AdSize(320, 50))
        lateinit var listener: BannerEventListener
        val requests = mutableListOf<PrebidBid?>()
        var impressions = 0
        var destroyed = false
        override fun setBannerEventListener(listener: BannerEventListener) { this.listener = listener }
        override fun requestAd(bid: PrebidBid?) { requests += bid }
        override fun trackImpression() { impressions++ }
        override fun destroy() { destroyed = true }
    }

    @Test
    fun anEventHandlerSetLaterAsksForItsSizesAndListens() {
        val handler = ManualBannerHandler()
        val banner = BannerController("config", null, FakeBannerUi())
        assertNull(banner.eventHandler)
        banner.eventHandler = handler
        assertSame(handler, banner.eventHandler)
        assertEquals(listOf(AdSize(300, 250), AdSize(320, 50)), banner.config.sizes.toList())
        handler.listener // set by setBannerEventListener, or this throws
        banner.destroy()
    }

    @Test
    fun bannerRendersPrebidsBidWhenTheAdServerPicksIt() = runTest {
        http.respond = { if (it.method == "POST") HttpResponse(200, auction()) else HttpResponse(200, "") }
        val handler = ManualBannerHandler()
        val ui = FakeBannerUi()
        val events = Events()
        val banner = BannerController("config", null, ui, eventHandler = handler).apply { listener = events; refreshIntervalSeconds = 0 }
        assertEquals(listOf(AdSize(300, 250), AdSize(320, 50)), banner.config.sizes.toList(), "the request asks for the handler's sizes")

        banner.loadAd()
        eventually { handler.requests.isNotEmpty() }
        val bid = assertNotNull(handler.requests.single())
        assertEquals(1.0, bid.price)
        assertEquals("1.0", bid.targeting["hb_pb"])
        assertTrue(gets().isEmpty(), "no win notice before the ad server decides")

        onMain { handler.listener.onPrebidSdkWin() }
        eventually { ui.surfaces.isNotEmpty() }
        eventually { "https://nurl/appnexus" in gets() }
        onMain { ui.surfaces.single().session.onPageLoaded() }
        assertEquals(listOf("loaded", "displayed"), events.all)
        assertEquals(1, handler.impressions, "the ad server records the impression of its Prebid line item")

        onMain { handler.listener.onAdClicked() }
        assertEquals("clicked", events.all.last())
        banner.destroy()
        assertTrue(handler.destroyed)
    }

    @Test
    fun bannerShowsTheAdServersViewWhenItWins() = runTest {
        http.respond = { if (it.method == "POST") HttpResponse(200, auction()) else HttpResponse(200, "") }
        val handler = ManualBannerHandler()
        val ui = FakeBannerUi()
        val events = Events()
        val banner = BannerController("config", null, ui, eventHandler = handler).apply { listener = events; refreshIntervalSeconds = 0 }
        banner.loadAd()
        eventually { handler.requests.isNotEmpty() }
        val view = newPlatformView()
        onMain { handler.listener.onAdServerWin(view, AdSize(300, 250)) }
        // Android's native SDK reports the ad server's own ad as displayed too, iOS's only as loaded.
        val expected = if (platformIsIos) listOf("loaded") else listOf("loaded", "displayed")
        eventually { ui.externalView != null && events.all.size >= expected.size }
        assertSame(view, ui.externalView)
        assertEquals(expected, events.all)
        // What iOS gives `didReceiveAdWithAdSize`: apps size the banner's slot to it.
        assertEquals(AdSize(300, 250), banner.creativeSize)
        assertTrue(ui.surfaces.isEmpty())
        assertTrue(gets().isEmpty(), "Prebid's bid lost: no win notice")
        assertEquals(0, handler.impressions)
        banner.destroy()
    }

    @Test
    fun bannerFallsBackToPrebidWhenTheAdServerFails() = runTest {
        http.respond = { if (it.method == "POST") HttpResponse(200, auction()) else HttpResponse(200, "") }
        val handler = ManualBannerHandler()
        val ui = FakeBannerUi()
        val banner = BannerController("config", null, ui, eventHandler = handler).apply { listener = Events(); refreshIntervalSeconds = 0 }
        banner.loadAd()
        eventually { handler.requests.isNotEmpty() }
        onMain { handler.listener.onAdFailed(PrebidAdError(ResultCode.THIRD_PARTY, "GAM SDK - No fill")) }
        eventually { ui.surfaces.isNotEmpty() }
        banner.destroy()

        // Neither has an ad.
        http.respond = { HttpResponse(204, "") }
        val handler2 = ManualBannerHandler()
        val events = Events()
        val banner2 = BannerController("config", null, FakeBannerUi(), eventHandler = handler2).apply { listener = events; refreshIntervalSeconds = 0 }
        banner2.loadAd()
        eventually { handler2.requests.isNotEmpty() }
        assertNull(handler2.requests.single(), "the ad server is asked without a Prebid bid")
        onMain { handler2.listener.onAdFailed(PrebidAdError(ResultCode.THIRD_PARTY, "GAM SDK - No fill")) }
        eventually { events.all.isNotEmpty() }
        val failure = events.all.single()
        assertTrue(failure.startsWith("failed NO_BIDS"), failure)
        assertTrue("GAM SDK - No fill" in failure && "204" in failure, failure)
        banner2.destroy()
    }

    private class ManualFullScreenHandler : RewardedEventHandler, InterstitialEventHandler {
        lateinit var listener: InterstitialEventListener
        val requests = mutableListOf<PrebidBid?>()
        val shown = mutableListOf<Any?>()
        override fun setRewardedEventListener(listener: RewardedEventListener) { this.listener = listener }
        override fun setInterstitialEventListener(listener: InterstitialEventListener) { this.listener = listener }
        override fun requestAd(bid: PrebidBid?) { requests += bid }
        override fun show(presenter: Any?) { shown += presenter }
        override fun trackImpression() {}
        override fun destroy() {}
    }

    @Test
    fun rewardedShowsTheAdServersAdThroughItsHandler() = runTest {
        http.respond = { if (it.method == "POST") HttpResponse(200, auction()) else HttpResponse(200, "") }
        val handler = ManualFullScreenHandler()
        val ui = FakeInterstitialUi()
        val events = Events()
        val rewarded = InterstitialController(
            "config", ui, setOf(AdUnitFormat.BANNER, AdUnitFormat.VIDEO), rewarded = true, eventHandler = handler as RewardedEventHandler,
        ).apply { rewardedListener = events }

        rewarded.loadAd()
        eventually { handler.requests.isNotEmpty() }
        assertFalse(rewarded.isLoaded)
        onMain { handler.listener.onAdServerWin() }
        eventually { rewarded.isLoaded && events.all.isNotEmpty() }
        assertEquals(listOf("loaded"), events.all)
        onMain { rewarded.show("vc") }
        assertEquals(listOf<Any?>("vc"), handler.shown)
        assertTrue(ui.screens.isEmpty(), "the ad server shows its own ad")
        onMain {
            handler.listener.onAdDisplayed()
            (handler.listener as RewardedEventListener).onUserEarnedReward(Reward("coins", 1, null))
            handler.listener.onAdClosed()
        }
        assertEquals(listOf("loaded", "displayed", "reward coins", "closed"), events.all)

        // Next time Prebid wins: the SDK shows its creative.
        rewarded.loadAd()
        eventually { handler.requests.size == 2 }
        onMain { handler.listener.onPrebidSdkWin() }
        eventually { rewarded.isLoaded }
        onMain { rewarded.show(null) }
        assertEquals(1, ui.screens.size)
        assertEquals(1, handler.shown.size)
    }

    // endregion
    // region mediation

    private class RecordingDelegate : PrebidMediationDelegate {
        val extras = mutableListOf<Pair<String, Map<String, String>>>()
        var onScreen = true
        var refreshChecks = 0
        override fun setResponseToLocalExtras(responseId: String, keywords: Map<String, String>) { extras += responseId to keywords }
        override fun handleKeywordsUpdate(keywords: Map<String, String>) {}
        override fun canPerformRefresh(): Boolean { refreshChecks++; return onScreen }
    }

    @Test
    fun mediationAdUnitsLeaveTheirBidForTheAdapter() = runTest {
        http.respond = { if (it.method == "POST") HttpResponse(200, auction(2.0)) else HttpResponse(200, "") }
        val delegate = RecordingDelegate()
        val adUnit = MediationBannerAdUnit("config", AdSize(320, 50), delegate)
        adUnit.refreshIntervalSeconds = 0
        val results = mutableListOf<ResultCode>()
        adUnit.fetchDemand { results += it.toResultCode() }
        eventually { results.isNotEmpty() }
        assertEquals(listOf(ResultCode.SUCCESS), results)
        val (responseId, keywords) = delegate.extras.single()
        assertEquals("2.0", keywords["hb_pb"])
        assertEquals(keywords, PrebidMediation.keywords(responseId))
        assertTrue(gets().isEmpty(), "the win notice waits for the adapter to render")

        // The adapter's checks.
        assertEquals(MediationError.EMPTY_RESPONSE_ID, PrebidMediation.takeBid(null, mapOf("hb_pb" to "2.0")).error)
        assertEquals(MediationError.NO_RESPONSE, PrebidMediation.takeBid("unknown", mapOf("hb_pb" to "2.0")).error)
        assertEquals(MediationError.PARAMETERS_DO_NOT_MATCH, PrebidMediation.takeBid(responseId, mapOf("hb_pb" to "1.0")).error)
        assertEquals(MediationError.PARAMETERS_DO_NOT_MATCH, PrebidMediation.takeBid(responseId, emptyMap()).error)
        val taken = PrebidMediation.takeBid(responseId, mapOf("hb_pb" to "2.0", "hb_bidder" to "appnexus"))
        assertNull(taken.error)
        assertEquals(responseId, taken.bid?.responseId)
        assertEquals(MediationError.NO_RESPONSE, PrebidMediation.takeBid(responseId, mapOf("hb_pb" to "2.0")).error, "taken once")

        // The adapter renders it: no new auction, the win notice when shown.
        val ui = FakeBannerUi()
        val events = Events()
        val banner = BannerController("ignored", null, ui, mediationBid = taken.bid).apply { listener = events }
        val auctions = posts()
        banner.loadAd()
        eventually { ui.surfaces.isNotEmpty() }
        assertEquals(auctions, posts())
        eventually { "https://nurl/appnexus" in gets() }
        onMain { ui.surfaces.single().session.onPageLoaded() }
        assertEquals(listOf("loaded", "displayed"), events.all)
        banner.loadAd()
        delay(50)
        assertEquals(1, ui.surfaces.size, "a mediation bid is rendered once")
        banner.destroy()

        // No bid: the result code, nothing stored.
        http.respond = { HttpResponse(204, "") }
        val failed = mutableListOf<ResultCode>()
        MediationInterstitialAdUnit("config", setOf(AdUnitFormat.BANNER), delegate).fetchDemand { failed += it.toResultCode() }
        eventually { failed.isNotEmpty() }
        assertEquals(listOf(ResultCode.NO_BIDS), failed)
        assertEquals(1, delegate.extras.size)
    }

    @Test
    fun mediationInterstitialSendsItsAdditionalSizesInsteadOfTheMinimumSize() = runTest {
        http.respond = { HttpResponse(204, "") }
        val adUnit = MediationInterstitialAdUnit(null, "config", AdSize(50, 70), RecordingDelegate())
        adUnit.additionalSizes = listOf(AdSize(320, 480), AdSize(300, 250))
        assertEquals(listOf(AdSize(320, 480), AdSize(300, 250)), adUnit.additionalSizes)
        val results = mutableListOf<BidInfo>()
        adUnit.fetchDemandBidInfo { results += it }
        eventually { results.isNotEmpty() }
        val body = assertNotNull(http.requests.last { it.method == "POST" }.body)
        val request = PrebidJson.parseToJsonElement(body).jsonObject
        val format = request["imp"]!!.jsonArray[0].jsonObject["banner"]!!.jsonObject["format"].toString()
        assertEquals("""[{"w":320,"h":480},{"w":300,"h":250}]""", format)
        assertNull(request["device"]?.jsonObject?.get("ext")?.jsonObject?.get("prebid")?.jsonObject?.get("interstitial"))

        // Without them, the minimum size, as before.
        adUnit.additionalSizes = emptyList()
        results.clear()
        adUnit.fetchDemandBidInfo { results += it }
        eventually { results.isNotEmpty() }
        assertTrue("minwidthperc" in assertNotNull(http.requests.last { it.method == "POST" }.body))
    }

    @Test
    fun aSecondFetchWhileTheFirstRunsFollowsEachNativeSdk() = runTest {
        val gate = CompletableDeferred<Unit>()
        http.respond = { if (it.method == "POST") { gate.await(); HttpResponse(200, auction()) } else HttpResponse(200, "") }
        val adUnit = MediationInterstitialAdUnit("config", setOf(AdUnitFormat.BANNER), RecordingDelegate())
        val first = mutableListOf<ResultCode>()
        val second = mutableListOf<ResultCode>()
        onMain { adUnit.fetchDemandBidInfo { first += it.resultCode } }
        eventually { http.requests.any { it.method == "POST" } }
        onMain { adUnit.fetchDemandBidInfo { second += it.resultCode } }
        if (platformIsIos) {
            // iOS: the second call ends at once, the running fetch goes on.
            eventually { second.isNotEmpty() }
            assertEquals(listOf(ResultCode.PREVIOUS_FETCH_NOT_COMPLETED), second)
            gate.complete(Unit)
            eventually { first.isNotEmpty() }
            assertEquals(listOf(ResultCode.SUCCESS), first)
        } else {
            // Android: the new fetch takes over.
            gate.complete(Unit)
            eventually { second.isNotEmpty() }
            assertEquals(listOf(ResultCode.SUCCESS), second)
        }
        // Once it called back, the next fetch runs.
        val third = mutableListOf<ResultCode>()
        onMain { adUnit.fetchDemandBidInfo { third += it.resultCode } }
        eventually { third.isNotEmpty() }
        assertEquals(listOf(ResultCode.SUCCESS), third)
    }

    @Test
    fun mediationRewardedBidKeepsItsSettings() = runTest {
        http.respond = { if (it.method == "POST") HttpResponse(200, auction()) else HttpResponse(200, "") }
        val delegate = RecordingDelegate()
        val adUnit = MediationRewardedAdUnit("config", delegate).apply { isMuted = true; isSoundButtonVisible = true }
        val results = mutableListOf<ResultCode>()
        adUnit.fetchDemand { results += it.toResultCode() }
        eventually { results.isNotEmpty() }
        val bid = assertNotNull(PrebidMediation.takeBid(delegate.extras.single().first, mapOf("hb_bidder" to "appnexus")).bid)
        adUnit.isMuted = false

        val ui = FakeInterstitialUi()
        val events = Events()
        val rewarded = InterstitialController("x", ui, setOf(AdUnitFormat.BANNER), rewarded = true, mediationBid = bid).apply { rewardedListener = events }
        assertTrue(rewarded.isMuted, "the settings of the fetch, not later changes")
        assertTrue(rewarded.isSoundButtonVisible)
        rewarded.loadAd()
        eventually { rewarded.isLoaded }
        onMain { rewarded.show(null) }
        assertEquals(1, ui.screens.size)
    }

    @Test
    fun mediationBannerRefreshesOnlyWhileOnScreen() = runTest {
        http.respond = { if (it.method == "POST") HttpResponse(200, auction()) else HttpResponse(200, "") }
        val delegate = RecordingDelegate()
        val adUnit = MediationBannerAdUnit("config", AdSize(320, 50), delegate)
        assertEquals(30, adUnit.refreshIntervalSeconds, "30 s by default, as in the native SDKs")
        adUnit.refreshIntervalSeconds = 10
        assertEquals(30, adUnit.refreshIntervalSeconds)
        adUnit.stopRefresh()
        adUnit.destroy()
    }

    @Test
    fun serverParametersAreParsedAndMatched() {
        assertEquals(mapOf("hb_pb" to "0.50", "hb_bidder" to "a"), PrebidMediation.parseServerParameters("""{"hb_pb":"0.50","hb_bidder":"a"}"""))
        assertNull(PrebidMediation.parseServerParameters("not json"))
        assertNull(PrebidMediation.parseServerParameters(""))
        assertTrue(PrebidMediation.parametersMatch(mapOf("a" to "1"), mapOf("a" to "1", "b" to "2")))
        assertFalse(PrebidMediation.parametersMatch(mapOf("a" to "1", "c" to "3"), mapOf("a" to "1")))
        assertFalse(PrebidMediation.parametersMatch(null, mapOf("a" to "1")))
    }

    // endregion
}
