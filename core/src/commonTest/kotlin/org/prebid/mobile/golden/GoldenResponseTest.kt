package org.prebid.mobile.golden

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.int
import org.prebid.mobile.AdSize
import org.prebid.mobile.AdUnitFormat
import org.prebid.mobile.BannerAdUnit
import org.prebid.mobile.BannerController
import org.prebid.mobile.BannerUi
import org.prebid.mobile.BannerViewListener
import org.prebid.mobile.BidInfo
import org.prebid.mobile.FakeCreativeSurface
import org.prebid.mobile.FakePlatform
import org.prebid.mobile.FakePlayer
import org.prebid.mobile.FakeScreen
import org.prebid.mobile.InStreamVideoAdUnit
import org.prebid.mobile.InlineVideoHost
import org.prebid.mobile.InterstitialAdUnitListener
import org.prebid.mobile.InterstitialController
import org.prebid.mobile.InterstitialUi
import org.prebid.mobile.NativeAdUnit
import org.prebid.mobile.NativeTitleAsset
import org.prebid.mobile.PlatformContext
import org.prebid.mobile.PlatformView
import org.prebid.mobile.PrebidAdError
import org.prebid.mobile.PrebidMobile
import org.prebid.mobile.PrebidNativeAd
import org.prebid.mobile.PrebidNativeAdEventListener
import org.prebid.mobile.ResultCode
import org.prebid.mobile.internal.HttpRequest
import org.prebid.mobile.internal.HttpResponse
import org.prebid.mobile.internal.PrebidJson
import org.prebid.mobile.internal.SimpleLock
import org.prebid.mobile.internal.platformIsIos
import org.prebid.mobile.internal.rendering.CreativeSurface
import org.prebid.mobile.internal.rendering.DisplaySession
import org.prebid.mobile.internal.measurement.FriendlyObstruction
import org.prebid.mobile.internal.measurement.MeasurementSession
import org.prebid.mobile.internal.measurement.MediaEvent
import org.prebid.mobile.internal.measurement.OpenMeasurement
import org.prebid.mobile.internal.measurement.VerificationScript
import org.prebid.mobile.internal.rendering.FullScreenHost
import org.prebid.mobile.internal.video.PlayerState
import org.prebid.mobile.internal.video.VideoPlayer
import org.prebid.mobile.setUpSdk
import kotlin.concurrent.Volatile
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

/**
 * What the SDK reports for each response of benchmarks/golden/responses.json (GoldenResponses.kt), and the requests it
 * makes after the auction (win, impression, `nurl`, `burl`), against what the native SDK of the platform the test
 * runs on did with the same response: on the JVM prebid-mobile-android's (NativeAndroidResponses.kt), on iOS
 * prebid-mobile-ios's (NativeIosResponses.kt), recorded by scripts/update_golden_requests*.sh from the apps in
 * benchmarks/golden. The scenarios here and in those apps use the same ad units.
 *
 * Original API: the [BidInfo] (result code, keywords, `exp`, native cache id, event URLs). Rendering API: the
 * listener's events, with the ad on screen, and on iOS the Open Measurement SDK calls (`om`, recorded natively by
 * wrapping the OM SDK; prebid-mobile-android's aren't recorded). The requests include the Prebid Cache ones
 * (`cache:<path>`, https natively) and the VAST tracking of a video played to the end. Local cache ids are random,
 * so they compare as `<local cache id>`. A difference KMP keeps on purpose is in `androidDifferences` or
 * `iosDifferences`, with its reason.
 */
class GoldenResponseTest {
    private lateinit var platform: FakePlatform
    private lateinit var savedDispatcher: CoroutineDispatcher

    @BeforeTest
    fun setUp() {
        platform = setUpSdk()
        PrebidMobile.prebidServerAccountId = "golden-account"
        PrebidMobile.prebidServerHost = "$BASE/openrtb2/auction"
        savedDispatcher = PrebidMobile.callbackDispatcher
        PrebidMobile.callbackDispatcher = Dispatchers.Default
        platform.http.respond = ::serve
        platform.measurement = measurement
        // As the native apps: a click-through opens the SDK's browser, closed by the user 2 seconds later.
        platform.views.inAppBrowser = true
    }

    @AfterTest
    fun tearDown() {
        PrebidMobile.callbackDispatcher = savedDispatcher
    }

