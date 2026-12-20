package org.prebid.mobile

import kotlin.concurrent.Volatile
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.prebid.mobile.events.AdEventType
import org.prebid.mobile.internal.AdFormat
import org.prebid.mobile.internal.AdUnitConfig
import org.prebid.mobile.internal.Bid
import org.prebid.mobile.internal.BidRequestBuilder
import org.prebid.mobile.internal.Box
import org.prebid.mobile.internal.HttpResponse
import org.prebid.mobile.internal.PrebidJson
import org.prebid.mobile.internal.RequestEnvironment
import org.prebid.mobile.internal.ViewExposure
import org.prebid.mobile.internal.platformIsIos
import org.prebid.mobile.internal.rendering.CloseMode
import org.prebid.mobile.internal.rendering.ClosePosition
import org.prebid.mobile.internal.rendering.CreativeHtml
import org.prebid.mobile.internal.rendering.CreativeSurface
import org.prebid.mobile.internal.rendering.DEFAULT_MRAID_SUPPORTS
import org.prebid.mobile.internal.rendering.DisplayCallbacks
import org.prebid.mobile.internal.rendering.DisplaySession
import org.prebid.mobile.internal.rendering.FullScreenHost
import org.prebid.mobile.internal.rendering.MraidCalendarEvent
import org.prebid.mobile.internal.rendering.MraidController
import org.prebid.mobile.internal.rendering.MraidDateTime
import org.prebid.mobile.internal.rendering.MraidDevice
import org.prebid.mobile.internal.rendering.MraidEnvironment
import org.prebid.mobile.internal.rendering.MraidHost
import org.prebid.mobile.internal.rendering.MraidLocation
import org.prebid.mobile.internal.rendering.MraidMetrics
import org.prebid.mobile.internal.rendering.MraidOrientation
import org.prebid.mobile.internal.rendering.MraidPlacement
import org.prebid.mobile.internal.rendering.MraidRect
import org.prebid.mobile.internal.rendering.MraidState
import org.prebid.mobile.internal.rendering.OrientationLock
import org.prebid.mobile.internal.rendering.RenderableAd
import org.prebid.mobile.internal.rendering.ResizeRequest
import org.prebid.mobile.internal.rendering.TwoPartPage
import org.prebid.mobile.internal.rendering.WinNotifier
import org.prebid.mobile.internal.rendering.utcStamp
import org.prebid.mobile.internal.video.PlayerState
import org.prebid.mobile.internal.video.VideoPlayer

class RenderingTest {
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

    private fun gets() = http.requests.filter { it.method == "GET" }.map { it.url }

    private fun JsonObject.at(vararg keys: String): Any? {
        var current: Any? = this
        for (key in keys) current = when (current) {
            is JsonObject -> current[key]
            is JsonArray -> current.getOrNull(key.toInt())
            else -> return null
        }
        return (current as? JsonPrimitive)?.content ?: current
    }

    // region request

    @Test
    fun renderingRequestDiffersFromTheOriginalApi() = runTest {
        val env = RequestEnvironment.collect(platform)
        val rendering = AdUnitConfig("c", mutableSetOf(AdFormat.BANNER)).apply { isOriginalAdUnit = false; sizes += AdSize(320, 50) }
        val request = BidRequestBuilder.build(rendering, env)
        assertEquals("prebid-mobile", request.at("imp", "0", "displaymanager"))
        assertEquals(PrebidMobile.prebidMobileVersion, request.at("imp", "0", "displaymanagerver"))
        assertEquals("[3,5,6,7]", request.at("imp", "0", "banner", "api").toString())
        assertNull(request.at("ext", "prebid", "cache"), "the SDK renders from the response, not from Prebid Cache")
        assertEquals("{}", request.at("ext", "prebid", "targeting").toString())

        val original = BidRequestBuilder.build(BannerAdUnit("c", 320, 50).config, env)
        assertNull(original.at("imp", "0", "displaymanager"))
        assertNull(original.at("imp", "0", "banner", "api"))
        assertNotNull(original.at("ext", "prebid", "cache"))
    }

    // endregion
    // region win notifier and creative

    private fun bid(adm: String?, extra: String = "") = Bid.parse(
        PrebidJson.parseToJsonElement(
            """{"id":"b","impid":"i","price":1.5,${if (adm != null) "\"adm\":${PrebidJson.encodeToString(JsonPrimitive.serializer(), JsonPrimitive(adm))}," else ""}
               "nurl":"https://nurl","burl":"https://burl","w":300,"h":250 $extra,
               "ext":{"prebid":{"type":"banner","targeting":{"hb_pb":"1.50","hb_bidder":"a","hb_cache_id":"cid","hb_uuid":"uid",
                 "hb_cache_host":"cache.example.com","hb_cache_path":"/cache"},"events":{"win":"https://win","imp":"https://imp"}}}}""",
        ) as JsonObject,
    )

    @Test
    fun winNotifierCallsCacheNurlAndWinInOrder() = runTest {
        assertEquals("<div>ad</div>", WinNotifier.notifyWin(bid("<div>ad</div>")))
        eventually { gets().size == 4 }
        assertEquals(
            setOf("https://cache.example.com/cache?uuid=cid", "https://cache.example.com/cache?uuid=uid", "https://nurl", "https://win"),
            gets().toSet(),
        )
    }

