package org.prebid.mobile

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.prebid.mobile.internal.BidRequestBuilder
import org.prebid.mobile.internal.HttpResponse
import org.prebid.mobile.internal.PrebidJson
import org.prebid.mobile.internal.RequestEnvironment
import org.prebid.mobile.internal.SimpleLock
import org.prebid.mobile.internal.SkAdNetworkSnapshot
import org.prebid.mobile.internal.measurement.FriendlyObstruction
import org.prebid.mobile.internal.measurement.MeasurementSession
import org.prebid.mobile.internal.measurement.MediaEvent
import org.prebid.mobile.internal.measurement.ObstructionPurpose
import org.prebid.mobile.internal.measurement.OpenMeasurement
import org.prebid.mobile.internal.measurement.VerificationScript
import org.prebid.mobile.internal.rendering.CreativeSurface
import org.prebid.mobile.internal.rendering.DisplayCallbacks
import org.prebid.mobile.internal.rendering.DisplaySession
import org.prebid.mobile.internal.rendering.FullScreenEvents
import org.prebid.mobile.internal.rendering.FullScreenHost
import org.prebid.mobile.internal.rendering.FullScreenSession
import org.prebid.mobile.internal.rendering.LoadedAd
import org.prebid.mobile.internal.rendering.MraidPlacement
import org.prebid.mobile.internal.rendering.RenderableAd
import org.prebid.mobile.internal.rendering.VideoOptions
import org.prebid.mobile.internal.skadn.SkOverlayInfo
import org.prebid.mobile.internal.skadn.Skadn
import org.prebid.mobile.internal.skadn.SkadnInfo
import org.prebid.mobile.internal.skadn.SkadnSignature
import org.prebid.mobile.internal.skadn.StoreKitBridge
import org.prebid.mobile.internal.video.PlayerState
import org.prebid.mobile.internal.video.RewardedRules
import org.prebid.mobile.internal.video.VastResolver
import org.prebid.mobile.internal.video.VideoCallbacks
import org.prebid.mobile.internal.video.VideoPlayer
import org.prebid.mobile.internal.video.VideoSession
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Phase 3c: Open Measurement, SKAdNetwork / SKOverlay and plugin renderers. */
class MeasurementTest {
    private lateinit var platform: FakePlatform
    private lateinit var savedDispatcher: CoroutineDispatcher
    private val http get() = platform.http
    private val om = FakeMeasurement()
    private val storeKit = FakeStoreKit()

    @BeforeTest
    fun setUp() {
        platform = setUpSdk()
        platform.measurement = om
        platform.storeKit = storeKit
        Skadn.impressionMillis = 30
        savedDispatcher = PrebidMobile.callbackDispatcher
        PrebidMobile.callbackDispatcher = Dispatchers.Default
    }

    @AfterTest
    fun tearDown() {
        PrebidMobile.callbackDispatcher = savedDispatcher
        PrebidMobilePluginRegister.clear()
    }

    private suspend fun eventually(condition: () -> Boolean) = withContext(Dispatchers.Default) {
        withTimeout(20_000) { while (!condition()) delay(5) }
    }

    private fun gets() = http.requests.filter { it.method == "GET" }.map { it.url }

    // region fakes

    /** A list several threads add to. */
    private class Log {
        private val lock = SimpleLock()
        private val items = mutableListOf<String>()
        fun add(item: String) { lock.lock(); try { items += item } finally { lock.unlock() } }
        val all: List<String> get() { lock.lock(); try { return items.toList() } finally { lock.unlock() } }
    }

    private class FakeMeasurement : OpenMeasurement {
        val log = Log()
        val events get() = log.all
        override fun injectScript(html: String) = "<script>omsdk</script>$html"
        override fun createHtmlSession(webView: Any): MeasurementSession = Session("html")
        override fun createVideoSession(videoView: Any, verifications: List<VerificationScript>): MeasurementSession? =
            if (verifications.isEmpty()) null else Session("video " + verifications.joinToString(",") { it.url })