    @Test
    fun everyResponseHasANativeResult() {
        assertEquals(goldenResponses.keys.sorted(), scenarios.keys.sorted())
        assertEquals(nativeAndroidResponses.keys.sorted(), scenarios.keys.sorted())
        assertEquals(nativeIosResponses.keys.sorted(), scenarios.keys.sorted())
    }

    @Test fun bannerWin() = check("banner_win")
    @Test fun bidsWithoutWinner() = check("bids_without_winner")
    @Test fun noBids() = check("no_bids")
    @Test fun noContent() = check("no_content")
    @Test fun serverError() = check("server_error")
    @Test fun nativeWin() = check("native_win")
    @Test fun nativeShown() = check("native_shown")
    @Test fun videoWin() = check("video_win")
    @Test fun renderingBanner() = check("rendering_banner")
    @Test fun renderingBannerNoBids() = check("rendering_banner_no_bids")
    @Test fun renderingInterstitial() = check("rendering_interstitial")
    @Test fun renderingCacheWin() = check("rendering_cache_win")
    @Test fun renderingCachedMarkup() = check("rendering_cached_markup")
    @Test fun nativeClick() = check("native_click")
    @Test fun renderingVideoInterstitial() = check("rendering_video_interstitial")
    @Test fun videoClick() = check("video_click")
    @Test fun videoEndCard() = check("video_end_card")
    @Test fun htmlClick() = check("html_click")
    @Test fun mraidOpen() = check("mraid_open")
    @Test fun mraidExpand() = check("mraid_expand")
    @Test fun mraidResize() = check("mraid_resize")
    @Test fun mraidUnload() = check("mraid_unload")
    @Test fun mraidTwoPart() = check("mraid_two_part")
    @Test fun mraidPlayVideo() = check("mraid_play_video")

    private lateinit var scenario: String

    /**
     * The scenario's response to the auction, as response_server.py sends it, and its stand-in Prebid Cache's answer;
     * 200 and empty to anything else.
     */
    private fun serve(request: HttpRequest): HttpResponse {
        val response = PrebidJson.parseToJsonElement(goldenResponses.getValue(scenario)).jsonObject
        if (request.url.startsWith(CACHE)) {
            val uuid = request.url.substringAfter("uuid=", "")
            val entry = response["cache"]?.jsonObject?.get(uuid) ?: return HttpResponse(200, "")
            return HttpResponse(200, if (entry is JsonPrimitive && entry.isString) entry.content else entry.toString())
        }
        if (request.method != "POST" || !request.url.endsWith("/openrtb2/auction")) return HttpResponse(200, "")
        val body = response.getValue("body").let { if (it is JsonPrimitive && it.isString) it.content else it.toString() }
        val impId = PrebidJson.parseToJsonElement(request.body!!).jsonObject.getValue("imp").jsonArray[0]
            .jsonObject.getValue("id").jsonPrimitive.content
        val text = body.replace("{{BASE}}", BASE).replace("{{CACHE_HOST}}", CACHE.removePrefix("https://")).replace("{{IMPID}}", impId)
        return HttpResponse(response.getValue("status").jsonPrimitive.int, text)
    }