    @Test
    fun bidWithoutAdmTakesItFromTheFirstAnswer() = runTest {
        http.respond = { request ->
            when (request.url) {
                "https://cache.example.com/cache?uuid=cid" -> HttpResponse(200, """{"adm":"<b>from cache</b>"}""")
                else -> HttpResponse(200, "plain")
            }
        }
        assertEquals("<b>from cache</b>", WinNotifier.notifyWin(bid(null)))

        http.respond = { HttpResponse(if (it.url == "https://nurl") 200 else 404, "<i>from nurl</i>") }
        assertEquals("<i>from nurl</i>", WinNotifier.notifyWin(bid(null)))
    }

    @Test
    fun creativeHtmlGetsMraidAhead() {
        val fragment = CreativeHtml.wrap("""<script src="mraid.js"></script><div>ad</div>""")
        assertTrue(fragment.startsWith("<!DOCTYPE html><html><head><script"))
        assertTrue("window.__prebidMraid" in fragment)
        assertFalse("src=\"mraid.js\"" in fragment)
        assertTrue(fragment.endsWith("<div>ad</div></body></html>"))

        val document = CreativeHtml.wrap("<html><head><title>t</title></head><body>x</body></html>")
        assertTrue(document.startsWith("<html><head><script"))
        assertTrue(document.endsWith("<title>t</title></head><body>x</body></html>"))
    }

    // endregion
    // region MRAID

    private class FakeHost : MraidHost {
        val scripts = mutableListOf<String>()
        val calls = mutableListOf<String>()
        var metrics = MraidMetrics(
            screen = MraidRect(0, 0, 400, 800), maxSize = MraidRect(0, 20, 400, 780),
            defaultPosition = MraidRect(40, 700, 320, 50), currentPosition = MraidRect(40, 700, 320, 50),
        )
        override fun evaluate(script: String) { scripts += script }
        override fun metrics() = metrics
        override fun open(url: String) { calls += "open $url" }
        var playsVideo = true
        override fun playVideo(url: String): Boolean { calls += "playVideo $url"; return playsVideo }
        var pictureFailure: String? = null
        override fun storePicture(url: String, onFailed: (String) -> Unit): Boolean {
            calls += "storePicture $url"
            pictureFailure?.let(onFailed)
            return true
        }
        val calendarEvents = mutableListOf<MraidCalendarEvent>()
        override fun createCalendarEvent(event: MraidCalendarEvent): Boolean { calendarEvents += event; return true }
        var device = MraidDevice(DEFAULT_MRAID_SUPPORTS, orientationLocked = false, location = null)
        override fun expand(url: String?): Boolean { calls += if (url == null) "expand" else "expand $url"; return true }
        override fun resize(frame: MraidRect, closePosition: ClosePosition): Boolean { calls += "resize $frame"; return true }
        override fun collapse() { calls += "collapse" }
        override fun lockOrientation(lock: OrientationLock?) { calls += "orientation $lock" }
        override fun closeAd() { calls += "closeAd" }
        override fun unloadAd(loaded: Boolean) { calls += "unload $loaded" }
        override fun device() = device
        fun errors() = scripts.filter { ".error(" in it }
    }

    @Test
    fun mraidStartsWithTheEnvironmentAndReady() {
        val host = FakeHost()
        val mraid = MraidController(MraidPlacement.INLINE, host)
        mraid.onViewableChanged(true)
        assertTrue(host.scripts.isEmpty(), "nothing before the page loaded")

        mraid.onPageLoaded()
        val setup = host.scripts.single()
        assertTrue("setPlacementType('inline')" in setup)
        assertTrue("setMaxSize({width:400,height:780})" in setup)
        assertTrue("setDefaultPosition({x:40,y:700,width:320,height:50})" in setup)
        assertTrue(setup.indexOf("setState('default')") < setup.indexOf("b.ready()"))
        assertEquals(MraidState.DEFAULT, mraid.state)

        mraid.onViewableChanged(true)
        mraid.onViewableChanged(true)
        assertEquals(1, host.scripts.count { "setViewable(true)" in it })
    }

    @Test
    fun mraid3EnvironmentAtLoad() {
        val host = FakeHost()
        MraidController(MraidPlacement.INLINE, host).onPageLoaded()
        val setup = host.scripts.single()
        assertTrue("setSupports({sms:false,tel:false,calendar:false,storePicture:false,inlineVideo:true,location:false,vpaid:false})" in setup)
        assertTrue("setAppOrientation({orientation:'portrait',locked:false})" in setup)
        assertTrue("setLocation(null)" in setup)

        val located = FakeHost().apply {
            device = MraidDevice(DEFAULT_MRAID_SUPPORTS, orientationLocked = true, location = MraidLocation(52.5, 13.4, 12.0, 1_700_000_000))
        }
        MraidController(MraidPlacement.INLINE, located).onPageLoaded()
        val withLocation = located.scripts.single()
        assertTrue("setLocation({lat:52.5,lon:13.4,type:1,accuracy:12.0,lastfix:1700000000,ipservice:''})" in withLocation)
        assertTrue("locked:true" in withLocation)
    }