        inner class Session(kind: String) : MeasurementSession {
            init { log.add("create $kind") }
            override fun start() = log.add("start")
            override fun addFriendlyObstruction(obstruction: FriendlyObstruction) = log.add("obstruction ${obstruction.purpose}")
            override fun loaded() = log.add("loaded")
            override fun videoLoaded(autoPlay: Boolean) = log.add("videoLoaded $autoPlay")
            override fun impression() = log.add("impression")
            override fun videoStarted(durationSeconds: Double, volume: Float) = log.add("videoStarted $durationSeconds $volume")
            override fun mediaEvent(event: MediaEvent) = log.add(event.name)
            override fun volumeChanged(volume: Float) = log.add("volume $volume")
            override fun playerStateChanged(fullScreen: Boolean) = log.add("fullScreen $fullScreen")
            override fun finish() = log.add("finish")
        }
    }

    private class FakeStoreKit : StoreKitBridge {
        val log = Log()
        val events get() = log.all
        var opensProductPage = true
        var anchor: Any? = null
        override fun startImpression(signature: SkadnSignature): Any { log.add("start ${signature.nonce}"); return signature.nonce }
        override fun endImpression(impression: Any) = log.add("end $impression")
        override fun openProductPage(signature: SkadnSignature): Boolean {
            log.add("product ${signature.itunesItem} ${signature.nonce}")
            return opensProductPage
        }
        override fun presentOverlay(itunesItem: String, overlay: SkOverlayInfo, anchorView: Any): Any {
            anchor = anchorView
            log.add("overlay $itunesItem raised=${overlay.bottomRaised} dismissible=${overlay.dismissible}")
            return "scene"
        }
        override fun dismissOverlay(handle: Any) = log.add("dismiss $handle")
    }

    private class Display : DisplayCallbacks {
        val log = Log()
        override fun onLoaded() = log.add("loaded")
        override fun onClicked() = log.add("clicked")
        override fun onClosed() = log.add("closed")
        override fun onFailed(message: String) = log.add("failed")
    }

    private class Video : VideoCallbacks {
        val log = Log()
        override fun onStarted() = log.add("started")
        override fun onProgress(positionMillis: Long, durationMillis: Long) {}
        override fun onCompleted() = log.add("completed")
        override fun onClicked() = log.add("clicked")
        override fun onFailed(message: String) = log.add("failed")
    }

    private class Screen : FullScreenEvents {
        val log = Log()
        override fun onDisplayed() = log.add("displayed")
        override fun onClicked() = log.add("clicked")
        override fun onClosed() = log.add("closed")
        override fun onFailed(error: PrebidAdError) = log.add("failed")
        override fun onReward(reward: Reward?) = log.add("reward")
    }

    // region SKAdNetwork of the original API

    private val skadnExt = """
        "skadn": {"version": "4.0", "network": "net.skadnetwork", "campaign": "45", "itunesitem": "123456789",
          "sourceapp": 880047117, "sourceidentifier": "3", "skoverlay": {"delay": 0, "endcarddelay": 0, "dismissible": 1, "pos": 0},
          "fidelities": [{"fidelity": 1, "nonce": "6c1a9c2e-3f2b-4b7a-9d3e-2a1b0c9d8e7f", "timestamp": 1594406342, "signature": "sig1"}]},
    """.trimIndent()

    private fun skadnAuction() = auctionResponse(
        "appnexus" to listOf(bidJson(1.0, "appnexus", winner = true).replace("\"ext\": {\"prebid\":", "\"ext\": {$skadnExt \"prebid\":")),
    )

    @Test
    fun originalBannerOpensTheProductPageOfItsSkadnBidOnTap() = runTest {
        http.reply(200, skadnAuction())
        val adUnit = BannerAdUnit("b", 320, 50)
        val info = adUnit.fetchDemand()
        val cacheId = assertNotNull(info.targetingKeywords?.get("hb_cache_id_local"), "a SKAdNetwork bid is cached locally")

        val webView = FakeView().apply { html = """<script>var t = {"hb_cache_id_local": "$cacheId"};</script>""" }
        val adView = FakeView(children = mutableListOf(webView))
        adUnit.startStoreKitAdsFlow { startProductPage(adView) }

        eventually { adView.clickAction != null }
        adView.clickAction!!.invoke()
        eventually { storeKit.events.any { it.startsWith("product") } }
        assertEquals("product 123456789 6c1a9c2e-3f2b-4b7a-9d3e-2a1b0c9d8e7f", storeKit.events.single { it.startsWith("product") })
        adUnit.destroy()
        assertNull(adView.clickAction, "destroy takes the tap back")
    }

