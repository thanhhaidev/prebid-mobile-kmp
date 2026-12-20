package org.prebid.mobile

import org.prebid.mobile.events.AdEventType
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.prebid.mobile.internal.AdFormat
import org.prebid.mobile.internal.AdUnitConfig
import org.prebid.mobile.internal.BidRequestBuilder
import org.prebid.mobile.internal.HttpResponse
import org.prebid.mobile.internal.PrebidJson
import org.prebid.mobile.internal.RequestEnvironment
import org.prebid.mobile.internal.rendering.CloseMode
import org.prebid.mobile.internal.rendering.FullScreenEvents
import org.prebid.mobile.internal.rendering.FullScreenHost
import org.prebid.mobile.internal.rendering.FullScreenSession
import org.prebid.mobile.internal.rendering.LoadedAd
import org.prebid.mobile.internal.rendering.RenderableAd
import org.prebid.mobile.internal.rendering.RenderingLoader
import org.prebid.mobile.internal.rendering.VideoEnd
import org.prebid.mobile.internal.rendering.VideoOptions
import org.prebid.mobile.internal.platformIsIos
import org.prebid.mobile.internal.video.PlaybackEvent
import org.prebid.mobile.internal.video.PlayerState
import org.prebid.mobile.internal.video.RewardedRules
import org.prebid.mobile.internal.video.VastException
import org.prebid.mobile.internal.video.VastParser
import org.prebid.mobile.internal.video.VastResolver
import org.prebid.mobile.internal.video.VideoAd
import org.prebid.mobile.internal.video.VideoCallbacks
import org.prebid.mobile.internal.video.VideoEvent
import org.prebid.mobile.internal.video.VideoSession
import org.prebid.mobile.internal.video.Xml
import org.prebid.mobile.internal.video.XmlException
import org.prebid.mobile.internal.video.parseVastTime
import org.prebid.mobile.internal.video.resolveVastOffset
import org.prebid.mobile.internal.rendering.CreativeSurface
import org.prebid.mobile.internal.rendering.DisplaySession
import org.prebid.mobile.internal.video.VideoPlayer
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VideoTest {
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
        withTimeout(20_000) { while (!condition()) delay(5) }
    }

    private fun gets() = http.requests.filter { it.method == "GET" }.map { it.url }

    private fun inline(
        media: String = """<MediaFile type="video/mp4" width="640" height="360"><![CDATA[https://media/640.mp4]]></MediaFile>""",
        companion: String = "",
        skip: String = "",
    ) = """
        <?xml version="1.0" encoding="UTF-8"?>
        <!-- a comment -->
        <VAST version="4.0">
          <Error>https://err/doc?c=[ERRORCODE]</Error>
          <Ad id="ad-1">
            <InLine>
              <Impression><![CDATA[https://imp/inline]]></Impression>
              <Error>https://err/inline?c=[ERRORCODE]</Error>
              <Creatives>
                <Creative>
                  <Linear $skip>
                    <Duration>00:00:20</Duration>
                    <TrackingEvents>
                      <Tracking event="start">https://t/start</Tracking>
                      <Tracking event="firstQuartile">https://t/q1</Tracking>
                      <Tracking event="midpoint">https://t/mid</Tracking>
                      <Tracking event="thirdQuartile">https://t/q3</Tracking>
                      <Tracking event="complete">https://t/complete</Tracking>
                      <Tracking event="pause">https://t/pause</Tracking>
                      <Tracking event="resume">https://t/resume</Tracking>
                      <Tracking event="skip">https://t/skip</Tracking>
                      <Tracking event="closeLinear">https://t/close</Tracking>
                      <Tracking event="progress" offset="00:00:02">https://t/2s</Tracking>
                    </TrackingEvents>
                    <VideoClicks>
                      <ClickThrough>https://landing?a=1&amp;b=2</ClickThrough>
                      <ClickTracking>https://t/click</ClickTracking>
                    </VideoClicks>
                    <MediaFiles>$media</MediaFiles>
                  </Linear>
                </Creative>
                $companion
              </Creatives>
            </InLine>
          </Ad>
        </VAST>
    """.trimIndent()

    private fun wrapper(next: String, n: Int) = """
        <VAST version="4.0"><Ad><Wrapper>
          <VASTAdTagURI><![CDATA[$next]]></VASTAdTagURI>
          <Impression>https://imp/wrapper$n</Impression>
          <Error>https://err/wrapper$n?c=[ERRORCODE]</Error>
          <Creatives><Creative><Linear><TrackingEvents>
            <Tracking event="start">https://t/wrapper$n/start</Tracking>
          </TrackingEvents><VideoClicks><ClickTracking>https://t/wrapper$n/click</ClickTracking></VideoClicks></Linear></Creative></Creatives>
        </Wrapper></Ad></VAST>
    """.trimIndent()

    // region XML and VAST

    @Test
    fun xmlParsesCdataEntitiesAndNamespaces() {
        val root = Xml.parse("""<?xml version="1.0"?><!DOCTYPE x><a:root xmlns:a="u" k='v &amp; w'><!-- c --><b>1 &lt; 2 &#65;&#x42;</b><c><![CDATA[<raw>&amp;]]></c><d/></a:root>""")
        assertEquals("root", root.localName)
        assertEquals("v & w", root.attr("k"))
        assertEquals("1 < 2 AB", root.child("b")!!.value)
        assertEquals("<raw>&amp;", root.child("c")!!.value)
        assertNotNull(root.child("d"))
        assertFailsWith<XmlException> { Xml.parse("<a><b></a>") }
        assertFailsWith<XmlException> { Xml.parse("<a/><b/>") }
    }

    @Test
    fun vastParserReadsTheInlineAd() {
        val doc = VastParser.parse(inline(skip = """skipoffset="00:00:05""""))
        val ad = doc.ads.single()
        assertFalse(ad.isWrapper)
        assertEquals(listOf("https://imp/inline"), ad.impressions)
        val linear = ad.linears.single()
        assertEquals("00:00:20", linear.duration)
        assertEquals("00:00:05", linear.skipOffset)
        assertEquals("https://landing?a=1&b=2", linear.clickThrough)
        assertEquals(10, linear.tracking.size)
        assertEquals(listOf("https://err/doc?c=[ERRORCODE]"), doc.errors)

        assertEquals(VastException::class, assertFailsWith<VastException> { VastParser.parse("<VAST><Ad>") }::class)
        assertEquals(100, assertFailsWith<VastException> { VastParser.parse("<VAST><Ad>") }.code)
        assertEquals(101, assertFailsWith<VastException> { VastParser.parse("<html/>") }.code)
    }

    @Test
    fun resolverPicksTheLargestPlayableFileAndTheBestCompanion() = runTest {
        val media = """
            <MediaFile type="video/mp4" width="640" height="360">https://media/640.mp4</MediaFile>
            <MediaFile type="video/mp4" width="1280" height="720">https://media/1280.mp4</MediaFile>
            <MediaFile type="application/javascript" width="1920" height="1080">https://media/vpaid.js</MediaFile>
        """
        val companion = """
            <Creative><CompanionAds>
              <Companion width="300" height="250"><StaticResource creativeType="image/png">https://img/a.png</StaticResource>
                <CompanionClickThrough>https://landing/end</CompanionClickThrough></Companion>
              <Companion width="320" height="480"><StaticResource creativeType="image/png">https://img/b.png</StaticResource>
                <CompanionClickThrough>https://landing/end</CompanionClickThrough>
                <CompanionClickTracking>https://t/end-click</CompanionClickTracking>
                <TrackingEvents><Tracking event="creativeView">https://t/end-view</Tracking></TrackingEvents></Companion>
            </CompanionAds></Creative>
        """
        val ad = VastResolver.resolve(inline(media, companion), listOf("https://burl"))
        assertEquals("https://media/1280.mp4", ad.mediaUrl)
        assertEquals(20_000L, ad.durationMillis)
        assertEquals(listOf("https://imp/inline", "https://burl"), ad.impressions)
        assertEquals(listOf("https://t/2s"), ad.progress.map { it.url })
        val card = assertNotNull(ad.endCard)
        assertEquals(320 to 480, card.width to card.height)
        assertEquals("""<div id="ad" align="center"><a href="https://landing/end"><img src="https://img/b.png" style="max-width:100%;max-height:100%"></a></div>""", card.html)
        assertEquals(listOf("https://t/end-click"), card.clickTracking)
        assertEquals(listOf("https://t/end-view"), card.viewUrls)
    }

    @Test
    fun resolverFollowsWrappersAndMergesTheirTrackers() = runTest {
        http.respond = {
            when (it.url) {
                "https://vast/1" -> HttpResponse(200, wrapper("https://vast/2", 2))
                "https://vast/2" -> HttpResponse(200, inline())
                else -> HttpResponse(200, "")
            }
        }
        val ad = VastResolver.resolve(wrapper("https://vast/1", 1))
        assertEquals("https://media/640.mp4", ad.mediaUrl)
        assertEquals(listOf("https://imp/wrapper1", "https://imp/wrapper2", "https://imp/inline"), ad.impressions)
        assertEquals(listOf("https://t/wrapper1/start", "https://t/wrapper2/start", "https://t/start"), ad.tracking[VideoEvent.START])
        assertEquals(listOf("https://t/wrapper1/click", "https://t/wrapper2/click", "https://t/click"), ad.clickTracking)
        assertEquals(
            listOf("https://err/inline?c=[ERRORCODE]", "https://err/wrapper2?c=[ERRORCODE]", "https://err/wrapper1?c=[ERRORCODE]"),
            ad.errorUrls,
        )
    }

    @Test
    fun resolverReportsVastErrors() = runTest {
        // Wrappers that never end: 302 after the fifth.
        http.respond = { HttpResponse(200, if (it.url.startsWith("https://vast/")) wrapper(it.url + "x", 0) else "") }
        assertEquals(302, assertFailsWith<VastException> { VastResolver.resolve(wrapper("https://vast/", 0)) }.code)
        eventually { "https://err/wrapper0?c=302" in gets() }

        // A wrapper whose URL fails: 301.
        http.respond = { HttpResponse(if (it.url == "https://vast/dead") 404 else 200, "") }
        assertEquals(301, assertFailsWith<VastException> { VastResolver.resolve(wrapper("https://vast/dead", 9)) }.code)
        eventually { "https://err/wrapper9?c=301" in gets() }

        // Nothing the platform plays: 403.
        val vpaid = """<MediaFile type="application/javascript" width="1" height="1">https://media/vpaid.js</MediaFile>"""
        assertEquals(403, assertFailsWith<VastException> { VastResolver.resolve(inline(vpaid)) }.code)
        eventually { "https://err/inline?c=403" in gets() && "https://err/doc?c=403" in gets() }
    }

    @Test
    fun vastTimesAndOffsets() {
        assertEquals(10_500L, parseVastTime("00:00:10.500"))
        assertEquals(3_725_000L, parseVastTime("01:02:05"))
        assertNull(parseVastTime("10"))
        assertEquals(5_000L, resolveVastOffset("25%", 20_000))
        assertEquals(5_000L, resolveVastOffset("00:00:05", null))
        assertNull(resolveVastOffset("25%", null))
    }

    // endregion
    // region rewarded rules

    @Test
    fun rewardedRulesComeFromThePassthrough() {
        val bid = PrebidJson.parseToJsonElement(
            """{"ext": {"prebid": {"passthrough": [{"type": "other"}, {"type": "prebidmobilesdk", "rwdd": {
                "reward": {"type": "coins", "count": 5, "ext": {"k": 1}},
                "completion": {"banner": {"time": 10, "event": "rwdd://done"}, "video": {"time": 3, "playbackevent": "midpoint", "endcard": {"time": 4}}},
                "close": {"postrewardtime": 2, "action": "autoclose"}}}]}}}""",
        ) as JsonObject
        val rules = RewardedRules.parse(bid)
        assertEquals(Reward("coins", 5, """{"k":1}"""), rules.reward)
        assertEquals(10, rules.bannerTime)
        assertEquals("rwdd://done", rules.bannerEvent)
        assertEquals(PlaybackEvent.MIDPOINT, rules.videoEvent)
        assertEquals(4, rules.endCardTime)
        assertEquals(2, rules.postRewardTime)
        assertTrue(rules.autoClose)
        // The playback event wins over the time.
        assertEquals(5_000L, rules.videoRewardMillis(10_000))

        val defaults = RewardedRules.parse(null)
        assertNull(defaults.reward)
        assertEquals(120, defaults.bannerTime)
        assertEquals(10_000L, defaults.videoRewardMillis(10_000))
        assertEquals(3_000L, RewardedRules(videoTime = 3).videoRewardMillis(10_000))
    }

    // endregion
    // region request

    @Test
    fun videoRequestDefaultsAndRewardedFlags() = runTest {
        val env = RequestEnvironment.collect(platform)
        val rewarded = InterstitialController("c", FakeUi(), setOf(AdUnitFormat.BANNER, AdUnitFormat.VIDEO), rewarded = true)
        val request = BidRequestBuilder.build(rewarded.config, env)
        assertEquals("1", request.at("imp", "0", "rwdd"))
        assertEquals("1", request.at("imp", "0", "ext", "prebid", "is_rewarded_inventory"))
        assertEquals("1", request.at("imp", "0", "instl"))
        assertNotNull(request.at("imp", "0", "banner"))
        assertEquals("5", request.at("imp", "0", "video", "placement"))
        assertEquals("3", request.at("imp", "0", "video", "plcmt"))
        assertEquals("1", request.at("imp", "0", "video", "playbackend"))
        assertEquals("1", request.at("imp", "0", "video", "linearity"))
        assertEquals("[2,5]", request.at("imp", "0", "video", "protocols").toString())
        assertTrue("video/mp4" in request.at("imp", "0", "video", "mimes").toString())

        // Publisher parameters win; a banner video is not an interstitial one.
        val banner = AdUnitConfig("b", mutableSetOf(AdFormat.BANNER, AdFormat.VAST)).apply {
            isOriginalAdUnit = false
            sizes += AdSize(300, 250)
            videoPlacement = Signals.Placement.InBanner
            videoParameters = VideoParameters(listOf("video/webm")).apply { protocols = listOf(Signals.Protocols.VAST_3_0) }
        }
        val bannerRequest = BidRequestBuilder.build(banner, env)
        assertEquals("[\"video/webm\"]", bannerRequest.at("imp", "0", "video", "mimes").toString())
        assertEquals("[3]", bannerRequest.at("imp", "0", "video", "protocols").toString())
        assertEquals("2", bannerRequest.at("imp", "0", "video", "playbackend"))
        assertEquals("2", bannerRequest.at("imp", "0", "video", "placement"))
        assertNull(bannerRequest.at("imp", "0", "video", "plcmt"))
        assertEquals("300", bannerRequest.at("imp", "0", "video", "w"))
    }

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
    // region video session

    private class Calls : VideoCallbacks {
        val all = mutableListOf<String>()
        override fun onStarted() { all += "started" }
        override fun onProgress(positionMillis: Long, durationMillis: Long) {}
        override fun onCompleted() { all += "completed" }
        override fun onClicked() { all += "clicked" }
        override fun onFailed(message: String) { all += "failed" }
    }

    private suspend fun videoAd(skip: String = "", companion: String = ""): VideoAd = VastResolver.resolve(inline(skip = skip, companion = companion), listOf("https://burl"))

    @Test
    fun videoSessionReportsAdEvents() = runTest {
        val recorded = RecordedEvents()
        org.prebid.mobile.events.AdEvents.addListener(recorded)
        try {
            val config = org.prebid.mobile.internal.AdUnitConfig("video", mutableSetOf(org.prebid.mobile.internal.AdFormat.VAST))
            val player = FakePlayer().apply { durationMillis = 4_000 }
            val session = VideoSession(videoAd(), player, Calls(), muted = true, minExposure = 0.5, pollMillis = 5, adEvents = config.events)
            session.start()
            player.state = PlayerState.READY
            eventually { AdEventType.IMPRESSION in recorded.types }
            player.positionMillis = 2_100
            // Played on screen for 2 s: viewable.
            eventually { AdEventType.VIEWABLE_IMPRESSION in recorded.types }
            player.view.exposure = 0.4
            eventually { AdEventType.VIDEO_PAUSE in recorded.types }
            player.view.exposure = 1.0
            eventually { AdEventType.VIDEO_RESUME in recorded.types }
            withContext(PrebidMobile.callbackDispatcher) { session.setMuted(false) }
            player.state = PlayerState.ENDED
            eventually { AdEventType.VIDEO_COMPLETE in recorded.types }
            // Closing a finished video is no early close.
            withContext(PrebidMobile.callbackDispatcher) {
                session.closeLinear()
                session.destroy()
            }
            eventually { AdEventType.VIEW_ENDED in recorded.types }

            assertEquals(
                listOf(
                    AdEventType.VIDEO_START, AdEventType.IMPRESSION, AdEventType.VIDEO_FIRST_QUARTILE,
                    AdEventType.VIDEO_MIDPOINT, AdEventType.VIEWABLE_IMPRESSION, AdEventType.VIDEO_PAUSE,
                    AdEventType.VIDEO_RESUME, AdEventType.VIDEO_UNMUTE, AdEventType.VIDEO_THIRD_QUARTILE,
                    AdEventType.VIDEO_COMPLETE, AdEventType.VIEW_ENDED,
                ),
                recorded.types,
            )
            assertTrue(recorded.all.all { it.format == org.prebid.mobile.events.AdEventFormat.VIDEO })
            assertTrue(recorded.all.last().durationMillis!! >= 2_000)
        } finally {
            org.prebid.mobile.events.AdEvents.removeListener(recorded)
        }
    }

    @Test
    fun videoSessionPlaysOnScreenAndTracksPlayback() = runTest {
        val player = FakePlayer().apply { durationMillis = 4_000 }
        val calls = Calls()
        val session = VideoSession(videoAd(), player, calls, muted = true, minExposure = 0.5, pollMillis = 5)
        session.start()
        assertEquals(true, player.muted)
        delay(30)
        assertFalse(player.isPlaying, "still loading")

        player.state = PlayerState.READY
        eventually { calls.all == listOf("started") }
        eventually { gets().containsAll(listOf("https://t/start", "https://imp/inline", "https://burl")) }
        assertFalse("https://t/q1" in gets())

        player.positionMillis = 2_100
        eventually { gets().containsAll(listOf("https://t/q1", "https://t/mid", "https://t/2s")) }
        assertFalse("https://t/q3" in gets())

        // Under half on screen: paused, then resumed.
        player.view.exposure = 0.4
        eventually { !player.isPlaying && "https://t/pause" in gets() }
        player.view.exposure = 1.0
        eventually { player.isPlaying && "https://t/resume" in gets() }

        // The app in the background, or its window without focus: paused as when off screen, as the native SDKs do.
        val pausesBefore = gets().count { it == "https://t/pause" }
        platform.views.focused = false
        eventually { !player.isPlaying && gets().count { it == "https://t/pause" } == pausesBefore + 1 }
        platform.views.focused = true
        eventually { player.isPlaying && gets().count { it == "https://t/resume" } == 2 }

        withContext(Dispatchers.Default) { session.onTapped() }
        assertEquals(listOf("https://landing?a=1&b=2"), platform.views.opened)
        eventually { "https://t/click" in gets() }

        // In the in-app browser: the video waits until the browser closes.
        platform.views.inAppBrowser = true
        val pauses = gets().count { it == "https://t/pause" }
        withContext(Dispatchers.Default) { session.onTapped() }
        assertEquals(listOf("https://landing?a=1&b=2"), platform.views.browsers.map { it.first })
        eventually { !player.isPlaying && gets().count { it == "https://t/pause" } == pauses + 1 }
        withContext(PrebidMobile.callbackDispatcher) { platform.views.closeBrowsers() }
        eventually { player.isPlaying }
        platform.views.inAppBrowser = false

        // A short video can end between two checks: the remaining quartiles go out with complete.
        player.state = PlayerState.ENDED
        eventually { calls.all.last() == "completed" }
        eventually { gets().containsAll(listOf("https://t/q3", "https://t/complete")) }
        assertEquals(1, gets().count { it == "https://t/start" })
        session.destroy()
        assertTrue(player.released)
    }

    // endregion
    // region full screen

    private class Events : FullScreenEvents {
        val all = mutableListOf<String>()
        override fun onDisplayed() { all += "displayed" }
        override fun onClicked() { all += "clicked" }
        override fun onClosed() { all += "closed" }
        override fun onFailed(error: PrebidAdError) { all += "failed" }
        override fun onReward(reward: Reward?) { all += "reward ${reward?.type}" }
    }

    private fun fullScreen(
        loaded: LoadedAd,
        player: FakePlayer?,
        rewarded: Boolean,
        events: Events,
        skip: Int = 10,
        options: VideoOptions = VideoOptions(skip, muted = false, soundButtonVisible = true),
    ): Pair<FullScreenSession, FakeScreen> {
        val session = FullScreenSession(loaded, player, rewarded, options, events, pollMillis = 5)
        val screen = FakeScreen().also { it.host = session }
        return session to screen
    }

    @Test
    fun interstitialVideoCountsDownThenSkipsToTheEndCard() = runTest {
        val companion = """<Creative><CompanionAds><Companion width="320" height="480">
            <HTMLResource><![CDATA[<p>end</p>]]></HTMLResource></Companion></CompanionAds></Creative>"""
        val player = FakePlayer().apply { state = PlayerState.READY; durationMillis = 20_000 }
        val events = Events()
        val (session, screen) = fullScreen(LoadedAd.Video(videoAd(companion = companion), RewardedRules()), player, false, events, skip = 3)
        withContext(Dispatchers.Default) { session.onScreenReady(screen) }
        assertEquals(player, screen.video)
        assertEquals(true to false, screen.sound)
        assertEquals(listOf("displayed"), events.all)

        player.positionMillis = 1_000
        eventually { screen.close == CloseMode.COUNTDOWN && screen.countdown == 2 }
        // Not closable during the countdown.
        withContext(Dispatchers.Default) { screen.host.onBackPressed() }
        assertFalse(screen.dismissed)

        player.positionMillis = 3_000
        eventually { screen.close == CloseMode.VISIBLE }
        // The skip button (⏭), as the native SDKs, while a video with an end card plays.
        assertTrue(screen.closeSkips)
        withContext(Dispatchers.Default) { screen.host.onCloseTapped() }
        eventually { "https://t/skip" in gets() }
        val card = assertNotNull(screen.creative)
        assertTrue(card.html!!.contains("<p>end</p>"))
        // The end card's close button is ✕.
        eventually { !screen.closeSkips }
        assertTrue(player.released)
        assertFalse(screen.dismissed)

        withContext(Dispatchers.Default) { screen.host.onCloseTapped() }
        assertTrue(screen.dismissed)
        assertEquals(listOf("displayed", "closed"), events.all)
    }

    /** iOS keeps a rewarded video and its end card open until the reward; Android lets the user leave without it. */
    @Test
    fun rewardedVideoWithAnEndCardClosesAsTheNativeSdkOfThePlatform() = runTest {
        val companion = """<Creative><CompanionAds><Companion width="320" height="480">
            <HTMLResource><![CDATA[<p>end</p>]]></HTMLResource></Companion></CompanionAds></Creative>"""
        val player = FakePlayer().apply { state = PlayerState.READY; durationMillis = 20_000 }
        val events = Events()
        val (session, screen) = fullScreen(LoadedAd.Video(videoAd(companion = companion), RewardedRules()), player, true, events)
        withContext(Dispatchers.Default) { session.onScreenReady(screen) }
        player.positionMillis = 9_000
        delay(30)
        assertEquals(CloseMode.HIDDEN, screen.close)
        player.positionMillis = 10_000
        if (platformIsIos) {
            delay(30)
            assertEquals(CloseMode.HIDDEN, screen.close)
        } else {
            eventually { screen.close == CloseMode.VISIBLE }
            assertTrue(screen.closeSkips)
        }
        player.state = PlayerState.ENDED
        eventually { screen.creative != null }
        delay(30)
        assertEquals(if (platformIsIos) CloseMode.HIDDEN else CloseMode.VISIBLE, screen.close)
        assertFalse(screen.closeSkips)
        withContext(Dispatchers.Default) { screen.host.onCloseTapped() }
        assertEquals(!platformIsIos, screen.dismissed)
        // Leaving the end card early earns nothing.
        assertEquals(if (platformIsIos) listOf("displayed") else listOf("displayed", "closed"), events.all)
        session.onScreenGone()
    }

    @Test
    fun skipOffsetOfTheVastWinsAndShortVideosCloseAtTheEnd() = runTest {
        val player = FakePlayer().apply { state = PlayerState.READY; durationMillis = 20_000 }
        val (session, screen) = fullScreen(LoadedAd.Video(videoAd(skip = """skipoffset="25%""""), RewardedRules()), player, false, Events())
        withContext(Dispatchers.Default) { session.onScreenReady(screen) }
        player.positionMillis = 1_000
        eventually { screen.close == CloseMode.COUNTDOWN && screen.countdown == 4 }

        val short = FakePlayer().apply { state = PlayerState.READY; durationMillis = 4_000 }
        val (shortSession, shortScreen) = fullScreen(LoadedAd.Video(videoAd(), RewardedRules()), short, false, Events())
        withContext(Dispatchers.Default) { shortSession.onScreenReady(shortScreen) }
        short.positionMillis = 3_500
        eventually { shortScreen.close == CloseMode.COUNTDOWN && shortScreen.countdown == 1 }
        short.state = PlayerState.ENDED
        eventually { shortScreen.close == CloseMode.VISIBLE }
    }

    @Test
    fun rewardedVideoRewardsAtThePlaybackEventAndClosesItself() = runTest {
        val player = FakePlayer().apply { state = PlayerState.READY; durationMillis = 10_000 }
        val events = Events()
        val rules = RewardedRules(Reward("coins", 1, null), videoEvent = PlaybackEvent.MIDPOINT, postRewardTime = 1, autoClose = true)
        val (session, screen) = fullScreen(LoadedAd.Video(videoAd(), rules), player, true, events)
        withContext(Dispatchers.Default) { session.onScreenReady(screen) }
        player.positionMillis = 4_000
        delay(30)
        assertEquals(CloseMode.HIDDEN, screen.close)
        player.positionMillis = 5_000
        eventually { "reward coins" in events.all }
        player.positionMillis = 6_000
        eventually { screen.dismissed }
        eventually { "https://t/close" in gets() }
        assertEquals(listOf("displayed", "reward coins", "closed"), events.all)
    }

    @Test
    fun rewardedVideoWithoutRulesRewardsAtTheEnd() = runTest {
        val player = FakePlayer().apply { state = PlayerState.READY; durationMillis = 10_000 }
        val events = Events()
        val (session, screen) = fullScreen(LoadedAd.Video(videoAd(), RewardedRules()), player, true, events)
        withContext(Dispatchers.Default) { session.onScreenReady(screen) }
        player.positionMillis = 9_000
        delay(30)
        assertFalse(events.all.any { it.startsWith("reward") })
        player.state = PlayerState.ENDED
        eventually { "reward null" in events.all && screen.close == CloseMode.VISIBLE }
        assertFalse(screen.dismissed)
    }

    // region end of the video, Watch Again, countdown ring

    @Test
    fun interstitialVideoClosesItselfAtTheEndWithAutoClose() = runTest {
        val player = FakePlayer().apply { state = PlayerState.READY; durationMillis = 4_000 }
        val events = Events()
        val options = VideoOptions(10, muted = false, soundButtonVisible = false, videoEnd = VideoEnd.CLOSE)
        val (session, screen) = fullScreen(LoadedAd.Video(videoAd(), RewardedRules()), player, false, events, options = options)
        withContext(Dispatchers.Default) { session.onScreenReady(screen) }
        player.positionMillis = 1_000
        eventually { gets().contains("https://t/start") }
        player.state = PlayerState.ENDED
        eventually { screen.dismissed }
        assertEquals(listOf("displayed", "closed"), events.all)
        // As iOS (benchmarks/golden): closing the video reports closeLinear, also when the SDK closes it.
        eventually { "https://t/close" in gets() }
    }

    @Test
    fun watchAgainPlaysTheVideoAgainFromTheStart() = runTest {
        val player = FakePlayer().apply { state = PlayerState.READY; durationMillis = 4_000 }
        val events = Events()
        val options = VideoOptions(10, muted = false, soundButtonVisible = false, videoEnd = VideoEnd.WATCH_AGAIN)
        val (session, screen) = fullScreen(LoadedAd.Video(videoAd(), RewardedRules()), player, false, events, options = options)
        withContext(Dispatchers.Default) { session.onScreenReady(screen) }
        player.positionMillis = 1_000
        eventually { gets().contains("https://t/start") }
        player.state = PlayerState.ENDED
        eventually { screen.watchAgainShown && screen.close == CloseMode.VISIBLE }
        assertFalse(screen.dismissed)

        withContext(Dispatchers.Default) { screen.host.onWatchAgainTapped() }
        assertFalse(screen.watchAgainShown)
        assertEquals(1, player.restarts)
        assertTrue(player.isPlaying)
        eventually { gets().count { it == "https://t/start" } == 2 }
        // Watched once already: the ad can still be closed, with no new skip countdown.
        player.positionMillis = 500
        delay(30)
        assertEquals(CloseMode.VISIBLE, screen.close)
        assertEquals(1, gets().count { it == "https://imp/inline" }, "the impression isn't repeated")

        player.state = PlayerState.ENDED
        eventually { screen.watchAgainShown }
        eventually { gets().count { it == "https://t/complete" } == 2 }
        withContext(Dispatchers.Default) { screen.host.onCloseTapped() }
        assertTrue(screen.dismissed)
        assertEquals(listOf("displayed", "closed"), events.all)
    }

    @Test
    fun theEndShowsTheCloseButtonByDefault() = runTest {
        val player = FakePlayer().apply { state = PlayerState.READY; durationMillis = 4_000 }
        val (session, screen) = fullScreen(LoadedAd.Video(videoAd(), RewardedRules()), player, false, Events())
        withContext(Dispatchers.Default) { session.onScreenReady(screen) }
        player.positionMillis = 1_000
        player.state = PlayerState.ENDED
        eventually { screen.close == CloseMode.VISIBLE }
        delay(30)
        assertFalse(screen.dismissed)
        assertFalse(screen.watchAgainShown)
        assertFalse(screen.progressEverShown)
    }

    @Test
    fun rewardedCountdownRunsToTheRewardPlusThePostRewardTime() = runTest {
        val player = FakePlayer().apply { state = PlayerState.READY; durationMillis = 10_000 }
        val rules = RewardedRules(Reward("coins", 1, null), videoEvent = PlaybackEvent.MIDPOINT, postRewardTime = 1)
        val options = VideoOptions(10, muted = false, soundButtonVisible = false, progressIndicator = true)
        val (session, screen) = fullScreen(LoadedAd.Video(videoAd(), rules), player, true, Events(), options = options)
        withContext(Dispatchers.Default) { session.onScreenReady(screen) }
        player.positionMillis = 1_000
        eventually { screen.progress == 5_000L }
        assertEquals(6_000L, screen.progressTotal)
        player.positionMillis = 7_000
        eventually { screen.progress == null }
        player.state = PlayerState.ENDED
        eventually { screen.close == CloseMode.VISIBLE }
        assertNull(screen.progress)
    }

    @Test
    fun interstitialCountdownRunsToTheEndOfTheVideo() = runTest {
        val player = FakePlayer().apply { state = PlayerState.READY; durationMillis = 8_000 }
        val options = VideoOptions(10, muted = false, soundButtonVisible = false, progressIndicator = true)
        val (session, screen) = fullScreen(LoadedAd.Video(videoAd(), RewardedRules()), player, false, Events(), options = options)
        withContext(Dispatchers.Default) { session.onScreenReady(screen) }
        player.positionMillis = 2_000
        eventually { screen.progress == 6_000L && screen.progressTotal == 8_000L }
    }

    @Test
    fun videoDefaults() {
        // The end of the video: the close button on both platforms, as Android.
        assertEquals(VideoEnd.CLOSE_BUTTON, VideoEnd.DEFAULT)
        assertEquals(platformIsIos, VideoOptions(10, false, false).showsProgressIndicator(rewarded = true))
        assertFalse(VideoOptions(10, false, false).showsProgressIndicator(rewarded = false))

        val delegate = object : org.prebid.mobile.api.mediation.PrebidMediationDelegate {
            override fun setResponseToLocalExtras(responseId: String, keywords: Map<String, String>) {}
            override fun handleKeywordsUpdate(keywords: Map<String, String>) {}
            override fun canPerformRefresh(): Boolean = false
        }
        val interstitial = org.prebid.mobile.api.mediation.MediationInterstitialAdUnit("i", setOf(AdUnitFormat.VIDEO), delegate)
        assertFalse(interstitial.isAutoCloseOnCompletionEnabled)
        assertEquals(VideoEnd.CLOSE_BUTTON, interstitial.videoOptions().videoEnd)
        assertFalse(interstitial.isVideoProgressIndicatorVisible)
        interstitial.isAutoCloseOnCompletionEnabled = false
        interstitial.isVideoProgressIndicatorVisible = true
        assertEquals(VideoEnd.WATCH_AGAIN, interstitial.videoOptions().videoEnd)
        assertEquals(true, interstitial.videoOptions().progressIndicator)
        assertEquals(platformIsIos, org.prebid.mobile.api.mediation.MediationRewardedAdUnit("r", delegate).isVideoProgressIndicatorVisible)
    }

    // endregion

    @Test
    fun rewardedHtmlRewardsOnItsEventUrlOrAfterItsTime() = runTest {
        val html = LoadedAd.Html(RenderableAd("<html/>", 320, 480, emptyList()), RewardedRules(bannerEvent = "rwdd://done", postRewardTime = 0))
        val events = Events()
        val (session, screen) = fullScreen(html, null, true, events)
        withContext(Dispatchers.Default) { session.onScreenReady(screen) }
        val surface = assertNotNull(screen.creative)
        withContext(Dispatchers.Default) { surface.session.onPageLoaded() }
        assertEquals(CloseMode.HIDDEN, screen.close)
        // Any other blocked navigation is not a reward.
        withContext(Dispatchers.Default) { surface.session.onNavigation("https://redirect", byUser = false) }
        withContext(Dispatchers.Default) { surface.session.onNavigation("rwdd://done", byUser = false) }
        eventually { screen.close == CloseMode.VISIBLE }
        assertEquals(listOf("displayed", "reward null"), events.all)
        assertTrue(platform.views.opened.isEmpty())

        val timed = LoadedAd.Html(RenderableAd("<html/>", 320, 480, emptyList()), RewardedRules(bannerTime = 0, postRewardTime = 0, autoClose = true))
        val timedEvents = Events()
        val (timedSession, timedScreen) = fullScreen(timed, null, true, timedEvents)
        withContext(Dispatchers.Default) { timedSession.onScreenReady(timedScreen) }
        eventually { timedScreen.dismissed }
        assertEquals(listOf("reward null", "closed"), timedEvents.all.filter { it != "displayed" })
    }

    // endregion
    // region loading

    private class FakeUi : InterstitialUi {
        override val context: PlatformContext? get() = null
        val players = mutableListOf<FakePlayer>()
        var playerState = PlayerState.READY
        override fun createPlayer(url: String) = FakePlayer(url).also { it.state = playerState; players += it }
        override fun present(presenter: Any?, host: FullScreenHost): Boolean {
            host.onScreenReady(FakeScreen().also { it.host = host })
            return true
        }
    }

    private fun videoAuction(adm: String) = auctionResponse(
        "appnexus" to listOf(
            bidJson(1.0, "appnexus", winner = true, cacheId = null, type = "video")
                .replace("\"adm\": \"<div/>\"", "\"adm\": ${PrebidJson.encodeToString(JsonPrimitive.serializer(), JsonPrimitive(adm))}")
                .replace("\"nurl\":", "\"burl\": \"https://burl\", \"nurl\":"),
        ),
    )

    @Test
    fun videoBidsLoadForVideoAdUnits() = runTest {
        http.respond = { if (it.method == "POST") HttpResponse(200, videoAuction(inline())) else HttpResponse(200, "") }
        val config = AdUnitConfig("c", mutableSetOf(AdFormat.INTERSTITIAL, AdFormat.VAST)).apply { isOriginalAdUnit = false; isRewarded = true }
        val loaded = RenderingLoader.load(config)
        val video = (loaded as LoadedAd.Video).ad
        assertEquals("https://media/640.mp4", video.mediaUrl)
        assertEquals(listOf("https://imp/inline", "https://burl", "https://imp/appnexus"), video.impressions)
        assertNull(loaded.rules.reward)
    }

    /** Plays every video at once; no web views. */
    private class VideoBannerUi : BannerUi {
        override val container: Any = FakeView()
        override fun createSurface(session: DisplaySession): CreativeSurface = error("unused")
        override fun show(surface: CreativeSurface) {}
        override fun createPlayer(url: String) = FakePlayer(url).also { it.state = PlayerState.READY }
        override fun showVideo(player: VideoPlayer, muted: Boolean, host: InlineVideoHost) {}
        override fun setMuted(muted: Boolean) {}
        override fun showPluginView(view: PlatformView) {}
    }

    @Test
    fun bannerVideoTakesTheSizeOfTheBidNotOfTheVideoFile() = runTest {
        // The media file is 640x360: the size it was encoded at, not the size of the ad's slot.
        val bid = videoAuction(inline()).replace("\"w\": 320, \"h\": 50", "\"w\": 300, \"h\": 250")
        http.respond = { if (it.method == "POST") HttpResponse(200, bid) else HttpResponse(200, "") }
        val banner = BannerController("c", AdSize(300, 250), VideoBannerUi()).apply {
            adUnitFormats = setOf(AdUnitFormat.VIDEO)
            refreshIntervalSeconds = 0
        }
        banner.loadAd()
        eventually { banner.creativeSize != null }
        assertEquals(AdSize(300, 250), banner.creativeSize)

        // A bid without a size: the banner's own size.
        val noSize = videoAuction(inline()).replace("\"w\": 320, \"h\": 50,", "")
        http.respond = { if (it.method == "POST") HttpResponse(200, noSize) else HttpResponse(200, "") }
        val unsized = BannerController("c", AdSize(300, 250), VideoBannerUi()).apply {
            adUnitFormats = setOf(AdUnitFormat.VIDEO)
            refreshIntervalSeconds = 0
        }
        unsized.loadAd()
        eventually { unsized.creativeSize != null }
        assertEquals(AdSize(300, 250), unsized.creativeSize)
        banner.destroy()
        unsized.destroy()
    }

    @Test
    fun aVideoPlacementMakesAVideoBannerUnlessTheFormatsWereSet() {
        val banner = BannerController("c", AdSize(300, 250), VideoBannerUi())
        assertEquals(setOf(AdUnitFormat.BANNER), banner.adUnitFormats)
        banner.setVideoPlacement(Signals.Placement.InFeed)
        assertEquals(setOf(AdUnitFormat.VIDEO), banner.adUnitFormats)
        assertEquals(Signals.Placement.InFeed, banner.config.videoPlacement)

        val both = setOf(AdUnitFormat.BANNER, AdUnitFormat.VIDEO)
        val multiformat = BannerController("c", AdSize(300, 250), VideoBannerUi()).apply { adUnitFormats = both }
        multiformat.setVideoPlacement(Signals.Placement.InBanner)
        assertEquals(both, multiformat.adUnitFormats)
        // An empty set is ignored, so it doesn't count as a choice.
        val ignored = BannerController("c", AdSize(300, 250), VideoBannerUi()).apply { adUnitFormats = emptySet() }
        ignored.setVideoPlacement(Signals.Placement.InBanner)
        assertEquals(setOf(AdUnitFormat.VIDEO), ignored.adUnitFormats)
    }

    @Test
    fun interstitialWaitsForThePlayerBeforeReportingLoaded() = runTest {
        http.respond = { if (it.method == "POST") HttpResponse(200, videoAuction(inline())) else HttpResponse(200, "") }
        val ui = FakeUi().apply { playerState = PlayerState.LOADING }
        val all = mutableListOf<String>()
        val unit = InterstitialController("c", ui, setOf(AdUnitFormat.VIDEO), rewarded = true).apply {
            rewardedListener = object : RewardedAdUnitListener {
                override fun onAdLoaded() { all += "loaded" }
                override fun onAdDisplayed() { all += "displayed" }
                override fun onAdFailed(error: PrebidAdError) { all += "failed ${error.resultCode}" }
                override fun onAdClicked() {}
                override fun onAdClosed() { all += "closed" }
                override fun onUserEarnedReward(reward: Reward?) { all += "reward" }
            }
        }
        unit.loadAd()
        eventually { ui.players.isNotEmpty() }
        delay(150)
        assertFalse(unit.isLoaded)
        ui.players.single().state = PlayerState.READY
        eventually { unit.isLoaded }
        assertEquals(listOf("loaded"), all)

        // A player that can't play fails the load with VAST error 405.
        ui.playerState = PlayerState.FAILED
        unit.loadAd()
        eventually { all.size == 2 }
        assertEquals("failed INVALID_AD_OBJECT", all.last())
        eventually { "https://err/inline?c=405" in gets() }
        assertTrue(ui.players.last().released)
    }

    // endregion
}