    @Test
    fun mraid3ExposureAndVolume() {
        val host = FakeHost()
        val mraid = MraidController(MraidPlacement.INLINE, host)
        val half = ViewExposure(0.5, Box(0.0, 0.0, 320.0, 25.0), emptyList())
        mraid.onExposureChanged(half)
        mraid.onVolumeChanged(40.0)
        assertTrue(host.scripts.isEmpty(), "nothing before the page loaded")

        mraid.onPageLoaded()
        mraid.onExposureChanged(half)
        mraid.onExposureChanged(half)
        val covered = ViewExposure(0.25, Box(0.0, 0.0, 320.0, 50.0), listOf(Box(0.0, 0.0, 240.0, 50.0)))
        mraid.onExposureChanged(covered)
        val exposures = host.scripts.filter { "setExposure" in it }
        assertEquals(2, exposures.size, "sent on change only")
        assertTrue("{exposedPercentage:50.0,visibleRectangle:{x:0.0,y:0.0,width:320.0,height:25.0},occlusionRectangles:null}" in exposures[0])
        assertTrue("occlusionRectangles:[{x:0.0,y:0.0,width:240.0,height:50.0}]" in exposures[1])

        mraid.onVolumeChanged(null)
        mraid.onVolumeChanged(null)
        mraid.onVolumeChanged(62.5)
        assertEquals(listOf("setVolume(null)", "setVolume(62.5)"), host.scripts.filter { "setVolume" in it }.map { it.substringAfter("__prebidMraid.").removeSuffix(";") })
    }

    @Test
    fun mraid3Unload() {
        val loading = FakeHost()
        MraidController(MraidPlacement.INLINE, loading).onMessage("""{"command":"unload"}""")
        assertEquals(listOf("unload false"), loading.calls, "before the page loaded: the ad fails")

        val inline = FakeHost()
        val mraid = MraidController(MraidPlacement.INLINE, inline).apply { onPageLoaded() }
        mraid.onMessage("""{"command":"expand","args":{}}""")
        mraid.onMessage("""{"command":"unload"}""")
        assertEquals(listOf("expand", "collapse", "unload true"), inline.calls)
        assertEquals(MraidState.DEFAULT, mraid.state)

        val interstitial = FakeHost()
        MraidController(MraidPlacement.INTERSTITIAL, interstitial).apply { onPageLoaded() }.onMessage("""{"command":"unload"}""")
        assertEquals(listOf("closeAd"), interstitial.calls)
    }

    @Test
    fun mraidEnvComesFromTheLastRequest() {
        MraidEnvironment.update(appId = "com.example.app", ifa = "ifa-123", limitAdTracking = false)
        val html = CreativeHtml.wrap("<div>ad</div>")
        val env = html.substringAfter("window.MRAID_ENV={").substringBefore("};")
        assertTrue(env.startsWith("version:'3.0',sdk:'prebid-mobile-sdk"), env)
        assertTrue("sdkVersion:\"${PrebidMobile.prebidMobileVersion}\"" in env, env)
        assertTrue("appId:\"com.example.app\",ifa:\"ifa-123\",limitAdTracking:false,coppa:false" in env, env)
        assertTrue(html.indexOf("window.MRAID_ENV") < html.indexOf("window.__prebidMraid"), "set before mraid.js")

        MraidEnvironment.update(appId = null, ifa = null, limitAdTracking = true)
        assertTrue("ifa" !in CreativeHtml.wrap("x").substringAfter("MRAID_ENV").substringBefore("};"), "no IFA without consent")
        MraidEnvironment.update(appId = null, ifa = null, limitAdTracking = false)
    }

    @Test
    fun mraidExpandCloseAndHide() {
        val host = FakeHost()
        val mraid = MraidController(MraidPlacement.INLINE, host).apply { onPageLoaded() }

        mraid.onMessage("""{"command":"open","args":{"url":"https://click"}}""")
        mraid.onMessage("""{"command":"expand","args":{"url":null,"useCustomClose":true}}""")
        assertEquals(MraidState.EXPANDED, mraid.state)
        mraid.onMessage("""{"command":"expand","args":{}}""")
        assertEquals(1, host.errors().size, "already expanded")

        mraid.onMessage("""{"command":"close","args":{}}""")
        assertEquals(MraidState.DEFAULT, mraid.state)
        mraid.onMessage("""{"command":"close"}""")
        assertEquals(MraidState.HIDDEN, mraid.state)
        assertEquals(listOf("open https://click", "expand", "collapse", "closeAd"), host.calls)
        assertTrue(host.scripts.any { "setState('expanded')" in it })
        assertTrue(host.scripts.any { "setState('hidden')" in it })
    }

    @Test
    fun mraidTwoPartExpand() {
        val host = FakeHost()
        val mraid = MraidController(MraidPlacement.INLINE, host).apply { onPageLoaded() }
        mraid.onMessage("""{"command":"expand","args":{"url":" https://two-part/page "}}""")
        assertEquals(listOf("expand https://two-part/page"), host.calls)
        assertEquals(MraidState.EXPANDED, mraid.state, "the ad's own page is expanded too")
    }

    @Test
    fun resizeIsAModalOnIosOnly() = runTest {
        val events = mutableListOf<String>()
        val callbacks = object : DisplayCallbacks {
            override fun onLoaded() {}
            override fun onClicked() { events += "clicked" }
            override fun onClosed() { events += "closed" }
            override fun onFailed(message: String) {}
            override fun onResized() { events += "resized" }
            override fun onModalDismissed() { events += "dismissed" }
        }
        val session = DisplaySession(RenderableAd("<div>ad</div>", 320, 50, emptyList(), null), MraidPlacement.INLINE, callbacks)
        withContext(PrebidMobile.callbackDispatcher) {
            session.start(FakeCreativeSurface(session, exposure = 1.0))
            session.onPageLoaded()
            val resize = """{"command":"resize","args":{"width":320,"height":100,"offsetX":0,"offsetY":100}}"""
            session.onMessage(resize)
            session.onMessage(resize)
            assertEquals(MraidState.RESIZED, session.mraid.state)
            session.onMessage("""{"command":"close"}""")
            assertEquals(MraidState.DEFAULT, session.mraid.state)
        }
        // The native iOS SDK presents a resized ad in a modal, once; the Android SDK reports nothing.
        assertEquals(if (platformIsIos) listOf("resized", "dismissed") else emptyList(), events)
    }