    @Test
    fun theBidIsFoundByItsUuidWhenTheCreativeHasNoLocalCacheId() {
        val bid = """{"id": "b", "ext": {$skadnExt "prebid": {"targeting": {"hb_uuid": "uuid-42"}}}}"""
        org.prebid.mobile.internal.LocalCache.save(bid, 60)
        val found = assertNotNull(org.prebid.mobile.internal.skadn.StoreKitAdsFlow.bidIn("<img src='https://cache?uuid=uuid-42'>"))
        assertEquals("b", (found["id"] as JsonPrimitive).content)
        assertNull(org.prebid.mobile.internal.skadn.StoreKitAdsFlow.bidIn("<div>no prebid</div>"))
    }

    @Test
    fun interstitialShowsAndDismissesTheOverlayOfItsBid() = runTest {
        val bid = """{"id": "o", "ext": {$skadnExt "prebid": {}}}"""
        val cacheId = org.prebid.mobile.internal.LocalCache.save(bid, 60)
        val flow = org.prebid.mobile.internal.skadn.StoreKitAdsFlow(Dispatchers.Default, pollMillis = 10)
        flow.showOverlayOnNextScreen()
        platform.views.screen = FakeView(children = mutableListOf(FakeView().apply { html = "hb_cache_id_local=$cacheId" }))

        eventually { storeKit.events.any { it.startsWith("overlay") } }
        assertEquals("overlay 123456789 raised=false dismissible=true", storeKit.events.single { it.startsWith("overlay") })
        eventually { platform.views.screenWatchers == 0 }
        flow.dismissOverlay()
        assertTrue("dismiss scene" in storeKit.events)
    }

    @Test
    fun anImpressionWithoutBurlStillTracksTheSkadnImpression() = runTest {
        val payload = org.prebid.mobile.internal.ImpressionPayload(burl = null, cacheId = "c", skadn = skadn())
        val monitor = org.prebid.mobile.internal.CreativeImpressionMonitor(platform.views, { http.record(org.prebid.mobile.internal.HttpRequest(it, "GET", emptyMap(), null, 1000)) }, pollMillis = 10)
        val adView = FakeView(children = mutableListOf(FakeView().apply { html = "hb_cache_id=c" }))
        monitor.trackBanner(adView, payload)
        eventually { "end imp-nonce" in storeKit.events }
        assertTrue(gets().isEmpty(), "no burl to fire")
        monitor.stop()
    }

    // endregion
    // endregion
    // region data

    private val skadnBid = """
        {"id": "b", "ext": {"skadn": {"version": "4.0", "network": "net.skadnetwork", "campaign": "45",
          "itunesitem": "123456789", "sourceapp": 880047117, "sourceidentifier": "3",
          "skoverlay": {"delay": 0, "endcarddelay": 0, "dismissible": 0, "pos": 0},
          "fidelities": [
            {"fidelity": 0, "nonce": "imp-nonce", "timestamp": "1594406341", "signature": "sig0"},
            {"fidelity": 1, "nonce": "473b1a16-b4ef-43ad-9591-fcf3aefa82a7", "timestamp": 1594406342, "signature": "sig1"}
          ]}}}
    """.trimIndent()

    private fun skadn(json: String = skadnBid) = SkadnInfo.parse(PrebidJson.parseToJsonElement(json) as JsonObject)