    private val scenarios: Map<String, suspend () -> JsonElement> = mapOf(
        "banner_win" to { bidInfo(BannerAdUnit("cfg-banner", 320, 50).fetchDemand()) },
        "bids_without_winner" to { bidInfo(BannerAdUnit("cfg-banner", 320, 50).fetchDemand()) },
        "no_bids" to { bidInfo(BannerAdUnit("cfg-banner", 320, 50).fetchDemand()) },
        "no_content" to { bidInfo(BannerAdUnit("cfg-banner", 320, 50).fetchDemand()) },
        "server_error" to { bidInfo(BannerAdUnit("cfg-banner", 320, 50).fetchDemand()) },
        "native_win" to {
            bidInfo(NativeAdUnit("cfg-native").apply { addAsset(NativeTitleAsset().apply { length = 90; isRequired = true }) }.fetchDemand())
        },
        "native_shown" to { showNative(clicks = false) },
        "video_win" to { bidInfo(InStreamVideoAdUnit("cfg-video", 640, 480).fetchDemand()) },
        "rendering_banner" to { banner("cfg-rendering-banner") },
        "rendering_banner_no_bids" to { banner("cfg-rendering-banner-none") },
        "rendering_interstitial" to { interstitial("cfg-rendering-interstitial") },
        "rendering_cache_win" to { banner("cfg-rendering-banner") },
        "rendering_cached_markup" to { banner("cfg-rendering-banner") },
        "native_click" to { showNative(clicks = true) },
        "rendering_video_interstitial" to { videoInterstitial("cfg-rendering-video") },
        // A tap on the video a second in; the user closes its click-through browser 2 seconds later.
        "video_click" to { videoInterstitial("cfg-rendering-video", tap = true) },
        // The video plays to the end, then its end card shows; the user taps its link, and closes the click-through
        // browser.
        "video_end_card" to { videoInterstitial("cfg-rendering-video", tapEndCard = true) },
        // What the web view reports when the user taps the creative's link, and the creative's MRAID calls, as
        // KMP's mraid.js sends them.
        "html_click" to { banner("cfg-rendering-banner") { it.session.onNavigation(LANDING, byUser = true) } },
        "mraid_open" to { banner("cfg-rendering-banner") { it.session.onMessage("""{"command": "open", "args": {"url": "$LANDING"}}""") } },
        "mraid_expand" to {
            banner("cfg-rendering-banner") {
                it.session.onMessage("""{"command": "expand", "args": {}}""")
                withContext(Dispatchers.Default) { delay(500) }
                it.session.onMessage("""{"command": "close", "args": {}}""")
            }
        },
        "mraid_resize" to {
            banner("cfg-rendering-banner") {
                it.session.onMessage(
                    """{"command": "resize", "args": {"width": 320, "height": 250, "offsetX": 0, "offsetY": 0, "allowOffscreen": true}}""",
                )
                withContext(Dispatchers.Default) { delay(500) }
                it.session.onMessage("""{"command": "close", "args": {}}""")
            }
        },
        "mraid_unload" to { banner("cfg-rendering-banner") { it.session.onMessage("""{"command": "unload"}""") } },
        // The page of the two-part expand gets MRAID, then closes the expanded ad, as the server's /twopart page.
        "mraid_two_part" to {
            banner("cfg-rendering-banner") {
                it.session.onMessage("""{"command": "expand", "args": {"url": "$CACHE/twopart"}}""")
                val page = it.twoPart ?: error("no two-part page")
                page.onPageLoaded()
                withContext(Dispatchers.Default) { delay(500) }
                page.onMessage("""{"command": "close", "args": {}}""")
            }
        },
        // The creative plays a video full screen; the user closes the player. Its ad stays as it was, so the
        // creative has nothing to close.
        "mraid_play_video" to {
            banner("cfg-rendering-banner") {
                it.session.onMessage("""{"command": "playVideo", "args": {"url": "$BASE/media/ad-video.mp4"}}""")
                withContext(Dispatchers.Default) { delay(500) }
                platform.views.closeVideos()
            }
        },
    )

    private fun check(name: String) = runTest {
        scenario = name
        val kmp = JsonObject(mapOf("result" to scenarios.getValue(name)(), "hits" to hits()))
        val native = PrebidJson.parseToJsonElement(nativeSdk.results.getValue(name))
        val differences = diff("", withoutObstructions(normalize(native)), withoutObstructions(normalize(kmp))).filter { (path, _) ->
            nativeSdk.differences.none { path.matches(it.path) && (it.scenarios == null || name in it.scenarios) }
        }
        if (differences.isNotEmpty()) {
            fail("$name: KMP differs from ${nativeSdk.name}\n" + differences.joinToString("\n") { (path, text) -> "  $path: $text" })
        }
    }

    private fun bidInfo(info: BidInfo) = JsonObject(
        mapOf(
            "resultCode" to if (platformIsIos) JsonPrimitive(iosRawValue(info.resultCode)) else JsonPrimitive(info.resultCode.name),
            "keywords" to (info.targetingKeywords?.let { keywords -> JsonObject(keywords.mapValues { JsonPrimitive(it.value) }) } ?: JsonNull),
            "exp" to JsonPrimitive(info.exp),
            "nativeCacheId" to JsonPrimitive(info.nativeCacheId),
            "events" to JsonObject(info.events.mapValues { JsonPrimitive(it.value) }),
        ),
    )