    @Test
    fun twoPartPageClosesBackToTheAd() = runTest {
        val events = mutableListOf<String>()
        val callbacks = object : DisplayCallbacks {
            override fun onLoaded() { events += "loaded" }
            override fun onClicked() { events += "clicked" }
            override fun onClosed() { events += "closed" }
            override fun onFailed(message: String) { events += "failed" }
            override fun onExpanded() { events += "expanded" }
            override fun onModalDismissed() { events += "dismissed" }
        }
        val session = DisplaySession(RenderableAd("<div>ad</div>", 320, 50, emptyList(), null), MraidPlacement.INLINE, callbacks)
        val surface = FakeCreativeSurface(session, exposure = 1.0)
        withContext(PrebidMobile.callbackDispatcher) {
            session.start(surface)
            session.onPageLoaded()
            session.onMessage("""{"command":"expand","args":{"url":"https://two-part/page"}}""")
            val page = assertNotNull(surface.twoPart)
            assertEquals("https://two-part/page", page.url)
            assertEquals(MraidState.EXPANDED, session.mraid.state)

            page.onPageLoaded()
            assertEquals(MraidState.EXPANDED, page.mraid.state)
            val setup = surface.twoPartScripts.first()
            assertTrue("setState('expanded')" in setup && "setPlacementType('inline')" in setup, setup)
            assertTrue(surface.twoPartScripts.any { "setViewable(true)" in it })
            page.onMessage("""{"command":"expand","args":{}}""")
            assertTrue(surface.twoPartScripts.any { ".error(" in it }, "already expanded")

            page.onMessage("""{"command":"close","args":{}}""")
            assertNull(surface.twoPart, "the second web view is gone")
            assertEquals(MraidState.DEFAULT, session.mraid.state)
            val scripts = surface.twoPartScripts.size
            page.onMessage("""{"command":"close","args":{}}""")
            assertEquals(scripts, surface.twoPartScripts.size, "nothing reaches a closed page")

            // Its unload removes the ad, as the native SDKs.
            session.onMessage("""{"command":"expand","args":{"url":"https://two-part/again"}}""")
            assertNotNull(surface.twoPart).apply { onPageLoaded() }.onMessage("""{"command":"unload"}""")
            assertNull(surface.twoPart)
            assertTrue(surface.hidden)
            session.destroy()
        }
        assertEquals(listOf("loaded", "expanded", "dismissed", "expanded", "dismissed"), events)
    }

    @Test
    fun mraidPlayVideo() {
        val host = FakeHost()
        val mraid = MraidController(MraidPlacement.INLINE, host)
        mraid.onMessage("""{"command":"playVideo","args":{"url":"https://video/early.mp4"}}""")
        assertEquals(1, host.errors().size, "not before the page loaded")
        mraid.onPageLoaded()
        mraid.onMessage("""{"command":"playVideo","args":{"url":" https://video/ad.mp4 "}}""")
        assertEquals(listOf("playVideo https://video/ad.mp4"), host.calls)
        assertEquals(MraidState.DEFAULT, mraid.state, "the video plays over the ad")

        mraid.onMessage("""{"command":"playVideo","args":{"url":"javascript:alert(1)"}}""")
        mraid.onMessage("""{"command":"playVideo","args":{"url":""}}""")
        host.playsVideo = false
        mraid.onMessage("""{"command":"playVideo","args":{"url":"https://video/again.mp4"}}""")
        assertEquals(4, host.errors().size)
        assertTrue(host.errors().all { "'playVideo'" in it }, host.errors().joinToString())

        host.playsVideo = true
        mraid.onMessage("""{"command":"expand","args":{}}""")
        mraid.onMessage("""{"command":"playVideo","args":{"url":"https://video/expanded.mp4"}}""")
        assertEquals("playVideo https://video/expanded.mp4", host.calls.last())
        assertEquals(MraidState.EXPANDED, mraid.state)
    }

    @Test
    fun mraidStorePictureAndCalendarOnlyWhereSupported() {
        val host = FakeHost()
        val mraid = MraidController(MraidPlacement.INLINE, host)
        mraid.onPageLoaded()
        mraid.onMessage("""{"command":"storePicture","args":{"url":"https://img/a.png"}}""")
        mraid.onMessage("""{"command":"createCalendarEvent","args":{"event":{"description":"Launch"}}}""")
        assertEquals(listOf("'storePicture'", "'createCalendarEvent'"), host.errors().map { it.substringAfterLast(",").substringBefore(")") })
        assertTrue(host.calls.isEmpty() && host.calendarEvents.isEmpty(), "unsupported: nothing asked of the platform")

        host.device = host.device.copy(supports = DEFAULT_MRAID_SUPPORTS + mapOf("calendar" to true, "storePicture" to true))
        host.scripts.clear()
        mraid.onMessage("""{"command":"storePicture","args":{"url":" https://img/a.png "}}""")
        mraid.onMessage("""{"command":"storePicture","args":{"url":"file:///etc/passwd"}}""")
        host.pictureFailure = "The user did not save the picture"
        mraid.onMessage("""{"command":"storePicture","args":{"url":"https://img/b.png"}}""")
        assertEquals(listOf("storePicture https://img/a.png", "storePicture https://img/b.png"), host.calls)
        assertEquals(2, host.errors().size)
        assertTrue("The user did not save the picture" in host.errors().last())

        host.scripts.clear()
        mraid.onMessage("""{"command":"createCalendarEvent","args":{"event":{"description":"Launch","start":"2026-12-24T19:00+01:00"}}}""")
        mraid.onMessage("""{"command":"createCalendarEvent","args":{}}""")
        assertEquals("Launch", host.calendarEvents.single().description)
        assertEquals(1, host.errors().size)
        assertEquals(MraidState.DEFAULT, mraid.state)
    }