    private fun vast(endCard: Boolean = false) = """
        <VAST version="4.1"><Ad><InLine>
          <Impression>https://imp/vast</Impression>
          <AdVerifications>
            <Verification vendor="iabtechlab.com-omid">
              <JavaScriptResource apiFramework="omid"><![CDATA[https://verify/omid.js]]></JavaScriptResource>
              <VerificationParameters><![CDATA[{"k":"v"}]]></VerificationParameters>
            </Verification>
            <Verification vendor="no-script"><VerificationParameters>x</VerificationParameters></Verification>
          </AdVerifications>
          <Extensions>
            <Extension type="AdVerifications"><AdVerifications>
              <Verification><JavaScriptResource>https://verify/v3.js</JavaScriptResource></Verification>
            </AdVerifications></Extension>
            <Extension type="other"><AdVerifications>
              <Verification><JavaScriptResource>https://ignored.js</JavaScriptResource></Verification>
            </AdVerifications></Extension>
          </Extensions>
          <Creatives>
            <Creative><Linear><Duration>00:00:04</Duration>
              <VideoClicks><ClickThrough>https://landing</ClickThrough></VideoClicks>
              <MediaFiles><MediaFile type="video/mp4" width="640" height="360">https://media.mp4</MediaFile></MediaFiles>
            </Linear></Creative>
            ${if (endCard) """<Creative><CompanionAds><Companion width="320" height="480"><HTMLResource><![CDATA[<p>card</p>]]></HTMLResource></Companion></CompanionAds></Creative>""" else ""}
          </Creatives>
        </InLine></Ad></VAST>
    """.trimIndent()

    private fun JsonObject.at(vararg keys: String): Any? {
        var current: Any? = this
        for (key in keys) current = when (current) {
            is JsonObject -> current[key]
            is JsonArray -> current.getOrNull(key.toInt())
            else -> return null
        }
        return (current as? JsonPrimitive)?.content ?: current
    }

    // endregion
    // region parsing and request

    @Test
    fun vastVerificationsComeFromAdVerificationsAndTheirExtension() = runTest {
        val ad = VastResolver.resolve(vast())
        assertEquals(listOf("https://verify/omid.js", "https://verify/v3.js"), ad.verifications.map { it.url })
        val first = ad.verifications.first()
        assertEquals("iabtechlab.com-omid", first.vendor)
        assertEquals("""{"k":"v"}""", first.parameters)
        assertNull(ad.verifications[1].vendor)
    }

    @Test
    fun skadnDataIsReadFromTheBid() {
        val info = assertNotNull(skadn())
        assertEquals("123456789", info.itunesItem)
        val impression = assertNotNull(info.impression)
        assertEquals(880047117L, impression.sourceApp)
        assertEquals(123456789L, impression.itunesItem)
        assertEquals(1594406341L, impression.timestamp)
        assertEquals(45L, impression.campaign)
        assertEquals(3L, impression.sourceIdentifier)
        assertEquals("473b1a16-b4ef-43ad-9591-fcf3aefa82a7", info.product?.nonce)
        val overlay = assertNotNull(info.overlay)
        assertEquals(0, overlay.delaySeconds)
        assertFalse(overlay.dismissible)
        assertFalse(overlay.bottomRaised)

        // A product page needs a UUID nonce; missing fields mean no attribution; overlay defaults as on iOS.
        val partial = skadn(skadnBid.replace("473b1a16-b4ef-43ad-9591-fcf3aefa82a7", "not-a-uuid").replace("\"network\": \"net.skadnetwork\",", "")
            .replace("\"dismissible\": 0, \"pos\": 0", "\"delay\": 2"))!!
        assertNull(partial.impression)
        assertNull(partial.product)
        assertTrue(partial.overlay!!.dismissible)
        assertTrue(partial.overlay!!.bottomRaised)
        assertNull(skadn("""{"id": "b"}"""))
    }

    @Test
    fun renderingRequestsAnnounceOpenMeasurementAndSkOverlay() = runTest {
        platform.skadn = SkAdNetworkSnapshot(listOf("abc.skadnetwork"), listOf("4.0"))
        TargetingParams.sourceapp = "880047117"
        val env = RequestEnvironment.collect(platform)
        val banner = BannerController("b", AdSize(320, 50), PluginBannerUi()).config
        val request = BidRequestBuilder.build(banner, env)
        assertEquals("[3,5,6,7]", request.at("imp", "0", "banner", "api").toString())
        assertEquals("Prebid", request.at("source", "ext", "omidpn"))
        assertEquals(PrebidMobile.prebidMobileVersion, request.at("source", "ext", "omidpv"), "as natively, the Prebid Mobile version")
        assertNull(request.at("imp", "0", "ext", "skadn", "skoverlay"))
        assertNull(request.at("ext", "prebid", "sdk"), "no plugin: no renderer list")

        val interstitial = InterstitialController("i", PluginInterstitialUi(), setOf(AdUnitFormat.BANNER), rewarded = false)
        interstitial.config.supportSKOverlay = true
        assertEquals("1", BidRequestBuilder.build(interstitial.config, env).at("imp", "0", "ext", "skadn", "skoverlay"))

        // The original API sends OM partner info only when the publisher set it.
        val original = BannerAdUnit("o", 300, 250)
        assertNull(BidRequestBuilder.build(original.config, env).at("source", "ext", "omidpn"))
        TargetingParams.omidPartnerName = "Publisher"
        assertEquals("Publisher", BidRequestBuilder.build(original.config, env).at("source", "ext", "omidpn"))
        assertEquals("Publisher", BidRequestBuilder.build(banner, env).at("source", "ext", "omidpn"))
    }

