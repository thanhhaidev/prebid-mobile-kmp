package org.prebid.mobile

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.prebid.mobile.internal.AdFormat
import org.prebid.mobile.internal.AdUnitConfig
import org.prebid.mobile.internal.BidRequestBuilder
import org.prebid.mobile.internal.HttpResponse
import org.prebid.mobile.internal.PrebidException
import org.prebid.mobile.internal.PrebidJson
import org.prebid.mobile.internal.PrebidLog
import org.prebid.mobile.internal.RequestEnvironment
import org.prebid.mobile.internal.rendering.ButtonLayout
import org.prebid.mobile.internal.rendering.FullScreenEvents
import org.prebid.mobile.internal.rendering.FullScreenSession
import org.prebid.mobile.internal.rendering.LoadedAd
import org.prebid.mobile.internal.rendering.RenderableAd
import org.prebid.mobile.internal.rendering.RenderingLoader
import org.prebid.mobile.internal.rendering.ServerAdConfig
import org.prebid.mobile.internal.rendering.VideoEnd
import org.prebid.mobile.internal.rendering.VideoOptions
import org.prebid.mobile.internal.video.RewardedRules
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Prebid Server's `prebidmobilesdk` passthrough, creative timeouts, max video duration, custom logger. */
class ServerConfigTest {
    private lateinit var platform: FakePlatform
    private val http get() = platform.http

    @BeforeTest
    fun setUp() {
        platform = setUpSdk()
    }

    private fun json(text: String) = PrebidJson.parseToJsonElement(text) as JsonObject

    private fun passthrough(ad: String = "", sdk: String = "") = buildList {
        if (ad.isNotEmpty()) add("\"adconfiguration\": {$ad}")
        if (sdk.isNotEmpty()) add("\"sdkconfiguration\": {$sdk}")
    }.joinToString(",").let { """{"prebid": {"passthrough": [{"type": "other"}, {"type": "prebidmobilesdk", $it}]}}""" }

    private fun auction(bidExtra: String = "", responseExt: String? = null, adm: String = "<div/>", type: String = "banner"): String {
        val bid = bidJson(1.0, "appnexus", winner = true, cacheId = null, type = type)
            .replace("\"adm\": \"<div/>\"", "\"adm\": ${PrebidJson.encodeToString(JsonPrimitive.serializer(), JsonPrimitive(adm))}")
            .replace("\"ext\": {\"prebid\": {", "\"ext\": {$bidExtra\"prebid\": {")
        val response = auctionResponse("appnexus" to listOf(bid))
        return if (responseExt == null) response else response.dropLast(1) + ", \"ext\": $responseExt}"
    }

    @Test
    fun theBidsSettingsWinOverTheResponses() {
        val bid = json(passthrough(ad = "\"ismuted\": true, \"closebuttonarea\": 0.2, \"closebuttonposition\": \"topleft\""))
        val response = json(passthrough(ad = "\"ismuted\": false, \"skipdelay\": 3, \"skipbuttonposition\": \"topright\"", sdk = "\"cftbanner\": 4000"))
        val config = ServerAdConfig.parse(bid, response)
        assertEquals(true, config.isMuted)
        assertEquals(0.2, config.closeButtonArea)
        assertEquals(Position.TOP_LEFT, config.closeButtonPosition)
        assertEquals(3, config.skipDelaySeconds)
        assertEquals(Position.TOP_RIGHT, config.skipButtonPosition)
        assertEquals(4000, config.timeouts?.bannerMillis)
        assertEquals(ServerAdConfig.NONE, ServerAdConfig.parse(json("""{"prebid": {"passthrough": [{"type": "other"}]}}"""), null))
    }