    /**
     * "<METHOD> <path>" of each request, or "<METHOD> cache:<path>" for the Prebid Cache, as response_server.py
     * records them, once no new one came for a while.
     */
    private suspend fun hits(): JsonArray {
        settle()
        return JsonArray(
            platform.http.requests.map {
                val path = if (it.url.startsWith(CACHE)) "cache:" + it.url.removePrefix(CACHE) else it.url.removePrefix(BASE)
                JsonPrimitive("${it.method} $path")
            }.sortedBy { it.content },
        )
    }

    private suspend fun settle() = withContext(Dispatchers.Default) {
        var count = -1
        while (count != platform.http.requests.size) {
            count = platform.http.requests.size
            delay(300)
        }
    }

    private class Seen : BannerViewListener, InterstitialAdUnitListener {
        val events = mutableListOf<String>()
        override fun onAdLoaded() { events += "loaded" }
        override fun onAdDisplayed() { events += "displayed" }
        override fun onAdFailed(error: PrebidAdError) { events += "failed" }
        override fun onAdClicked() { events += "clicked" }
        override fun onAdClosed() { events += "closed" }
    }

    private suspend fun until(condition: () -> Boolean) = withContext(Dispatchers.Default) {
        withTimeoutOrNull(5_000) { while (!condition()) delay(10) }
    }

    /** As the native apps: the native ad read back from the cache, on screen; [clicks]: then tapped. */
    private suspend fun showNative(clicks: Boolean): JsonElement {
        val info = NativeAdUnit("cfg-native").apply { addAsset(NativeTitleAsset().apply { length = 90; isRequired = true }) }.fetchDemand()
        val seen = mutableListOf<String>()
        val ad = info.nativeCacheId?.let { PrebidNativeAd.create(it) }
        if (ad != null) {
            seen += "created"
            val view = org.prebid.mobile.FakeView(exposure = 1.0)
            ad.register(view, listOf(view), object : PrebidNativeAdEventListener {
                override fun onAdClicked() { seen += "clicked" }
                override fun onAdImpression() { seen += "impression" }
                override fun onAdExpired() { seen += "expired" }
            })
            until { "impression" in seen }
            if (clicks) withContext(Dispatchers.Default) { view.clickAction?.invoke() }
            settle()
            ad.unregisterView()
        }
        settle()
        return JsonObject(mapOf("events" to JsonArray(seen.map(::JsonPrimitive))))
    }

    /** As the native apps: the banner on screen, its page loaded; then [creative] does what the creative does. */
    private suspend fun banner(configId: String, creative: suspend (FakeCreativeSurface) -> Unit = {}): JsonElement {
        val seen = Seen()
        val ui = GoldenBannerUi()
        val banner = BannerController(configId, AdSize(320, 50), ui).apply { listener = seen; refreshIntervalSeconds = 0 }
        banner.loadAd()
        until { ui.surface != null || seen.events.isNotEmpty() }
        ui.surface?.let { surface ->
            withContext(PrebidMobile.callbackDispatcher) { surface.session.onPageLoaded() }
            surface.view.exposure = 1.0
            withContext(Dispatchers.Default) { delay(300) }
            withContext(PrebidMobile.callbackDispatcher) { creative(surface) }
            if (platform.views.browsers.isNotEmpty()) {
                withContext(Dispatchers.Default) { delay(500) }
                withContext(PrebidMobile.callbackDispatcher) { platform.views.closeBrowsers() }
            }
        }
        settle()
        val result = events(seen)
        banner.destroy()
        return result
    }

    /** As the native apps: shown once loaded, its page loaded, on screen. */
    private suspend fun interstitial(configId: String): JsonElement {
        val seen = Seen()
        val ui = GoldenInterstitialUi()
        val unit = InterstitialController(configId, ui, setOf(AdUnitFormat.BANNER), rewarded = false).apply { listener = seen }
        unit.loadAd()
        until { unit.isLoaded || seen.events.isNotEmpty() }
        if (unit.isLoaded) {
            withContext(PrebidMobile.callbackDispatcher) { unit.show("controller") }
            until { ui.screen?.creative != null }
            ui.screen?.creative?.let { withContext(PrebidMobile.callbackDispatcher) { it.session.onPageLoaded() } }
        }
        settle()
        return events(seen)
    }

