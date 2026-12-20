package org.prebid.mobile

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.builtins.serializer
import org.prebid.mobile.internal.CacheIdFinder
import org.prebid.mobile.internal.CreativeImpressionMonitor
import org.prebid.mobile.internal.ImpressionPayload
import org.prebid.mobile.internal.LocalCache
import kotlinx.serialization.json.jsonObject
import org.prebid.mobile.internal.PrebidJson
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ImpressionAndNativeTest {
    private lateinit var platform: FakePlatform
    private lateinit var savedDispatcher: CoroutineDispatcher
    private val views get() = platform.views

    @BeforeTest
    fun setUp() {
        platform = setUpSdk()
        // Unit tests have no main thread to post to.
        savedDispatcher = PrebidMobile.callbackDispatcher
        PrebidMobile.callbackDispatcher = Dispatchers.Default
    }

    @AfterTest
    fun tearDown() {
        PrebidMobile.callbackDispatcher = savedDispatcher
    }

    /** Polls [condition] off the test scheduler, where the SDK's real delays run. */
    private suspend fun eventually(condition: () -> Boolean) = withContext(Dispatchers.Default) {
        withTimeout(20_000) { while (!condition()) delay(20) }
    }

    private suspend fun quietly() = withContext(Dispatchers.Default) { delay(400) }

    private fun firedGets() = platform.http.requests.filter { it.method == "GET" }.map { it.url }

    private fun creative(cacheId: String) =
        """<script>var pbjs; ucTag.renderAd(document, {"targetingMap": {"hb_cache_id":["$cacheId"]}});</script>"""

    private val cacheId = "a3c6e8e2-6b1e-4b4f-9a5e-0f5a2d0c9f11"

    // region cache id

    @Test
    fun findsCacheIdHoweverTheHtmlIsEscaped() {
        assertEquals(cacheId, CacheIdFinder.find(creative(cacheId)))
        // Android's evaluateJavascript returns a JSON string literal.
        assertEquals(cacheId, CacheIdFinder.find(PrebidJson.encodeToString(String.serializer(), creative(cacheId))))
        assertEquals("abc", CacheIdFinder.find("hb_cache_id=abc&hb_pb=1.00"))
        assertNull(CacheIdFinder.find("""{"hb_cache_id_local":"Prebid_1"}"""))
        assertNull(CacheIdFinder.find(null))
    }

    // endregion
    // region banner / interstitial impression

    @Test
    fun bannerFiresBurlOnceWhenTheWinningCreativeIsOnScreen() = runTest {
        val webView = FakeView(exposure = 0.0).apply { html = creative(cacheId) }
        val adView = FakeView(children = mutableListOf(webView))
        val monitor = CreativeImpressionMonitor(views, { platform.http.record(get(it)) }, pollMillis = 20)

        monitor.trackBanner(adView, ImpressionPayload("https://burl", cacheId))
        quietly()
        assertTrue(firedGets().isEmpty(), "not on screen yet")

        webView.exposure = 0.1
        eventually { firedGets().isNotEmpty() }
        quietly()
        assertEquals(listOf("https://burl"), firedGets())
        monitor.stop()
    }

    @Test
    fun bannerIgnoresOtherCreativesAndWaitsForAReload() = runTest {
        val webView = FakeView().apply { html = creative("00000000-0000-0000-0000-000000000000") }
        val adView = FakeView(children = mutableListOf(webView))
        val monitor = CreativeImpressionMonitor(views, { platform.http.record(get(it)) }, pollMillis = 20)

        monitor.trackBanner(adView, ImpressionPayload("https://burl", cacheId))
        quietly()
        assertTrue(firedGets().isEmpty())

        // The ad view reloads with the Prebid creative in a new web view.
        adView.children[0] = FakeView().apply { html = creative(cacheId) }
        eventually { firedGets() == listOf("https://burl") }
        monitor.stop()
    }

    @Test
    fun interstitialWatchesTheNextScreenAndClosesTheWatcher() = runTest {
        val monitor = CreativeImpressionMonitor(views, { platform.http.record(get(it)) }, pollMillis = 20)
        monitor.trackInterstitial(ImpressionPayload("https://burl", cacheId))
        assertEquals(1, views.screenWatchers)
        quietly()
        assertTrue(firedGets().isEmpty())

        views.screen = FakeView(children = mutableListOf(FakeView().apply { html = creative(cacheId) }))
        eventually { firedGets() == listOf("https://burl") }
        eventually { views.screenWatchers == 0 }
    }

    @Test
    fun adUnitTracksTheBannerViewItWasGiven() = runTest {
        platform.http.reply(200, auctionResponse("appnexus" to listOf(bidWithBurl(cacheId))))
        val adView = FakeView(children = mutableListOf(FakeView().apply { html = creative(cacheId) }))
        val adUnit = BannerAdUnit("c", 320, 50)
        adUnit.activateImpressionTracker(adView)

        adUnit.fetchDemand()

        eventually { "https://burl/appnexus" in firedGets() }
        adUnit.destroy()
    }

    @Test
    fun noTrackerWithoutAViewOrForVideo() = runTest {
        platform.http.reply(200, auctionResponse("appnexus" to listOf(bidWithBurl(cacheId))))
        BannerAdUnit("c", 320, 50).fetchDemand()

        platform.http.reply(200, auctionResponse("appnexus" to listOf(bidWithBurl(cacheId, type = "video"))))
        val video = InStreamVideoAdUnit("v", 640, 480)
        video.activateImpressionTracker(FakeView(children = mutableListOf(FakeView().apply { html = creative(cacheId) })))
        val info = video.fetchDemand()
        assertEquals(ResultCode.SUCCESS, info.resultCode)
        assertNull(info.impression)

        quietly()
        assertTrue(firedGets().isEmpty())
    }

    private fun bidWithBurl(cacheId: String, type: String = "banner") =
        bidJson(1.0, "appnexus", winner = true, cacheId = cacheId, type = type)
            .replace("\"nurl\":", "\"burl\": \"https://burl/appnexus\", \"nurl\":")

    // endregion
    // region PrebidNativeAd

    private val nativeBid = """
        {"id": "b", "impid": "i", "price": 1.25, "crid": "c",
         "adm": ${PrebidJson.encodeToString(String.serializer(), """
            {"native": {"ver": "1.2",
              "assets": [
                {"id": 1, "title": {"text": "Title", "len": 90, "ext": {"t": 1}}},
                {"id": 2, "img": {"type": 3, "url": "https://img/main", "w": 1200, "h": 627}},
                {"id": 3, "img": {"type": 1, "url": "https://img/icon"}},
                {"id": 4, "data": {"type": 2, "value": "Description"}},
                {"id": 5, "data": {"type": 12, "value": "Install", "len": 15, "ext": {"d": "x"}}},
                {"id": 6, "data": {"type": 1, "value": "Brand"}}
              ],
              "link": {"url": "https://click?p=${'$'}{AUCTION_PRICE}", "clicktrackers": ["https://ct/1"]},
              "privacy": "https://privacy",
              "eventtrackers": [
                {"event": 1, "method": 1, "url": "https://et/imp?p=${'$'}{AUCTION_PRICE:B64}"},
                {"event": 1, "method": 2, "url": "https://et/js"},
                {"event": 3, "method": 1, "url": "https://et/mrc100"}
              ],
              "imptrackers": ["https://legacy/imp", "https://et/imp?p=MS4yNQ=="]}}
         """.trimIndent())},
         "nurl": "https://nurl?p=${'$'}{AUCTION_PRICE}", "burl": "https://burl",
         "ext": {"prebid": {"events": {"win": "https://win", "imp": "https://imp"}}}}
    """.trimIndent()

    @Test
    fun parsesTheNativeBid() {
        val ad = assertNotNull(PrebidNativeAd.create(LocalCache.save(nativeBid, 60)))
        assertEquals("Title", ad.title)
        assertEquals("Description", ad.description)
        assertEquals("Install", ad.callToAction)
        assertEquals("Brand", ad.sponsoredBy)
        assertEquals("https://img/main", ad.imageUrl)
        assertEquals("https://img/icon", ad.iconUrl)
        assertEquals("https://click?p=1.25", ad.clickUrl)
        assertEquals("https://privacy", ad.privacyUrl)
        assertEquals("https://win", ad.winEvent)
        assertEquals("https://imp", ad.impEvent)
        // Image pixels for impressions only, price macros resolved ("1.25" in base64), duplicates dropped.
        assertEquals(listOf("https://et/imp?p=MS4yNQ==", "https://legacy/imp"), ad.impressionTrackers)
        assertEquals(listOf("https://ct/1"), ad.clickTrackers)
    }

    @Test
    fun assetsCanBeAddedAsOnAndroid() {
        val ad = assertNotNull(PrebidNativeAd.create(LocalCache.save(nativeBid, 60)))
        val titles = ad.titles.size
        ad.addTitle(NativeTitle("Second"))
        ad.addImage(NativeImage(3, "https://img/added"))
        ad.addData(NativeData(2, "Added"))
        assertEquals(titles + 1, ad.titles.size)
        assertEquals("Second", ad.titles.last().text)
        assertEquals("https://img/added", ad.images.last().url)
        assertEquals("Added", ad.dataList.last().value)
    }

    @Test
    fun keepsTheAssetDetailsAndEventTrackersOfTheResponse() {
        val ad = assertNotNull(PrebidNativeAd.create(LocalCache.save(nativeBid, 60)))
        val title = ad.titles.single()
        assertEquals(90, title.length)
        assertEquals(mapOf<String, Any?>("t" to 1L), title.ext)
        val main = ad.images.single { it.type == 3 }
        assertEquals(1200, main.width)
        assertEquals(627, main.height)
        assertNull(ad.images.single { it.type == 1 }.width)
        val cta = ad.dataList.single { it.type == 12 }
        assertEquals(15, cta.length)
        assertEquals(mapOf<String, Any?>("d" to "x"), cta.ext)
        val trackers = assertNotNull(ad.eventTrackers)
        assertEquals(3, trackers.size)
        assertEquals(listOf(1, 1, 3), trackers.map { it.event })
        assertEquals("https://et/js", trackers[1].url)
    }

    @Test
    fun keepsTheNativeMarkupAsSent() {
        val ad = assertNotNull(PrebidNativeAd.create(LocalCache.save(nativeBid, 60)))
        val markup = assertNotNull(ad.nativeAdMarkup)
        assertEquals("1.2", markup.version)
        val assets = assertNotNull(markup.assets)
        assertEquals(listOf(1, 2, 3, 4, 5, 6), assets.map { it.id })
        assertEquals("Title", assets[0].title?.text)
        assertEquals(1200, assets[1].img?.width)
        assertEquals("Install", assets[4].data?.value)
        assertNull(assets[0].img)
        // As sent: the price macros stay.
        assertEquals("https://click?p=${'$'}{AUCTION_PRICE}", markup.link?.url)
        assertEquals(listOf("https://ct/1"), markup.link?.clicktrackers)
        assertEquals(listOf("https://legacy/imp", "https://et/imp?p=MS4yNQ=="), markup.imptrackers)
        assertEquals(3, markup.eventtrackers?.size)
        assertEquals("https://privacy", markup.privacy)
    }

    @Test
    fun theNativeRequestObjectIsWhatTheAdUnitSends() {
        val adUnit = NativeAdUnit("native").apply {
            nativeParameters.contextType = NativeParameters.ContextType.SOCIAL_CENTRIC
            addAsset(NativeTitleAsset(25, required = true))
            addEventTracker(NativeEventTracker(NativeEventTracker.EventType.IMPRESSION, listOf(NativeEventTracker.TrackingMethod.IMAGE)))
        }
        val obj = assertNotNull(adUnit.getNativeRequestObject())
        assertEquals(PrebidMobile.NATIVE_VERSION, obj["ver"])
        val request = PrebidJson.parseToJsonElement(obj["request"] as String).jsonObject
        assertEquals("2", request["context"].toString())
        assertEquals("""[{"required":1,"title":{"len":25}}]""", request["assets"].toString())
        assertEquals("""[{"event":1,"methods":[1]}]""", request["eventtrackers"].toString())
    }

    @Test
    fun readsNativeMarkupWithOrWithoutItsWrapper() {
        val json = """{"ver": "1.2", "assetsurl": "https://assets", "dcourl": "https://dco", "jstracker": "<script/>",
            "assets": [{"id": 7, "required": 1, "link": {"url": "https://a", "fallback": "https://f", "ext": {"k": "v"}}, "ext": {"e": true}}],
            "ext": {"x": 1}}"""
        for (text in listOf(json, """{"native": $json}""")) {
            val markup = assertNotNull(NativeAdMarkup.fromJson(text))
            assertEquals("https://assets", markup.assetsurl)
            assertEquals("https://dco", markup.dcourl)
            assertEquals("<script/>", markup.jstracker)
            assertEquals(mapOf<String, Any?>("x" to 1L), markup.ext)
            val asset = assertNotNull(markup.assets).single()
            assertEquals(7, asset.id)
            assertEquals(1, asset.required)
            assertEquals("https://f", asset.link?.fallback)
            assertEquals(mapOf<String, Any?>("k" to "v"), asset.link?.ext)
            assertEquals(mapOf<String, Any?>("e" to true), asset.ext)
        }
        assertNull(NativeAdMarkup.fromJson(null))
        assertNull(NativeAdMarkup.fromJson(""))
        assertNull(NativeAdMarkup.fromJson("[1]"))
        assertNull(NativeAdMarkup.fromJson("{"))
    }

    @Test
    fun nothingToReadWhenTheCacheIdIsUnknownOrTheBidIsNotNative() {
        assertNull(PrebidNativeAd.create("Prebid_missing"))
        assertNull(PrebidNativeAd.create(LocalCache.save("""{"adm": "<div/>"}""", 60)))
    }

    @Test
    fun creatingTheAdSendsItsWinNotice() = runTest {
        assertNotNull(PrebidNativeAd.create(LocalCache.save(nativeBid, 60)))
        eventually { firedGets().size == 2 }
        quietly()
        assertEquals(listOf("https://nurl?p=1.25", "https://win"), firedGets().sorted(), "as iOS NativeAd.create")
    }

    /** The ad, without the win notice [PrebidNativeAd.create] sends. */
    private suspend fun createdAd(seconds: Int = 60): PrebidNativeAd {
        val ad = assertNotNull(PrebidNativeAd.create(LocalCache.save(nativeBid, seconds)))
        eventually { firedGets().size == 2 }
        platform.http.clear()
        return ad
    }

    @Test
    fun impressionFiresOnceAfterASecondHalfOnScreen() = runTest {
        val ad = createdAd()
        val events = mutableListOf<String>()
        val container = FakeView(exposure = 0.4)
        val button = FakeView()

        assertTrue(ad.register(container, listOf(button), recorder(events)))
        withContext(Dispatchers.Default) { delay(1_300) }
        assertTrue(firedGets().isEmpty(), "40% visible is not enough")

        // A native ad counts whether or not its window has focus, as in the native SDKs.
        views.focused = false
        container.exposure = 0.6
        eventually { "impression" in events }
        views.focused = true
        quietly()
        assertEquals(listOf("https://et/imp?p=MS4yNQ==", "https://legacy/imp", "https://burl", "https://imp").sorted(), firedGets().sorted())
        assertEquals(listOf("impression"), events)
        ad.unregisterView()
    }

    @Test
    fun clickOpensTheLinkAndFiresClickTrackers() = runTest {
        val ad = createdAd()
        val events = mutableListOf<String>()
        val container = FakeView(exposure = 0.0)
        val button = FakeView()
        ad.register(container, listOf(button), recorder(events))

        withContext(Dispatchers.Default) { button.clickAction!!.invoke() }

        assertEquals(listOf("https://click?p=1.25"), views.opened)
        assertEquals(listOf("click"), events)
        eventually { firedGets() == listOf("https://ct/1") }

        ad.unregisterView()
        assertNull(button.clickAction)
        assertNull(container.clickAction)
    }

    @Test
    fun expiredAdCanNotBeRegistered() = runTest {
        val ad = assertNotNull(PrebidNativeAd.create(LocalCache.save(nativeBid, 1)))
        val events = mutableListOf<String>()
        assertTrue(ad.register(FakeView(exposure = 0.0), listOf(FakeView()), recorder(events)))

        eventually { ad.isExpired }
        assertEquals(listOf("expired"), events)
        assertFalse(ad.register(FakeView(), listOf(FakeView()), recorder(events)))
    }

    @Test
    fun exposureFromTheAppDrivesTheImpressionAndTapsGoThroughPerformClick() = runTest {
        // An ad drawn without views of its own (Compose) reports how much of it is on screen.
        val ad = createdAd()
        val events = mutableListOf<String>()
        var shown = 0.4
        assertTrue(ad.registerExposure({ shown }, recorder(events)))
        withContext(Dispatchers.Default) { delay(1_300) }
        assertTrue(firedGets().isEmpty(), "40% visible is not enough")

        shown = 0.5
        eventually { "impression" in events }
        quietly()
        assertEquals(listOf("https://et/imp?p=MS4yNQ==", "https://legacy/imp", "https://burl", "https://imp").sorted(), firedGets().sorted())
        platform.http.clear()

        assertTrue(withContext(PrebidMobile.callbackDispatcher) { ad.performClick() })
        assertEquals(listOf("https://click?p=1.25"), views.opened)
        eventually { firedGets() == listOf("https://ct/1") }
        assertEquals(listOf("impression", "click"), events)
        ad.unregisterView()
    }

    @Test
    fun expiredAdTakesNoExposureAndNoClick() = runTest {
        val ad = assertNotNull(PrebidNativeAd.create(LocalCache.save(nativeBid, 1)))
        val events = mutableListOf<String>()
        assertTrue(ad.registerExposure({ 0.0 }, recorder(events)))
        eventually { "expired" in events }
        assertTrue(ad.isExpired)
        assertFalse(ad.registerExposure({ 1.0 }, recorder(events)))
        assertFalse(ad.performClick())
        assertTrue(views.opened.isEmpty())
    }

    private fun recorder(events: MutableList<String>) = object : PrebidNativeAdEventListener {
        override fun onAdClicked() { events += "click" }
        override fun onAdImpression() { events += "impression" }
        override fun onAdExpired() { events += "expired" }
    }

    // endregion
}

private fun get(url: String) = org.prebid.mobile.internal.HttpRequest(url, "GET", emptyMap(), null, 1000)
