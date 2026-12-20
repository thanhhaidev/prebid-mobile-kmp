package org.prebid.mobile

import org.prebid.mobile.internal.measurement.OpenMeasurement
import org.prebid.mobile.internal.skadn.StoreKitBridge

import kotlin.concurrent.Volatile
import org.prebid.mobile.internal.video.PlayerState
import org.prebid.mobile.internal.video.VideoPlayer
import kotlinx.coroutines.delay
import org.prebid.mobile.internal.AdvertisingSnapshot
import org.prebid.mobile.internal.ClickRegistration
import org.prebid.mobile.internal.ScreenWatcher
import org.prebid.mobile.internal.SkAdNetworkSnapshot
import org.prebid.mobile.internal.ViewInspector
import org.prebid.mobile.internal.ViewExposure
import org.prebid.mobile.internal.Box
import org.prebid.mobile.internal.AppSnapshot
import org.prebid.mobile.internal.DeviceSnapshot
import org.prebid.mobile.internal.GeoSnapshot
import org.prebid.mobile.internal.HttpNetworkException
import org.prebid.mobile.internal.HttpRequest
import org.prebid.mobile.internal.HttpResponse
import org.prebid.mobile.internal.HttpTransport
import org.prebid.mobile.internal.KeyValueStore
import org.prebid.mobile.internal.LocalCache
import org.prebid.mobile.internal.PlatformServices
import org.prebid.mobile.internal.SimpleLock

internal class FakeHttp : HttpTransport {
    // Trackers fire from several threads at once: record under a lock, read a snapshot.
    private val lock = SimpleLock()
    private val recorded = ArrayList<HttpRequest>()
    val requests: List<HttpRequest> get() = guarded { recorded.toList() }
    var respond: suspend (HttpRequest) -> HttpResponse = { HttpResponse(200, "{}") }

    override suspend fun execute(request: HttpRequest): HttpResponse {
        record(request)
        return respond(request)
    }

    fun record(request: HttpRequest) = guarded { recorded += request }

    fun clear() = guarded { recorded.clear() }

    private inline fun <T> guarded(block: () -> T): T {
        lock.lock()
        try {
            return block()
        } finally {
            lock.unlock()
        }
    }

    fun reply(status: Int, body: String) {
        respond = { HttpResponse(status, body) }
    }

    fun hang() {
        respond = { delay(60_000); HttpResponse(200, "{}") }
    }

    fun fail() {
        respond = { throw HttpNetworkException("No internet") }
    }
}

internal class FakeStore(val values: MutableMap<String, Any> = HashMap()) : KeyValueStore {
    override fun getString(key: String): String? = values[key]?.toString()
    override fun putString(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }

    override fun getInt(key: String): Int? = when (val v = values[key]) {
        is Int -> v
        is String -> v.toIntOrNull()
        else -> null
    }
}

internal class FakePlatform(
    override val http: FakeHttp = FakeHttp(),
    override val storage: FakeStore = FakeStore(),
    var advertisingSnapshot: AdvertisingSnapshot = AdvertisingSnapshot("ifa-123", limitAdTracking = false),
    var geo: GeoSnapshot? = null,
    override val views: FakeViews = FakeViews(),
    var skadn: SkAdNetworkSnapshot? = null,
    override var measurement: OpenMeasurement? = null,
    override var storeKit: StoreKitBridge? = null,
    var onWarmUp: suspend () -> Unit = {},
    var onPrepareDevice: suspend () -> Unit = {},
    var onPreloadAdvertising: suspend () -> Unit = {},
) : PlatformServices {
    override suspend fun warmUp() = onWarmUp()
    override suspend fun prepareDevice() = onPrepareDevice()
    override suspend fun preloadAdvertising() = onPreloadAdvertising()
    override fun location(): GeoSnapshot? = geo
    override fun skAdNetwork(): SkAdNetworkSnapshot? = skadn

    override fun device() = DeviceSnapshot(
        os = "TestOS", osVersion = "1.0", make = "Maker", model = "Model-X",
        screenWidth = 1080, screenHeight = 1920, pxRatio = 2.5f, language = "vi",
        userAgent = "TestUA/1.0", isTablet = false,
    )

    override fun app() = AppSnapshot(bundle = "com.example.app", name = "Example", version = "4.2")

    override suspend fun advertising() = advertisingSnapshot
}

/** A view of the platform for tests that need a real one (plugin renderers). */
internal expect fun newPlatformView(): PlatformView

/** Puts the SDK in a known state with a fake platform. */
internal fun setUpSdk(): FakePlatform {
    PrebidMobile.resetForTesting()
    TargetingParams.resetForTesting()
    LocalCache.clear()
    PrebidMobile.prebidServerAccountId = "account-1"
    PrebidMobile.prebidServerHost = "https://pbs.example.com/openrtb2/auction"
    PrebidMobilePluginRegister.clear()
    PrebidMediation.clear()
    org.prebid.mobile.internal.skadn.Skadn.impressionMillis = 5_000L
    val platform = FakePlatform()
    PrebidMobile.services = platform
    return platform
}