    @Test
    fun orientationPropertiesHoldOnlyAFullScreenAd() {
        fun props(allow: Boolean, force: String) =
            """{"command":"setOrientationProperties","args":{"allowOrientationChange":$allow,"forceOrientation":"$force"}}"""

        val host = FakeHost()
        val mraid = MraidController(MraidPlacement.INLINE, host)
        mraid.onMessage(props(true, "landscape"))
        mraid.onPageLoaded()
        assertTrue(host.calls.isEmpty(), "an inline ad keeps them for when it expands")

        mraid.onMessage("""{"command":"expand","args":{}}""")
        mraid.onMessage(props(true, "portrait"))
        mraid.onMessage(props(false, "none"))
        mraid.onMessage(props(true, "none"))
        mraid.onMessage(props(false, "sideways"))
        mraid.onMessage("""{"command":"close","args":{}}""")
        mraid.onMessage(props(true, "landscape"))
        assertEquals(
            listOf("expand", "orientation LANDSCAPE", "orientation PORTRAIT", "orientation CURRENT", "orientation null", "orientation CURRENT", "collapse"),
            host.calls,
        )
        assertTrue(host.errors().isEmpty())

        // An interstitial is full screen once loaded, with what it set while it loaded.
        val full = FakeHost()
        val interstitial = MraidController(MraidPlacement.INTERSTITIAL, full)
        interstitial.onMessage(props(true, "portrait"))
        interstitial.onPageLoaded()
        interstitial.onMessage(props(true, "none"))
        interstitial.onMessage("""{"command":"close","args":{}}""")
        interstitial.onMessage(props(true, "landscape"))
        assertEquals(listOf("orientation PORTRAIT", "orientation null", "closeAd"), full.calls)

        // The page of a two-part expand is expanded from the start; without properties, the ad's lock stays.
        val page = FakeHost()
        MraidController(MraidPlacement.INLINE, page, startState = MraidState.EXPANDED).onPageLoaded()
        assertTrue(page.calls.isEmpty())
        assertEquals(MraidOrientation(true, "none"), MraidOrientation.parse(JsonObject(emptyMap())))
    }

    @Test
    fun calendarEventsAreReadAsAndroidReadsThem() {
        val event = MraidCalendarEvent.parse(
            PrebidJson.parseToJsonElement(
                """{"description":"Launch party","location":"Berlin","summary":"Launch","start":"2026-12-24T19:00:00.5+01:00",
                  "end":"2026-12-24T21:00Z","reminder":"-3600000",
                  "recurrence":{"frequency":"monthly","interval":"2","daysInWeek":[1,"3"],"weeksInMonth":[2],"monthsInYear":[1,6,13],
                    "expires":"2027-06-30T00:00:00Z"}}""",
            ).jsonObject,
        )
        val resolved = event.resolve(nowMillis = 0) { 0 }
        assertEquals("Launch", resolved.title)
        assertEquals("Launch party", resolved.notes)
        assertEquals("Berlin", resolved.location)
        assertEquals(1_798_135_200_500L, resolved.startMillis, "19:00:00.5 at +01:00 is 18:00:00.5 UTC")
        assertEquals(1_798_146_000_000L, resolved.endMillis)
        assertEquals(-3_600_000L, resolved.alarmOffsetMillis)
        assertEquals("FREQ=MONTHLY;INTERVAL=2;BYDAY=2MO,2WE;BYMONTH=1,6;UNTIL=20270630T000000Z", resolved.rrule)

        // Local times use the device's zone; no end is 30 minutes; no start is now; a date is midnight.
        val local = MraidCalendarEvent.parse(PrebidJson.parseToJsonElement("""{"description":"x","start":"2026-01-01 10:00"}""").jsonObject)
        val inBerlin = local.resolve(nowMillis = 0) { 3_600_000 }
        assertEquals(1_767_258_000_000L, inBerlin.startMillis)
        assertEquals(inBerlin.startMillis + 30 * 60_000L, inBerlin.endMillis)
        assertEquals("x", inBerlin.title, "the description when there is no summary")
        val noStart = MraidCalendarEvent.parse(PrebidJson.parseToJsonElement("""{"start":"soon","reminder":"2026-01-01"}""").jsonObject)
        assertEquals(42L, noStart.resolve(nowMillis = 42) { 0 }.startMillis)
        assertEquals(1_767_225_600_000L - 42, noStart.resolve(nowMillis = 42) { 0 }.alarmOffsetMillis)
        assertNull(noStart.recurrence)
        assertNull(MraidDateTime.parse("2026-13-01"))
        assertEquals("19700101T000000Z", utcStamp(0))
        assertEquals("19691231T235959Z", utcStamp(-1000))
    }