    /**
     * As the native apps: shown once loaded, and its 4-second video played to the end, then as long again. The
     * player is a stand-in moved through the video a second at a time while it plays. [tap]: the video is tapped a
     * second in, and its click-through browser closed 2 seconds later. [tapEndCard]: the link of the end card, once
     * its page loaded, and its click-through browser closed.
     */
    private suspend fun videoInterstitial(configId: String, tap: Boolean = false, tapEndCard: Boolean = false): JsonElement {
        val seen = Seen()
        val ui = GoldenInterstitialUi()
        val unit = InterstitialController(configId, ui, setOf(AdUnitFormat.VIDEO), rewarded = false).apply { listener = seen }
        unit.loadAd()
        until { unit.isLoaded || seen.events.isNotEmpty() }
        if (unit.isLoaded) {
            withContext(PrebidMobile.callbackDispatcher) { unit.show("controller") }
            val player = ui.player!!
            until { player.isPlaying }
            var second = 0
            while (player.positionMillis < 4_000 && second < 12) {
                withContext(Dispatchers.Default) { delay(1_000) }
                second++
                if (player.isPlaying) player.positionMillis += 1_000
                if (tap && second == 1) {
                    // As on the native apps, the tap comes once the player is past the first quartile.
                    until { platform.http.requests.any { it.url.endsWith("/vast/firstQuartile") } }
                    withContext(PrebidMobile.callbackDispatcher) { ui.screen!!.host.onVideoTapped() }
                }
                if (tap && second == 3) withContext(PrebidMobile.callbackDispatcher) { platform.views.closeBrowsers() }
            }
            player.state = PlayerState.ENDED
            withContext(Dispatchers.Default) { delay(1_000) }
            if (tapEndCard) {
                val card = ui.screen?.creative ?: error("no end card")
                withContext(PrebidMobile.callbackDispatcher) { card.session.onPageLoaded() }
                card.view.exposure = 1.0
                withContext(Dispatchers.Default) { delay(500) }
                withContext(PrebidMobile.callbackDispatcher) { card.session.onNavigation(LANDING, byUser = true) }
                withContext(Dispatchers.Default) { delay(500) }
                withContext(PrebidMobile.callbackDispatcher) { platform.views.closeBrowsers() }
            }
        }
        settle()
        return events(seen)
    }

    /** The listener's events and, on iOS, the OM SDK calls since the scenario started. */
    private fun events(seen: Seen): JsonObject {
        val result = mutableMapOf<String, JsonElement>("events" to JsonArray(seen.events.map(::JsonPrimitive)))
        if (platformIsIos) result["om"] = JsonArray(measurement.calls.map(::JsonPrimitive))
        return JsonObject(result)
    }

    /**
     * The OM calls without the friendly obstructions: which views lie over the ad is up to each SDK's own screen
     * (iOS's modal view and close button, KMP's close, sound, progress and Watch Again buttons), not shared logic.
     */
    private fun withoutObstructions(element: JsonElement): JsonElement {
        val result = (element as? JsonObject)?.get("result") as? JsonObject ?: return element
        val om = result["om"] as? JsonArray ?: return element
        val calls = JsonArray(om.filterNot { it is JsonPrimitive && it.content == "obstruction" })
        return JsonObject(element + ("result" to JsonObject(result + ("om" to calls))))
    }


    /** The OM SDK calls, named as benchmarks/golden/native-ios's OmRecorder.swift names them. */
    private class GoldenMeasurement : OpenMeasurement {
        private val lock = SimpleLock()
        private val log = mutableListOf<String>()
        val calls: List<String> get() { lock.lock(); try { return log.toList() } finally { lock.unlock() } }
        fun note(name: String) { lock.lock(); try { log += name } finally { lock.unlock() } }

        override fun injectScript(html: String) = html
        override fun createHtmlSession(webView: Any): MeasurementSession = Session()
        override fun createVideoSession(videoView: Any, verifications: List<VerificationScript>): MeasurementSession? =
            if (verifications.isEmpty()) null else Session()