    // endregion
    // region measured sessions

    @Test
    fun htmlCreativesAreMeasuredAndCarrySkAdNetwork() = runTest {
        val calls = Display()
        val session = DisplaySession(RenderableAd("<html>ad</html>", 320, 50, listOf("https://imp/1"), skadn()), MraidPlacement.INLINE, calls, pollMillis = 5)
        val surface = FakeCreativeSurface(session, exposure = 0.0)
        session.addFriendlyObstruction(FriendlyObstruction(FakeView(), ObstructionPurpose.CLOSE_AD, "Close"))
        withContext(Dispatchers.Default) {
            session.start(surface)
            assertEquals("<script>omsdk</script><html>ad</html>", surface.html)
            assertTrue(om.events.isEmpty(), "the session starts once the page has loaded")
            session.onPageLoaded()
        }
        assertEquals(listOf("create html", "obstruction CLOSE_AD", "start", "loaded"), om.events)

        surface.view.exposure = 1.0
        eventually { "impression" in om.events && "end imp-nonce" in storeKit.events }
        assertEquals(listOf("start imp-nonce", "end imp-nonce"), storeKit.events)
        assertTrue("https://imp/1" in gets())

        // A click opens the App Store product page instead of the URL.
        withContext(Dispatchers.Default) { session.onLinkClicked("https://landing") }
        assertTrue("product 123456789 473b1a16-b4ef-43ad-9591-fcf3aefa82a7" in storeKit.events)
        assertTrue(platform.views.opened.isEmpty())
        assertEquals(listOf("loaded", "clicked"), calls.log.all)

        // When StoreKit can't, the URL opens as usual.
        storeKit.opensProductPage = false
        withContext(Dispatchers.Default) { session.onLinkClicked("https://landing") }
        assertEquals(listOf("https://landing"), platform.views.opened)

        // The web view outlives the finished OM session by a second.
        withContext(Dispatchers.Default) { session.destroy() }
        assertEquals("finish", om.events.last())
        assertFalse(surface.destroyed)
        eventually { surface.destroyed }
    }

    @Test
    fun videosWithVerificationScriptsAreMeasured() = runTest {
        val player = FakePlayer().apply { durationMillis = 4_000; state = PlayerState.READY }
        val calls = Video()
        val session = VideoSession(VastResolver.resolve(vast()), player, calls, muted = true, skadn = skadn(), fullScreen = true, pollMillis = 5)
        session.addFriendlyObstruction(FriendlyObstruction(FakeView(), ObstructionPurpose.MEDIA_CONTROLS, "Mute"))
        withContext(Dispatchers.Default) { session.start() }
        eventually { "started" in calls.log.all }
        assertEquals(
            listOf(
                "create video https://verify/omid.js,https://verify/v3.js", "obstruction MEDIA_CONTROLS", "start", "videoLoaded true",
                // As iOS (benchmarks/golden): full screen from the start, then the media start and the impression.
                "fullScreen true", "videoStarted 4.0 0.0", "impression",
            ),
            om.events,
        )
        eventually { "end imp-nonce" in storeKit.events }

        player.positionMillis = 2_100
        eventually { "MIDPOINT" in om.events }
        assertTrue("FIRST_QUARTILE" in om.events)
        withContext(Dispatchers.Default) {
            session.toggleMute()
            session.onTapped()
        }
        assertTrue("volume 1.0" in om.events)
        assertTrue("CLICK" in om.events)
        assertTrue(storeKit.events.any { it.startsWith("product") })
        assertTrue(platform.views.opened.isEmpty())

        player.state = PlayerState.ENDED
        eventually { "COMPLETE" in om.events }
        withContext(Dispatchers.Default) { session.destroy() }
        assertEquals("finish", om.events.last())

        // A video without verification scripts has no OM session.
        val plain = VastResolver.resolve(vast().replace(Regex("(?s)<AdVerifications>.*?</AdVerifications>"), "").replace(Regex("(?s)<Extensions>.*</Extensions>"), ""))
        assertTrue(plain.verifications.isEmpty())
        val before = om.events.size
        val other = VideoSession(plain, FakePlayer().apply { durationMillis = 4_000; state = PlayerState.READY }, Video(), muted = true, pollMillis = 5)
        withContext(Dispatchers.Default) { other.start(); other.destroy() }
        assertEquals(before, om.events.size)
    }