    @Test
    fun playVideoIsAClickThatClosesBackToTheAd() = runTest {
        val events = mutableListOf<String>()
        val callbacks = object : DisplayCallbacks {
            override fun onLoaded() { events += "loaded" }
            override fun onClicked() { events += "clicked" }
            override fun onClosed() { events += "closed" }
            override fun onFailed(message: String) { events += "failed" }
            override fun onExpanded() { events += "expanded" }
            override fun onModalDismissed() { events += "dismissed" }
        }
        val session = DisplaySession(RenderableAd("<div>ad</div>", 320, 50, emptyList(), null), MraidPlacement.INLINE, callbacks)
        val surface = FakeCreativeSurface(session, exposure = 1.0)
        withContext(PrebidMobile.callbackDispatcher) {
            session.start(surface)
            session.onPageLoaded()
            session.onMessage("""{"command":"playVideo","args":{"url":"https://video/ad.mp4"}}""")
            assertEquals(listOf("https://video/ad.mp4"), platform.views.videos.map { it.first })
            platform.views.closeVideos()
            assertEquals(MraidState.DEFAULT, session.mraid.state)
            assertFalse(surface.hidden)
            session.destroy()
        }
        // The native iOS SDK reports the player closed, as a modal; the Android SDK reports nothing.
        assertEquals(listOf("loaded", "clicked") + if (platformIsIos) listOf("dismissed") else emptyList(), events)
    }

    @Test
    fun mraidRefusesWhatIsNotSupported() {
        val host = FakeHost()
        val interstitial = MraidController(MraidPlacement.INTERSTITIAL, host).apply { onPageLoaded() }
        interstitial.onMessage("""{"command":"expand","args":{}}""")
        interstitial.onMessage("""{"command":"resize","args":{"width":100,"height":100}}""")
        val inline = MraidController(MraidPlacement.INLINE, host).apply { onPageLoaded() }
        inline.onMessage("""{"command":"expand","args":{"url":"javascript:alert(1)"}}""")
        inline.onMessage("""{"command":"storePicture","args":{}}""")
        inline.onMessage("not json")
        assertEquals(4, host.errors().size)
        assertTrue(host.calls.isEmpty())
        assertEquals(MraidState.DEFAULT, inline.state)
    }

    @Test
    fun mraidResize() {
        val host = FakeHost()
        val mraid = MraidController(MraidPlacement.INLINE, host).apply { onPageLoaded() }
        mraid.onMessage("""{"command":"resize","args":{"width":320,"height":200,"offsetX":0,"offsetY":-150,"customClosePosition":"top-right","allowOffscreen":true}}""")
        assertEquals(MraidState.RESIZED, mraid.state)
        assertEquals("resize ${MraidRect(40, 550, 320, 200)}", host.calls.single())
        mraid.onMessage("""{"command":"close"}""")
        assertEquals(MraidState.DEFAULT, mraid.state)
    }

    @Test
    fun resizeFrameKeepsTheCloseRegionOnScreen() {
        val metrics = FakeHost().metrics
        fun frame(w: Int, h: Int, x: Int, y: Int, offscreen: Boolean, close: ClosePosition = ClosePosition.TOP_RIGHT) =
            MraidController.resizeFrame(ResizeRequest(w, h, x, y, close, offscreen), metrics)

        // Pushed back on screen when off-screen isn't allowed.
        assertEquals(MraidRect(80, 580, 320, 200), frame(320, 200, 100, -120, offscreen = false))
        assertNull(frame(500, 200, 0, 0, offscreen = false), "bigger than the max size")
        // Off screen is allowed, but not for the close region.
        assertEquals(MraidRect(-100, 700, 320, 50), frame(320, 50, -140, 0, offscreen = true))
        assertNull(frame(320, 50, -140, 0, offscreen = true, close = ClosePosition.TOP_LEFT))
    }

    // endregion
    // region banner and interstitial

    private class FakeSurface(val session: DisplaySession) : CreativeSurface {
        val view = FakeView(exposure = 0.0)
        var html: String? = null
        var destroyed = false
        var hidden = false
        override val webView: Any get() = view
        override fun load(html: String) { this.html = html }
        override fun evaluate(script: String) {}
        override fun metrics() = FakeHost().metrics
        override fun expand(twoPart: TwoPartPage?) = true
        override fun resize(frame: MraidRect, closePosition: ClosePosition) = true
        override fun collapse() {}
        override fun hide() { hidden = true }
            override fun destroy() { destroyed = true }
    }

    private class Events : BannerViewListener, InterstitialAdUnitListener {
        val all = mutableListOf<String>()
        override fun onAdLoaded() { all += "loaded" }
        override fun onAdDisplayed() { all += "displayed" }
        override fun onAdFailed(error: PrebidAdError) { all += "failed ${error.resultCode}" }
        override fun onAdClicked() { all += "clicked" }
        override fun onAdClosed() { all += "closed" }
    }

    private class ExpiringEvents : BannerViewListener, InterstitialAdUnitListener, AdExpirationListener {
        // Written on the callback thread, read by the test: a new list each time, so reading never races a write.
        @Volatile var all: List<String> = emptyList()
        override fun onAdLoaded() { all += "loaded" }
        override fun onAdDisplayed() { all += "displayed" }
        override fun onAdFailed(error: PrebidAdError) { all += "failed ${error.resultCode}" }
        override fun onAdClicked() { all += "clicked" }
        override fun onAdClosed() { all += "closed" }
        override fun onAdExpired() { all += "expired" }
    }

    private fun auction(type: String = "banner", adm: String = "<div>creative</div>", exp: Int? = null) = auctionResponse(
        "appnexus" to listOf(
            bidJson(1.0, "appnexus", winner = true, cacheId = null, type = type, exp = exp)
                .replace("\"adm\": \"<div/>\"", "\"adm\": ${PrebidJson.encodeToString(JsonPrimitive.serializer(), JsonPrimitive(adm))}")
                .replace("\"nurl\":", "\"burl\": \"https://burl\", \"nurl\":"),
        ),
    )