        inner class Session : MeasurementSession {
            override fun start() = note("start")
            override fun addFriendlyObstruction(obstruction: FriendlyObstruction) = note("obstruction")
            override fun loaded() = note("loaded")
            override fun videoLoaded(autoPlay: Boolean) = note("videoLoaded")
            override fun impression() = note("impression")
            override fun videoStarted(durationSeconds: Double, volume: Float) = note("videoStarted")
            override fun mediaEvent(event: MediaEvent) = note(
                when (event) {
                    MediaEvent.FIRST_QUARTILE -> "firstQuartile"
                    MediaEvent.MIDPOINT -> "midpoint"
                    MediaEvent.THIRD_QUARTILE -> "thirdQuartile"
                    MediaEvent.COMPLETE -> "complete"
                    MediaEvent.PAUSE -> "pause"
                    MediaEvent.RESUME -> "resume"
                    MediaEvent.SKIPPED -> "skipped"
                    MediaEvent.CLICK -> "click"
                },
            )
            override fun volumeChanged(volume: Float) = note("volume")
            override fun playerStateChanged(fullScreen: Boolean) = note("playerState")
            override fun finish() = note("finish")
        }
    }

    private val measurement = GoldenMeasurement()

    private class GoldenBannerUi : BannerUi {
        @Volatile var surface: FakeCreativeSurface? = null
        override val container: Any = org.prebid.mobile.FakeView()
        override fun createSurface(session: DisplaySession) =
            FakeCreativeSurface(session, metrics = FakeCreativeSurface.BANNER).also { surface = it }
        override fun show(surface: CreativeSurface) {}
        override fun createPlayer(url: String): VideoPlayer = error("no video in these scenarios")
        override fun showVideo(player: VideoPlayer, muted: Boolean, host: InlineVideoHost) {}
        override fun setMuted(muted: Boolean) {}
        override fun showPluginView(view: PlatformView) {}
    }

    private class GoldenInterstitialUi : InterstitialUi {
        @Volatile var screen: FakeScreen? = null
        @Volatile var player: FakePlayer? = null
        override val context: PlatformContext? get() = null

        /** The 4-second video of responses.json, ready to play. */
        override fun createPlayer(url: String): VideoPlayer =
            FakePlayer(url).apply { state = PlayerState.READY; durationMillis = 4_000 }.also { player = it }
        override fun present(presenter: Any?, host: FullScreenHost): Boolean {
            screen = FakeScreen().also { it.host = host; host.onScreenReady(it) }
            return true
        }
    }

    /** The native server's address and random local cache ids made comparable. */
    private fun normalize(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> JsonObject(element.mapValues { normalize(it.value) })
        is JsonArray -> JsonArray(element.map(::normalize))
        is JsonPrimitive -> if (!element.isString) element else JsonPrimitive(
            element.content.replace(NATIVE_BASE, BASE).replace(LOCAL_CACHE_ID, "<local cache id>"),
        )
    }

    /** `path` to "native …, KMP …" for each value that differs; a missing key reads as `absent`. */
    private fun diff(path: String, native: JsonElement?, kmp: JsonElement?): List<Pair<String, String>> = when {
        native is JsonObject && kmp is JsonObject ->
            (native.keys + kmp.keys).sorted().flatMap { diff("$path.$it", native[it], kmp[it]) }
        same(native, kmp) -> emptyList()
        else -> listOf(path to "native ${native ?: "absent"}, KMP ${kmp ?: "absent"}")
    }

    /** Numbers compare by value: iOS reports `exp` as 120.0. */
    private fun same(a: JsonElement?, b: JsonElement?): Boolean {
        if (a == b) return true
        if (a !is JsonPrimitive || b !is JsonPrimitive || a.isString || b.isString) return false
        val x = a.content.toDoubleOrNull()
        return x != null && x == b.content.toDoubleOrNull()
    }