    @Test
    fun interstitialsShowTheSkOverlayWhileOnScreen() = runTest {
        val events = Screen()
        val ad = RenderableAd("<html>ad</html>", 320, 480, emptyList(), skadn())
        val session = FullScreenSession(LoadedAd.Html(ad, RewardedRules()), null, false, VideoOptions(10, false, false), events, pollMillis = 5)
        val screen = FakeScreen()
        withContext(Dispatchers.Default) {
            screen.host = session
            session.onScreenReady(screen)
            screen.creative!!.session.onPageLoaded()
        }
        eventually { storeKit.events.any { it.startsWith("overlay") } }
        assertEquals("overlay 123456789 raised=false dismissible=false", storeKit.events.single { it.startsWith("overlay") })
        assertEquals(screen.creative!!.view, storeKit.anchor)
        assertTrue("obstruction CLOSE_AD" in om.events, "the close button is a friendly obstruction")

        withContext(Dispatchers.Default) { session.onCloseTapped() }
        eventually { "closed" in events.log.all }
        // Not necessarily the last event: the SKAdNetwork impression ends on its own timer.
        assertEquals(listOf("overlay", "dismiss"), storeKit.events.map { it.substringBefore(' ') }.filter { it == "overlay" || it == "dismiss" })
    }

    @Test
    fun theVideosOmSessionGoesOnOverItsEndCard() = runTest {
        val events = Screen()
        val player = FakePlayer().apply { durationMillis = 4_000; state = PlayerState.READY }
        val loaded = LoadedAd.Video(VastResolver.resolve(vast(endCard = true)), RewardedRules(), null)
        val session = FullScreenSession(loaded, player, false, VideoOptions(10, false, false), events, pollMillis = 5)
        val screen = FakeScreen()
        withContext(Dispatchers.Default) {
            screen.host = session
            session.onScreenReady(screen)
        }
        eventually { "impression" in om.events }
        player.state = PlayerState.ENDED
        eventually { "COMPLETE" in om.events && screen.creative != null }
        val card = screen.creative!!
        withContext(Dispatchers.Default) { card.session.onPageLoaded() }
        delay(50)
        withContext(Dispatchers.Default) { card.session.onNavigation("https://landing", byUser = true) }
        eventually { "clicked" in events.log.all }
        withContext(Dispatchers.Default) { session.onCloseTapped() }
        eventually { "closed" in events.log.all }

        // As iOS (benchmarks/golden): no session of its own, no second load or impression; its click is the ad's.
        val afterVideo = om.events.dropWhile { it != "COMPLETE" }.drop(1).filter { !it.startsWith("obstruction") }
        assertEquals(listOf("CLICK", "finish"), afterVideo)
        assertEquals(1, om.events.count { it.startsWith("create") })
    }

    @Test
    fun aVideoWithAnEndCardShowsTheOverlayOnTheEndCard() = runTest {
        val events = Screen()
        val player = FakePlayer().apply { durationMillis = 4_000; state = PlayerState.READY }
        val info = skadn(skadnBid.replace("\"delay\": 0, ", ""))
        val loaded = LoadedAd.Video(VastResolver.resolve(vast(endCard = true)), RewardedRules(), info)
        val session = FullScreenSession(loaded, player, false, VideoOptions(10, false, false), events, pollMillis = 5)
        val screen = FakeScreen()
        withContext(Dispatchers.Default) {
            screen.host = session
            session.onScreenReady(screen)
        }
        eventually { "displayed" in events.log.all }
        delay(50)
        assertTrue(storeKit.events.none { it.startsWith("overlay") }, "not on the video")

        player.state = PlayerState.ENDED
        eventually { storeKit.events.any { it.startsWith("overlay") } }
        assertEquals(screen.creative!!.view, storeKit.anchor)
    }