    @Test
    fun theServerOverridesTheAdUnitsSettingsForItsAd() {
        val options = VideoOptions(10, muted = false, soundButtonVisible = true, closeButton = ButtonLayout(0.1, Position.TOP_RIGHT))
        val applied = ServerAdConfig(isMuted = true, skipDelaySeconds = 2, closeButtonPosition = Position.TOP_LEFT).applyTo(options)
        assertEquals(true, applied.muted)
        assertEquals(2, applied.skipDelaySeconds)
        assertEquals(ButtonLayout(0.1, Position.TOP_LEFT), applied.closeButton)
        assertEquals(true, applied.soundButtonVisible)
    }

    @Test
    fun theServerCanSetTheEndOfTheVideoAndTheCountdown() {
        val bid = json(passthrough(ad = "\"isautocloseoncompletionenabled\": 0, \"isvideoprogressindicatorvisible\": true"))
        val config = ServerAdConfig.parse(bid, null)
        assertEquals(false, config.autoCloseOnCompletion)
        assertEquals(true, config.progressIndicatorVisible)
        val applied = config.applyTo(VideoOptions(10, false, false, videoEnd = VideoEnd.CLOSE))
        assertEquals(VideoEnd.WATCH_AGAIN, applied.videoEnd)
        assertTrue(applied.showsProgressIndicator(rewarded = false))
        val untouched = ServerAdConfig.NONE.applyTo(VideoOptions(10, false, false, videoEnd = VideoEnd.CLOSE))
        assertEquals(VideoEnd.CLOSE, untouched.videoEnd)
        assertNull(untouched.progressIndicator)
    }

    @Test
    fun aLoadedAdCarriesItsSettingsAndTheTimeoutsAreKept() = runTest {
        val ext = passthrough(ad = "\"closebuttonarea\": 0.3", sdk = "\"cftbanner\": 4500, \"cftprerender\": 12000")
        http.respond = { if (it.method == "POST") HttpResponse(200, auction(responseExt = ext)) else HttpResponse(200, "") }
        val config = AdUnitConfig("c", mutableSetOf(AdFormat.INTERSTITIAL)).apply { isOriginalAdUnit = false }
        val loaded = RenderingLoader.load(config)
        assertEquals(0.3, loaded.serverConfig.closeButtonArea)
        assertEquals(4500, PrebidMobile.creativeFactoryTimeout)
        assertEquals(12000, PrebidMobile.creativeFactoryTimeoutPreRenderContent)
        PrebidMobile.serverCreativeTimeouts = null
        assertEquals(PrebidMobile.DEFAULT_CREATIVE_FACTORY_TIMEOUT_MILLIS, PrebidMobile.creativeFactoryTimeout)
    }

    @Test
    fun aCreativeThatTakesTooLongFailsWithATimeout() = runTest {
        PrebidMobile.creativeFactoryTimeout = 50
        // No adm: the markup comes from the win URL, which never answers in time.
        val response = auction().replace("\"adm\": \"<div/>\",", "")
        http.respond = {
            if (it.method == "POST") HttpResponse(200, response) else withContext(Dispatchers.Default) { delay(1_000); HttpResponse(200, "<div/>") }
        }
        val config = AdUnitConfig("c", mutableSetOf(AdFormat.BANNER)).apply { isOriginalAdUnit = false; sizes += AdSize(320, 50) }
        val error = assertFailsWith<PrebidException> { withContext(Dispatchers.Default) { RenderingLoader.load(config) } }
        assertEquals(ResultCode.TIMEOUT, error.resultCode)
    }

    private val vast20s = """
        <VAST version="4.0"><Ad><InLine><Impression>https://imp</Impression><Creatives><Creative><Linear>
          <Duration>00:00:20</Duration>
          <MediaFiles><MediaFile type="video/mp4" width="640" height="360"><![CDATA[https://media/640.mp4]]></MediaFile></MediaFiles>
        </Linear></Creative></Creatives></InLine></Ad></VAST>
    """.trimIndent()