    private companion object {
        const val BASE = "http://golden.test"
        const val NATIVE_BASE = "http://127.0.0.1:8791"
        const val CACHE = "https://cache.golden.test"
        const val LANDING = "$CACHE/landing"
        val LOCAL_CACHE_ID = Regex("Prebid_[0-9A-Fa-f-]{36}")

        /** The iOS SDK's raw value of a result code, as the `PrebidMobile` Swift module maps it. */
        fun iosRawValue(code: ResultCode): Int = when (code) {
            ResultCode.SUCCESS -> 0
            ResultCode.INVALID_ACCOUNT_ID -> 2
            ResultCode.INVALID_CONFIG_ID -> 3
            ResultCode.INVALID_SIZE -> 4
            ResultCode.NETWORK_ERROR -> 5
            ResultCode.PREBID_SERVER_ERROR -> 6
            ResultCode.NO_BIDS -> 7
            ResultCode.TIMEOUT -> 8
            ResultCode.INVALID_HOST_URL -> 9
            ResultCode.THIRD_PARTY -> 10
            ResultCode.NO_CACHED_BIDS -> 11
            ResultCode.INVALID_CONTEXT -> 7000
            ResultCode.INVALID_AD_OBJECT -> 7001
            ResultCode.SDK_NOT_INITIALIZED -> 8000
            ResultCode.PREVIOUS_FETCH_NOT_COMPLETED -> 8001
            else -> 8002
        }

        class Expected(val path: Regex, val reason: String, val scenarios: Set<String>? = null)

        val androidDifferences = listOf(
            Expected(
                Regex("""\.result\.(resultCode|keywords)"""),
                "A response without bids is NO_BIDS, as iOS; Android reports SUCCESS with no keywords",
                setOf("no_bids"),
            ),
            Expected(
                Regex("""\.hits"""),
                "As iOS, a native ad's nurl and win event go out when PrebidNativeAd.create reads it from the cache, " +
                    "and burl with the impression; Android sends nurl when fetchDemand ends, and neither win nor burl",
                setOf("native_win", "native_shown", "native_click"),
            ),
            Expected(
                Regex("""\.result\.events"""),
                "onAdImpression comes once per ad, as iOS; Android calls it once per impression tracker URL",
                setOf("native_shown", "native_click"),
            ),
            Expected(
                Regex("""\.hits"""),
                "A video's VAST complete goes out once, as iOS; Android sends it twice",
                setOf("rendering_video_interstitial", "video_click"),
            ),
            Expected(
                Regex("""\.hits"""),
                "A video's end card is part of its ad, as iOS: the bid's impression notice goes out once, its VAST " +
                    "close only when the ad closes, and the end card's creativeView when it shows. Android sends the " +
                    "impression notice again for the end card, close when the video gives way to it, and no creativeView",
                setOf("video_end_card"),
            ),
        )

        val iosDifferences = listOf(
            Expected(
                Regex("""\.result\.events"""),
                "A resized banner reports bannerViewWillPresentModal and, back from resized, bannerViewDidDismissModal, " +
                    "as Prebid's own UI tests of iOS expect after a resize (PrebidMRAIDResizeUITest) and as its " +
                    "ModalManager does. This recording of iOS 3.5.0 shows neither: the reason wasn't found",
                setOf("mraid_resize"),
            ),
            Expected(
                Regex("""\.(hits|result\.events|result\.om)"""),
                "At the end of an interstitial video the close button shows, as Android: the ad stays until the user " +
                    "closes it. iOS closes it (VAST close and closeLinear, onAdClosed, OM finish) unless " +
                    "isAutoCloseOnCompletionEnabled is false",
                setOf("rendering_video_interstitial", "video_click"),
            ),
            Expected(
                Regex("""\.result\.resultCode"""),
                "An error from Prebid Server is PREBID_SERVER_ERROR (iOS raw 6), as Android; iOS reports " +
                    "prebidInternalSDKError (7000) when the error's body isn't JSON",
                setOf("server_error"),
            ),
            Expected(
                Regex("""\.hits"""),
                "A video's end card is part of its ad, as Android: the bid's win, billing and impression notices go " +
                    "out once; iOS sends them again for the end card",
                setOf("video_end_card"),
            ),
            Expected(
                Regex("""\.result\.om"""),
                "The video's OM session goes on over its end card, as iOS, which also reports the end card loaded " +
                    "and seen on it: the OM SDK takes each once per session",
                setOf("video_end_card"),
            ),
        )

        class NativeSdk(val name: String, val results: Map<String, String>, val differences: List<Expected>)

        val nativeSdk = if (platformIsIos) NativeSdk("prebid-mobile-ios", nativeIosResponses, iosDifferences)
            else NativeSdk("prebid-mobile-android", nativeAndroidResponses, androidDifferences)
    }
}