    // endregion
    // region plugin renderers

    private class PluginBannerUi : BannerUi {
        val surfaces = mutableListOf<FakeCreativeSurface>()
        @kotlin.concurrent.Volatile var pluginView: PlatformView? = null
        override val container: Any = newPlatformView()
        override fun createSurface(session: DisplaySession) = FakeCreativeSurface(session).also { surfaces += it }
        override fun show(surface: CreativeSurface) {}
        override fun createPlayer(url: String) = FakePlayer(url)
        override fun showVideo(player: VideoPlayer, muted: Boolean, host: InlineVideoHost) {}
        override fun setMuted(muted: Boolean) {}
        override fun showPluginView(view: PlatformView) { pluginView = view }
    }

    private class PluginInterstitialUi : InterstitialUi {
        override val context: PlatformContext? get() = null
        override fun createPlayer(url: String) = FakePlayer(url)
        override fun present(presenter: Any?, host: FullScreenHost) = false
    }

    private class FakePlugin(
        override val name: String = "AcmeRenderer",
        override val version: String = "1.0",
        override val sendsWinNotice: Boolean = false,
        private val makesViews: Boolean = true,
        private val supports: Boolean = true,
    ) : PrebidMobilePluginRenderer {
        @kotlin.concurrent.Volatile var bid: PluginBid? = null
        @kotlin.concurrent.Volatile var bannerListener: BannerViewListener? = null
        @kotlin.concurrent.Volatile var interstitialListener: PluginInterstitialListener? = null
        @kotlin.concurrent.Volatile var shown = 0
        @kotlin.concurrent.Volatile var destroyed = false
        override val dataJson: String = """{"key": "value"}"""
        override fun isSupportRenderingFor(adUnit: PluginAdUnit) = supports

        override fun createBannerView(container: PlatformView, bid: PluginBid, listener: BannerViewListener): PlatformView? {
            this.bid = bid
            bannerListener = listener
            return if (makesViews) newPlatformView() else null
        }

        override fun createInterstitialController(
            context: PlatformContext?,
            bid: PluginBid,
            listener: PluginInterstitialListener,
        ): PluginInterstitialController? {
            this.bid = bid
            interstitialListener = listener
            if (!makesViews) return null
            return object : PluginInterstitialController {
                override fun show(presenter: Any?) { shown++ }
                override fun destroy() { destroyed = true }
            }
        }
    }

    private class Events : BannerViewListener, InterstitialAdUnitListener {
        val log = Log()
        override fun onAdLoaded() = log.add("loaded")
        override fun onAdDisplayed() = log.add("displayed")
        override fun onAdFailed(error: PrebidAdError) = log.add("failed ${error.resultCode}")
        override fun onAdClicked() = log.add("clicked")
        override fun onAdClosed() = log.add("closed")
    }

    private fun pluginAuction(renderer: String = "AcmeRenderer", version: String = "1.0") = auctionResponse(
        "appnexus" to listOf(
            bidJson(1.0, "appnexus", winner = true, cacheId = null)
                .replace("\"type\": \"banner\"", "\"meta\": {\"rendererName\": \"$renderer\", \"rendererVersion\": \"$version\"}, \"type\": \"banner\""),
        ),
    )

    private fun respond(body: String) {
        http.respond = { if (it.method == "POST") HttpResponse(200, body) else HttpResponse(200, "") }
    }

    private fun bannerWith(ui: PluginBannerUi, events: Events) =
        BannerController("config", AdSize(320, 50), ui).apply { listener = events; refreshIntervalSeconds = 0 }