    private class FakeBannerUi : BannerUi {
        val surfaces = mutableListOf<FakeSurface>()
        var shown: FakeSurface? = null
        override val container: Any = FakeView()
        override fun createSurface(session: DisplaySession) = FakeSurface(session).also { surfaces += it }
        override fun show(surface: CreativeSurface) { shown = surface as FakeSurface }
        override fun createPlayer(url: String) = FakePlayer(url)
        override fun showVideo(player: VideoPlayer, muted: Boolean, host: InlineVideoHost) {}
        override fun setMuted(muted: Boolean) {}
        var pluginView: PlatformView? = null
        override fun showPluginView(view: PlatformView) { pluginView = view }
    }

    /** Opens a [FakeScreen] at once. */
    private class FakeInterstitialUi : InterstitialUi {
        override val context: PlatformContext? get() = null
        val players = mutableListOf<FakePlayer>()
        val screens = mutableListOf<FakeScreen>()
        override fun createPlayer(url: String) = FakePlayer(url).also { players += it; it.state = PlayerState.READY }
        override fun present(presenter: Any?, host: FullScreenHost): Boolean {
            screens += FakeScreen().also { it.host = host; host.onScreenReady(it) }
            return true
        }
    }

    @Test
    fun bannerLoadsShowsTracksAndReportsClicks() = runTest {
        http.respond = { if (it.method == "POST") HttpResponse(200, auction()) else HttpResponse(200, "") }
        val ui = FakeBannerUi()
        val events = Events()
        val banner = BannerController("config", AdSize(320, 50), ui).apply { listener = events; refreshIntervalSeconds = 0 }

        banner.loadAd()
        eventually { ui.surfaces.isNotEmpty() }
        val surface = ui.surfaces.single()
        assertTrue(surface.html!!.endsWith("<div>creative</div></body></html>"))
        assertNull(ui.shown, "shown once the page loaded")

        withContext(PrebidMobile.callbackDispatcher) { surface.session.onPageLoaded() }
        assertEquals(surface, ui.shown)
        assertEquals(listOf("loaded", "displayed"), events.all)
        // Win notices are sent before display; nothing else until the creative is on screen.
        eventually { gets().toSet() == setOf("https://nurl/appnexus", "https://win/appnexus") }

        surface.view.exposure = 0.3
        eventually { "https://burl" in gets() && "https://imp/appnexus" in gets() }

        withContext(PrebidMobile.callbackDispatcher) { surface.session.onLinkClicked("https://landing") }
        assertEquals(listOf("https://landing"), platform.views.opened)
        assertEquals("clicked", events.all.last())

        // As the native SDKs: a web page opens in the in-app browser, and closing it closes the banner's modal.
        platform.views.inAppBrowser = true
        withContext(PrebidMobile.callbackDispatcher) { surface.session.onLinkClicked("https://landing/2") }
        assertEquals(listOf("https://landing/2"), platform.views.browsers.map { it.first })
        withContext(PrebidMobile.callbackDispatcher) { platform.views.closeBrowsers() }
        assertEquals(listOf("clicked", "closed"), events.all.takeLast(2))
        // Any other link leaves the app.
        withContext(PrebidMobile.callbackDispatcher) { surface.session.onLinkClicked("market://details?id=x") }
        assertEquals("market://details?id=x", platform.views.opened.last())
        platform.views.inAppBrowser = false

        withContext(PrebidMobile.callbackDispatcher) { surface.session.onMessage("""{"command":"close"}""") }
        assertTrue(surface.hidden)
        assertEquals("closed", events.all.last())

        banner.destroy()
        assertTrue(surface.destroyed)
    }

    @Test
    fun bannerAdEventsFollowTheAdFromAuctionToView() = runTest {
        val recorded = RecordedEvents()
        org.prebid.mobile.events.AdEvents.addListener(recorded)
        try {
            http.respond = { if (it.method == "POST") HttpResponse(200, auction()) else HttpResponse(200, "") }
            val ui = FakeBannerUi()
            val banner = BannerController("config", AdSize(320, 50), ui).apply { refreshIntervalSeconds = 0 }
            banner.loadAd()
            eventually { ui.surfaces.isNotEmpty() }
            val surface = ui.surfaces.single()
            withContext(PrebidMobile.callbackDispatcher) { surface.session.onPageLoaded() }
            surface.view.exposure = 0.3
            eventually { AdEventType.IMPRESSION in recorded.types }
            // Half on screen for a second: viewable.
            surface.view.exposure = 0.8
            eventually { AdEventType.VIEWABLE_IMPRESSION in recorded.types }
            withContext(PrebidMobile.callbackDispatcher) { surface.session.onLinkClicked("https://landing") }
            withContext(PrebidMobile.callbackDispatcher) { banner.destroy() }
            eventually { AdEventType.VIEW_ENDED in recorded.types }

            assertEquals(
                listOf(
                    AdEventType.AUCTION_REQUEST, AdEventType.AUCTION_RESPONSE, AdEventType.AD_LOADED,
                    AdEventType.IMPRESSION, AdEventType.VIEWABLE_IMPRESSION, AdEventType.CLICK, AdEventType.VIEW_ENDED,
                ),
                recorded.types,
            )
            val events = recorded.all
            assertTrue(events.all { it.api == org.prebid.mobile.events.AdEventApi.RENDERING && it.adUnitId == banner.config.eventUnitId })
            assertEquals(1, events.mapNotNull { it.auctionId }.toSet().size)
            assertTrue(events.drop(1).all { it.bidder == "appnexus" && it.price == 1.0 })
            assertNotNull(events[2].latencyMillis, "load time")
            val ended = events.last()
            assertTrue(ended.durationMillis!! >= 1_000, "time in view ${ended.durationMillis}")
            assertEquals(0.8, ended.exposure)
        } finally {
            org.prebid.mobile.events.AdEvents.removeListener(recorded)
        }
    }