internal fun bidJson(
    price: Double,
    bidder: String,
    winner: Boolean,
    cacheId: String? = "cache-$bidder",
    exp: Int? = null,
    type: String = "banner",
): String {
    val keys = buildList {
        add("\"hb_pb_$bidder\": \"$price\"")
        add("\"hb_bidder_$bidder\": \"$bidder\"")
        if (winner) {
            add("\"hb_pb\": \"$price\"")
            add("\"hb_bidder\": \"$bidder\"")
            if (cacheId != null) add("\"hb_cache_id\": \"$cacheId\"")
        }
    }.joinToString(",")
    val cache = if (cacheId != null) "\"cache\": {\"bids\": {\"url\": \"https://cache/$cacheId\", \"cacheId\": \"$cacheId\"}}," else ""
    val expField = if (exp != null) "\"exp\": $exp," else ""
    return """
        {"id": "bid-$bidder", "impid": "imp", "price": $price, "adm": "<div/>", "crid": "crid-$bidder", "adid": "ad-$bidder",
         "nurl": "https://nurl/$bidder", "w": 320, "h": 50, $expField
         "ext": {"prebid": {$cache "type": "$type", "targeting": {$keys},
                 "events": {"win": "https://win/$bidder", "imp": "https://imp/$bidder"}}}}
    """.trimIndent()
}

internal fun auctionResponse(vararg seats: Pair<String, List<String>>): String =
    """{"id": "resp-1", "cur": "USD", "seatbid": [${
        seats.joinToString(",") { (seat, bids) -> """{"seat": "$seat", "bid": [${bids.joinToString(",")}]}""" }
    }]}"""

/** A view hierarchy made of [FakeView]s. */
internal class FakeView(var exposure: Double = 1.0, val children: MutableList<FakeView> = mutableListOf()) {
    /** What MRAID 3 sees: a 320x50 ad, shown from the top by [exposure], unless set. */
    var visible: Box? = null
    var occlusions: List<Box> = emptyList()
    var html: String? = null
    val isWebView get() = html != null
    var clickAction: (() -> Unit)? = null
}

internal class FakeViews : ViewInspector {
    val opened = mutableListOf<String>()
    var screen: FakeView? = null
    var screenWatchers = 0

    override fun findWebView(root: Any): Any? {
        val view = root as FakeView
        if (view.isWebView) return view
        return view.children.firstNotNullOfOrNull { findWebView(it) }
    }

    override fun findWebViews(root: Any): List<Any> {
        val view = root as? FakeView ?: return emptyList()
        return (if (view.isWebView) listOf(view) else emptyList<Any>()) + view.children.flatMap { findWebViews(it) }
    }

    /** Text assets of fake custom native format ads, by ad. */
    val customNativeTexts = HashMap<Any, Map<String, String>>()
    override fun customNativeText(ad: Any, key: String): String? = customNativeTexts[ad]?.get(key)

    override suspend fun innerHtml(webView: Any): String? = (webView as FakeView).html
    /** False: the app is in the background (iOS) or its window lost focus (Android). */
    var focused = true

    override fun viewExposure(view: Any, focused: Boolean): ViewExposure {
        val v = view as FakeView
        if (v.exposure <= 0.0 || (focused && !this.focused)) return ViewExposure.NONE
        return ViewExposure(v.exposure, v.visible ?: Box(0.0, 0.0, 320.0, 50.0 * v.exposure), v.occlusions)
    }

    override fun watchNewScreens(): ScreenWatcher {
        screenWatchers++
        return object : ScreenWatcher {
            override fun current(): Any? = screen
            override fun close() { screenWatchers-- }
        }
    }

    override fun onClick(view: Any, action: () -> Unit): ClickRegistration {
        (view as FakeView).clickAction = action
        return ClickRegistration { view.clickAction = null }
    }

    override fun openUrl(url: String): Boolean { opened += url; return true }

    /** When set, web click-throughs open in a pretend in-app browser, listed in [browsers] until [closeBrowsers]. */
    @Volatile var inAppBrowser = false
    val browsers = mutableListOf<Pair<String, () -> Unit>>()

    override fun openInAppBrowser(url: String, onClosed: () -> Unit): Boolean {
        if (!inAppBrowser) return false
        browsers += url to onClosed
        return true
    }

    /** The videos of MRAID playVideo playing in the pretend full-screen player, until [closeVideos]. */
    val videos = mutableListOf<Pair<String, () -> Unit>>()

    override fun playVideo(url: String, onClosed: () -> Unit): Boolean {
        videos += url to onClosed
        return true
    }

    /** The user closes the video players. */
    fun closeVideos() {
        val open = videos.toList()
        videos.clear()
        open.forEach { it.second() }
    }

    /** The user closes the open in-app browsers. */
    fun closeBrowsers() {
        val open = browsers.toList()
        browsers.clear()
        open.forEach { it.second() }
    }
}

/** A [VideoPlayer] the test drives: set [state], [positionMillis] and [durationMillis]. */
internal class FakePlayer(val url: String = "https://video.mp4") : VideoPlayer {
    override val view = FakeView()
    @Volatile override var state = PlayerState.LOADING
    @Volatile override var positionMillis = 0L
    @Volatile override var durationMillis = 0L
    @Volatile override var isPlaying = false
    @Volatile var muted: Boolean? = null
    @Volatile var released = false
    override fun play() { isPlaying = true }
    override fun pause() { isPlaying = false }
    override fun setMuted(muted: Boolean) { this.muted = muted }
    override fun release() { released = true; isPlaying = false }
    @Volatile var restarts = 0
    override fun restart() { restarts++; positionMillis = 0; state = PlayerState.READY }
}