    @Test
    fun aBidForARegisteredPluginIsRenderedByIt() = runTest {
        val plugin = FakePlugin()
        PrebidMobilePluginRegister.registerPlugin(plugin)
        PrebidMobilePluginRegister.registerPlugin(FakePlugin(name = "Other", supports = false))
        assertTrue(PrebidMobilePluginRegister.containsPlugin(plugin))
        assertTrue(PrebidMobilePluginRegister.containsPlugin(PrebidMobilePluginRegister.PREBID_MOBILE_RENDERER_NAME))
        respond(pluginAuction())
        val ui = PluginBannerUi()
        val events = Events()
        bannerWith(ui, events).loadAd()

        eventually { ui.pluginView != null }
        assertTrue(ui.surfaces.isEmpty())
        val bid = assertNotNull(plugin.bid)
        assertEquals("<div/>", bid.adm)
        assertEquals(320, bid.width)
        assertEquals(setOf(AdUnitFormat.BANNER), bid.adUnit.formats)
        assertTrue("\"rendererName\"" in bid.bidJson)
        // The SDK sent the win notice before handing over the bid.
        eventually { "https://nurl/appnexus" in gets() }

        val request = PrebidJson.parseToJsonElement(http.requests.first { it.method == "POST" }.body!!) as JsonObject
        val renderers = request.at("ext", "prebid", "sdk", "renderers") as JsonArray
        assertEquals(
            """[{"name":"PrebidRenderer","version":"${PrebidMobile.prebidMobileVersion}"},{"name":"AcmeRenderer","version":"1.0","data":{"key":"value"}}]""",
            renderers.toString(),
        )

        // The plugin's events reach the banner's listener.
        plugin.bannerListener!!.onAdLoaded()
        plugin.bannerListener!!.onAdClicked()
        assertEquals(listOf("loaded", "clicked"), events.log.all)
    }

    @Test
    fun theSdkRendersWhenThePluginDoesNotMatchOrMakesNoView() = runTest {
        // Another version than the registered one: the SDK's own renderer.
        PrebidMobilePluginRegister.registerPlugin(FakePlugin(version = "2.0"))
        respond(pluginAuction())
        val ui = PluginBannerUi()
        bannerWith(ui, Events()).loadAd()
        eventually { ui.surfaces.isNotEmpty() }
        assertNull(ui.pluginView)

        // The plugin makes no view: the SDK renders the bid, and sends the win notice the plugin would have.
        PrebidMobilePluginRegister.clear()
        http.clear()
        val lazyPlugin = FakePlugin(sendsWinNotice = true, makesViews = false)
        PrebidMobilePluginRegister.registerPlugin(lazyPlugin)
        val ui2 = PluginBannerUi()
        bannerWith(ui2, Events()).loadAd()
        eventually { ui2.surfaces.isNotEmpty() }
        assertNotNull(lazyPlugin.bid)
        eventually { "https://nurl/appnexus" in gets() }
    }

    @Test
    fun aPluginThatSendsTheWinNoticeGetsTheBidUntouched() = runTest {
        PrebidMobilePluginRegister.registerPlugin(FakePlugin(sendsWinNotice = true))
        respond(pluginAuction())
        val ui = PluginBannerUi()
        bannerWith(ui, Events()).loadAd()
        eventually { ui.pluginView != null }
        delay(100)
        assertTrue(gets().none { it.startsWith("https://nurl") || it.startsWith("https://win") })
    }

    @Test
    fun aPluginShowsTheInterstitial() = runTest {
        val plugin = FakePlugin()
        PrebidMobilePluginRegister.registerPlugin(plugin)
        respond(pluginAuction())
        val events = Events()
        val controller = InterstitialController("config", PluginInterstitialUi(), setOf(AdUnitFormat.BANNER), rewarded = false)
        controller.listener = events
        controller.loadAd()
        eventually { plugin.interstitialListener != null }
        assertFalse(controller.isLoaded, "loaded when the plugin says so")
        assertTrue(plugin.bid!!.adUnit.isInterstitial)

        withContext(Dispatchers.Default) { plugin.interstitialListener!!.onAdLoaded() }
        assertTrue(controller.isLoaded)
        withContext(Dispatchers.Default) { controller.show(null) }
        assertEquals(1, plugin.shown)
        assertFalse(controller.isLoaded)
        plugin.interstitialListener!!.onAdDisplayed()
        plugin.interstitialListener!!.onAdClosed()
        assertEquals(listOf("loaded", "displayed", "closed"), events.log.all)

        withContext(Dispatchers.Default) { controller.destroy() }
        assertTrue(plugin.destroyed)
    }

    // endregion
}