    @Test
    fun bannerReportsWhatItCanNotShow() = runTest {
        val events = Events()
        val banner = BannerController("config", AdSize(320, 50), FakeBannerUi()).apply { listener = events; refreshIntervalSeconds = 0 }

        http.reply(204, "")
        banner.loadAd()
        eventually { events.all.isNotEmpty() }
        assertEquals(listOf("failed NO_BIDS"), events.all)

        http.reply(200, auction(type = "video", adm = "<VAST version=\"4.0\"></VAST>"))
        banner.loadAd()
        eventually { events.all.size == 2 }
        assertEquals("failed INVALID_AD_OBJECT", events.all.last())
    }

    @Test
    fun refreshIsClampedLikeTheNativeSdks() {
        val banner = BannerController("c", AdSize(320, 50), FakeBannerUi())
        assertEquals(60, banner.refreshIntervalSeconds)
        banner.refreshIntervalSeconds = 10
        assertEquals(30, banner.refreshIntervalSeconds)
        banner.refreshIntervalSeconds = 500
        assertEquals(120, banner.refreshIntervalSeconds)
        banner.refreshIntervalSeconds = -1
        assertEquals(0, banner.refreshIntervalSeconds)
    }

    @Test
    fun interstitialLoadsThenShowsAndCloses() = runTest {
        http.respond = { if (it.method == "POST") HttpResponse(200, auction()) else HttpResponse(200, "") }
        val events = Events()
        val ui = FakeInterstitialUi()
        val unit = InterstitialController("config", ui, setOf(AdUnitFormat.BANNER), rewarded = false).apply { listener = events }

        withContext(PrebidMobile.callbackDispatcher) { unit.show(null) }
        assertEquals(listOf("failed NO_BIDS"), events.all, "nothing loaded yet")

        unit.loadAd()
        eventually { unit.isLoaded }
        assertEquals("loaded", events.all.last())
        val request = PrebidJson.parseToJsonElement(http.requests.first { it.method == "POST" }.body!!) as JsonObject
        assertEquals("1", request.at("imp", "0", "instl"))
        assertEquals("7", request.at("imp", "0", "banner", "pos"))

        withContext(PrebidMobile.callbackDispatcher) { unit.show("controller") }
        assertFalse(unit.isLoaded)
        val screen = ui.screens.single()
        val surface = screen.creative!!
        assertEquals(CloseMode.VISIBLE, screen.close)
        // The close button works even before the page loaded.
        withContext(PrebidMobile.callbackDispatcher) { screen.host.onCloseTapped() }
        assertTrue(screen.dismissed)
        assertTrue(surface.destroyed)
        assertEquals("closed", events.all.last())
    }

    @Test
    fun bannerReportsItsBidAndExpiry() = runTest {
        http.respond = { if (it.method == "POST") HttpResponse(200, auction(exp = 1)) else HttpResponse(200, "") }
        val ui = FakeBannerUi()
        val events = ExpiringEvents()
        val banner = BannerController("config", AdSize(320, 50), ui).apply { listener = events; refreshIntervalSeconds = 0 }

        banner.loadAd()
        eventually { ui.surfaces.isNotEmpty() }
        withContext(PrebidMobile.callbackDispatcher) { ui.surfaces.single().session.onPageLoaded() }
        val response = assertNotNull(banner.bidResponse)
        assertEquals("resp-1", response.id)
        assertEquals(1.0, response.price)
        assertEquals(1, response.expirationTimeSeconds)
        assertEquals("1.0", response.targeting["hb_pb"])
        assertEquals(AdSize(320, 50), banner.creativeSize)

        // Not refreshing: the ad stays, the listener hears it once.
        eventually { "expired" in events.all }
        assertEquals(listOf("loaded", "displayed", "expired"), events.all)
        assertEquals(ui.surfaces.single(), ui.shown)
        banner.destroy()
    }

    @Test
    fun loadedInterstitialExpiresUntilShown() = runTest {
        http.respond = { if (it.method == "POST") HttpResponse(200, auction(exp = 1)) else HttpResponse(200, "") }
        val events = ExpiringEvents()
        val unit = InterstitialController("config", FakeInterstitialUi(), setOf(AdUnitFormat.BANNER), rewarded = false).apply { listener = events }

        unit.loadAd()
        eventually { unit.isLoaded }
        assertEquals("resp-1", unit.bidResponse?.id)
        assertFalse(unit.isExpired)
        eventually { unit.isExpired }
        assertEquals(listOf("loaded", "expired"), events.all)

        // A new load starts afresh.
        unit.loadAd()
        eventually { events.all.count { it == "loaded" } == 2 }
        assertFalse(unit.isExpired)
        withContext(PrebidMobile.callbackDispatcher) { unit.show("controller") }
        delay(1_300)
        assertEquals(1, events.all.count { it == "expired" }, "a shown ad doesn't expire")
    }

    // endregion
}