    @Test
    fun aVideoLongerThanTheMaximumFailsToLoad() = runTest {
        http.respond = { if (it.method == "POST") HttpResponse(200, auction(adm = vast20s, type = "video")) else HttpResponse(200, "") }
        val config = AdUnitConfig("c", mutableSetOf(AdFormat.INTERSTITIAL, AdFormat.VAST)).apply { isOriginalAdUnit = false }
        config.maxVideoDurationSeconds = 10
        val error = assertFailsWith<PrebidException> { RenderingLoader.load(config) }
        assertEquals(ResultCode.INVALID_AD_OBJECT, error.resultCode)

        config.maxVideoDurationSeconds = 30
        assertTrue(RenderingLoader.load(config) is LoadedAd.Video)

        // The server's maxvideoduration takes precedence.
        val ext = passthrough(ad = "\"maxvideoduration\": 15")
        http.respond = { if (it.method == "POST") HttpResponse(200, auction(adm = vast20s, type = "video", responseExt = ext)) else HttpResponse(200, "") }
        assertFailsWith<PrebidException> { RenderingLoader.load(config) }
    }

    @Test
    fun theCloseButtonTakesItsLayoutAndTheSoundButtonTheOtherCorner() = runTest {
        val events = object : FullScreenEvents {
            override fun onDisplayed() {}
            override fun onClicked() {}
            override fun onClosed() {}
            override fun onFailed(error: PrebidAdError) {}
            override fun onReward(reward: Reward?) {}
        }
        val ad = RenderableAd("<html>ad</html>", 320, 480, emptyList())
        val layout = ButtonLayout(0.15, Position.TOP_LEFT)
        val session = FullScreenSession(LoadedAd.Html(ad, RewardedRules()), null, false, VideoOptions(10, false, false, layout), events, pollMillis = 5)
        val screen = FakeScreen()
        withContext(Dispatchers.Default) {
            screen.host = session
            session.onScreenReady(screen)
        }
        assertEquals(layout, screen.layout)
        assertTrue(layout.isLeft)
        assertEquals(60.0, layout.sideOrNull(400.0))
        assertEquals(25.0, ButtonLayout(0.05).sideOrNull(100.0), "never smaller than 25")
        assertNull(ButtonLayout(0.01).sideOrNull(400.0), "out of range: the default size")
    }

    @Test
    fun theCustomLoggerReceivesTheLines() {
        val lines = mutableListOf<String>()
        PrebidMobile.customLogger = PrebidLogger { level, tag, message -> lines += "$level $tag $message" }
        PrebidLog.warn("Test", "hello")
        PrebidLog.debug("Test", "below the level")
        assertEquals(listOf("WARN PrebidMobile/Test hello"), lines)
    }

    @Test
    fun renderingAdUnitsAskForTheCacheWhenReportingUsesIt() = runTest {
        val config = AdUnitConfig("c", mutableSetOf(AdFormat.BANNER)).apply { isOriginalAdUnit = false; sizes += AdSize(320, 50) }
        suspend fun cache() = (BidRequestBuilder.build(config, RequestEnvironment.collect(platform), requestId = "r")
            .let { it["ext"] as JsonObject }["prebid"] as JsonObject)["cache"]
        assertNull(cache())
        PrebidMobile.useCacheForReportingWithRenderingApi = true
        assertTrue(cache() is JsonObject)
    }

    @Test
    fun appKeywordsGoInTheAppObject() = runTest {
        TargetingParams.addAppKeywords(setOf("news", "sports"))
        TargetingParams.removeAppKeyword("news")
        val config = AdUnitConfig("c", mutableSetOf(AdFormat.BANNER)).apply { sizes += AdSize(320, 50) }
        val app = BidRequestBuilder.build(config, RequestEnvironment.collect(platform), requestId = "r")["app"] as JsonObject
        assertEquals("sports", (app["keywords"] as JsonPrimitive).content)
    }

    @Test
    fun positionsParseTheServersSpelling() {
        assertEquals(Position.BOTTOM_LEFT, Position.fromString("BottomLeft"))
        assertNull(Position.fromString("middle"))
    }
}
