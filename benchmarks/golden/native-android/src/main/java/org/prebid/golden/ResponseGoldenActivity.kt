package org.prebid.golden

import android.app.Activity
import android.app.Application
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import org.prebid.mobile.AdSize
import org.prebid.mobile.BannerAdUnit
import org.prebid.mobile.InStreamVideoAdUnit
import org.prebid.mobile.NativeAdUnit
import org.prebid.mobile.NativeTitleAsset
import org.prebid.mobile.PrebidMobile
import org.prebid.mobile.PrebidNativeAd
import org.prebid.mobile.PrebidNativeAdEventListener
import org.prebid.mobile.api.data.AdUnitFormat
import org.prebid.mobile.api.data.BidInfo
import org.prebid.mobile.api.exceptions.AdException
import org.prebid.mobile.api.rendering.BannerView
import org.prebid.mobile.api.rendering.InterstitialAdUnit
import org.prebid.mobile.api.rendering.listeners.BannerViewListener
import org.prebid.mobile.api.rendering.listeners.InterstitialAdUnitListener
import java.net.HttpURLConnection
import java.net.URL
import java.util.EnumSet
import kotlin.concurrent.thread

/**
 * Lets prebid-mobile-android handle each response of benchmarks/golden/responses.json, served by
 * benchmarks/golden/response_server.py, and sends the server what the SDK reported. The server keeps the tracking
 * requests the SDK made. Keep the scenarios in step with benchmarks/golden/native-ios and prebid-mobile-kmp's
 * GoldenResponseTest.
 */
class ResponseGoldenActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var root: FrameLayout
    private val keep = mutableListOf<Any>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = FrameLayout(this)
        setContentView(root)
        closeBrowsers()
        PrebidMobile.setPrebidServerAccountId("golden-account")
        PrebidMobile.setDisableStatusCheck(true)
        PrebidMobile.initializeSdk(applicationContext, "$SERVER/openrtb2/auction") { run(0) }
    }

    private fun run(index: Int) {
        if (index == scenarios.size) {
            thread { http("GET", "/done"); Log.i(TAG, "DONE") }
            return
        }
        val (name, start) = scenarios[index]
        thread {
            http("GET", "/scenario/$name")
            main.post {
                start { result ->
                    thread {
                        http("POST", "/result/$name", result.toString())
                        Log.i(TAG, "$name: $result")
                        main.post { run(index + 1) }
                    }
                }
            }
        }
    }

    private fun bidInfo(info: BidInfo) = JSONObject().apply {
        put("resultCode", info.resultCode.name)
        put("keywords", info.targetingKeywords?.let { JSONObject(it.toSortedMap() as Map<*, *>) } ?: JSONObject.NULL)
        put("exp", info.exp ?: JSONObject.NULL)
        put("nativeCacheId", info.nativeCacheId ?: JSONObject.NULL)
        put("events", JSONObject((info.events ?: emptyMap()).toSortedMap() as Map<*, *>))
    }

    private fun events(list: List<String>) = JSONObject().put("events", JSONArray(list))

    private val scenarios: List<Pair<String, (done: (JSONObject) -> Unit) -> Unit>> = listOf(
        "banner_win" to { done -> BannerAdUnit("cfg-banner", 320, 50).also { keep += it }.fetchDemand { done(bidInfo(it)) } },
        "bids_without_winner" to { done -> BannerAdUnit("cfg-banner", 320, 50).also { keep += it }.fetchDemand { done(bidInfo(it)) } },
        "no_bids" to { done -> BannerAdUnit("cfg-banner", 320, 50).also { keep += it }.fetchDemand { done(bidInfo(it)) } },
        "no_content" to { done -> BannerAdUnit("cfg-banner", 320, 50).also { keep += it }.fetchDemand { done(bidInfo(it)) } },
        "server_error" to { done -> BannerAdUnit("cfg-banner", 320, 50).also { keep += it }.fetchDemand { done(bidInfo(it)) } },
        "native_win" to { done ->
            NativeAdUnit("cfg-native").apply { addAsset(NativeTitleAsset().apply { setLength(90); isRequired = true }) }
                .also { keep += it }.fetchDemand { done(bidInfo(it)) }
        },
        // The app shows the native ad: read back from the cache, on screen.
        "native_shown" to { done -> showNative(clicks = false, done) },
        "native_click" to { done -> showNative(clicks = true, done) },
        "video_win" to { done -> InStreamVideoAdUnit("cfg-video", 640, 480).also { keep += it }.fetchDemand { done(bidInfo(it)) } },
        "rendering_banner" to { done -> banner("cfg-rendering-banner", done) },
        "rendering_banner_no_bids" to { done -> banner("cfg-rendering-banner-none", done) },
        // Prebid Cache: called when the ad is shown, and the markup read from it when the bid has none.
        "rendering_cache_win" to { done -> banner("cfg-rendering-banner", done) },
        "rendering_cached_markup" to { done -> banner("cfg-rendering-banner", done) },
        // A tap on the creative's link, and the creative's own MRAID calls.
        "html_click" to { done -> banner("cfg-rendering-banner", done, settleMs = 5_000, tap = true) },
        "mraid_open" to { done -> banner("cfg-rendering-banner", done, settleMs = 5_000) },
        "mraid_expand" to { done -> banner("cfg-rendering-banner", done, settleMs = 6_000) },
        "mraid_resize" to { done -> banner("cfg-rendering-banner", done, settleMs = 6_000) },
        "mraid_unload" to { done -> banner("cfg-rendering-banner", done, settleMs = 6_000) },
        "mraid_two_part" to { done -> banner("cfg-rendering-banner", done, settleMs = 8_000) },
        // The creative plays a video full screen; the user closes the player 2 seconds later.
        "mraid_play_video" to { done -> banner("cfg-rendering-banner", done, settleMs = 12_000) },
        // Last: their screens stay on top.
        "rendering_interstitial" to { done ->
            interstitial(InterstitialAdUnit(this, "cfg-rendering-interstitial"), SETTLE_MS, done)
        },
        // The 4-second video plays to the end: VAST tracking.
        "rendering_video_interstitial" to { done ->
            interstitial(InterstitialAdUnit(this, "cfg-rendering-video", EnumSet.of(AdUnitFormat.VIDEO)), VIDEO_SETTLE_MS, done)
        },
        // A tap on the video a second in: its click-through opens the SDK's browser, closed 2 seconds later.
        "video_click" to { done ->
            interstitial(
                InterstitialAdUnit(this, "cfg-rendering-video", EnumSet.of(AdUnitFormat.VIDEO)), VIDEO_SETTLE_MS + 2_000, done,
                tapVideo = true,
            )
        },
        // The video plays to the end, then its end card shows; a tap on the end card's link opens its click-through,
        // closed 2 seconds later.
        "video_end_card" to { done ->
            interstitial(
                InterstitialAdUnit(this, "cfg-rendering-video", EnumSet.of(AdUnitFormat.VIDEO)), VIDEO_SETTLE_MS + 6_000, done,
                tapEndCard = true,
            )
        },
    )

    /** Reads the native ad back from the cache and shows it; [clicks]: taps it once it has been on screen. */
    private fun showNative(clicks: Boolean, done: (JSONObject) -> Unit) {
        NativeAdUnit("cfg-native").apply { addAsset(NativeTitleAsset().apply { setLength(90); isRequired = true }) }
            .also { keep += it }.fetchDemand { info ->
                val seen = mutableListOf<String>()
                val ad = info.nativeCacheId?.let { PrebidNativeAd.create(it) }
                if (ad != null) {
                    seen += "created"
                    val view = TextView(this).apply { text = "golden native ad" }
                    keep += ad
                    root.removeAllViews()
                    root.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, 300))
                    ad.registerView(view, listOf(view), object : PrebidNativeAdEventListener {
                        override fun onAdClicked() { seen += "clicked" }
                        override fun onAdImpression() { seen += "impression" }
                        override fun onAdExpired() { seen += "expired" }
                    })
                    if (clicks) main.postDelayed({ view.performClick() }, 2_000)
                }
                main.postDelayed({ done(events(seen)) }, SETTLE_MS + if (clicks) 2_000 else 0)
            }
    }

    private fun interstitial(
        unit: InterstitialAdUnit,
        settleMs: Long,
        done: (JSONObject) -> Unit,
        tapVideo: Boolean = false,
        tapEndCard: Boolean = false,
    ) {
        val seen = mutableListOf<String>()
        keep += unit
        unit.setInterstitialAdUnitListener(object : InterstitialAdUnitListener {
            override fun onAdLoaded(ad: InterstitialAdUnit) { seen += "loaded"; ad.show() }
            override fun onAdDisplayed(ad: InterstitialAdUnit) {
                seen += "displayed"
                if (tapVideo) main.postDelayed({ tapVideo() }, 1_000)
                if (tapEndCard) main.postDelayed({ tapEndCard() }, 7_000)
                main.postDelayed({ done(events(seen)) }, settleMs)
            }
            override fun onAdFailed(ad: InterstitialAdUnit, e: AdException) { seen += "failed"; main.postDelayed({ done(events(seen)) }, settleMs) }
            override fun onAdClicked(ad: InterstitialAdUnit) { seen += "clicked" }
            override fun onAdClosed(ad: InterstitialAdUnit) { seen += "closed" }
        })
        unit.loadAd()
    }

    /** The SDK's click-through browser or video player, closed with its close button or Back 2 seconds after it opens. */
    private fun closeBrowsers() {
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                if (activity.javaClass.simpleName != "AdBrowserActivity") return
                main.postDelayed({
                    fun close(view: View): View? = when {
                        view.contentDescription == "close" -> view
                        view is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { close(view.getChildAt(it)) }
                        else -> null
                    }
                    // The video player of MRAID playVideo has no close button: Back closes it.
                    @Suppress("DEPRECATION")
                    close(activity.window.decorView)?.performClick() ?: activity.onBackPressed()
                }, 2_000)
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    /** A tap on the interstitial's video, which the SDK shows in a window of its own. */
    private fun tapVideo() {
        fun video(view: View): View? = when {
            view.javaClass.simpleName == "VideoCreativeView" -> view
            view is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { video(view.getChildAt(it)) }
            else -> null
        }
        if (Build.VERSION.SDK_INT < 29) return Log.e(TAG, "the video tap needs API 29").let {}
        // The newest window: the previous scenario's video stays on screen under it.
        val view = WindowInspector.getGlobalWindowViews().asReversed().firstNotNullOfOrNull { video(it) }
        view?.performClick() ?: Log.e(TAG, "no video to tap")
    }

    /** A tap on the end card of the interstitial's video: the web view in the SDK's newest window. */
    private fun tapEndCard() {
        fun webView(view: View): View? = when (view) {
            is WebView -> view
            is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { webView(view.getChildAt(it)) }
            else -> null
        }
        if (Build.VERSION.SDK_INT < 29) return Log.e(TAG, "the end card tap needs API 29").let {}
        val window = WindowInspector.getGlobalWindowViews().asReversed().firstOrNull { webView(it) != null }
        window?.let(::tap) ?: Log.e(TAG, "no end card to tap")
    }

    /** A user's tap in the middle of the ad's web view. */
    private fun tap(view: View) {
        fun webView(view: View): WebView? = when (view) {
            is WebView -> view
            is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { webView(view.getChildAt(it)) }
            else -> null
        }
        val web = webView(view) ?: run { Log.e(TAG, "no web view to tap"); return }
        val x = web.width / 2f
        val y = web.height / 2f
        val down = SystemClock.uptimeMillis()
        web.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, y, 0))
        web.dispatchTouchEvent(MotionEvent.obtain(down, down + 50, MotionEvent.ACTION_UP, x, y, 0))
    }

    private fun banner(configId: String, done: (JSONObject) -> Unit, settleMs: Long = SETTLE_MS, tap: Boolean = false) {
        val seen = mutableListOf<String>()
        val view = BannerView(this, configId, AdSize(320, 50))
        keep += view
        root.removeAllViews()
        root.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        view.setBannerListener(object : BannerViewListener {
            override fun onAdLoaded(bannerView: BannerView) { seen += "loaded" }
            override fun onAdDisplayed(bannerView: BannerView) {
                seen += "displayed"
                if (tap) main.postDelayed({ tap(bannerView) }, 1_000)
                main.postDelayed({ done(events(seen)) }, settleMs)
            }
            override fun onAdFailed(bannerView: BannerView, exception: AdException) { seen += "failed"; main.postDelayed({ done(events(seen)) }, settleMs) }
            override fun onAdClicked(bannerView: BannerView) { seen += "clicked" }
            override fun onAdClosed(bannerView: BannerView) { seen += "closed" }
        })
        view.loadAd()
    }

    private fun http(method: String, path: String, body: String? = null) {
        val connection = URL(SERVER + path).openConnection() as HttpURLConnection
        connection.requestMethod = method
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(body.toByteArray()) }
        }
        connection.inputStream.use { it.readBytes() }
        connection.disconnect()
    }

    companion object {
        private const val TAG = "Golden"
        /** `adb reverse` maps it to the server on the computer. */
        private const val SERVER = "http://127.0.0.1:8791"
        /** How long the SDK may go on tracking once the ad is on screen. */
        private const val SETTLE_MS = 3_000L
        /** The video's 4 seconds, then as long again. */
        private const val VIDEO_SETTLE_MS = 8_000L
    }
}
