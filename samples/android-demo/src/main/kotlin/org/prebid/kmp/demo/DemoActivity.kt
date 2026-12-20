package org.prebid.kmp.demo

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.prebid.mobile.AdSize
import org.prebid.mobile.AdUnitFormat
import org.prebid.mobile.BannerView
import org.prebid.mobile.BannerViewListener
import org.prebid.mobile.InterstitialAdUnitListener
import org.prebid.mobile.InterstitialRenderingAdUnit
import org.prebid.mobile.LogLevel
import org.prebid.mobile.PlatformContext
import org.prebid.mobile.PlatformView
import org.prebid.mobile.PluginAdUnit
import org.prebid.mobile.PluginBid
import org.prebid.mobile.PluginInterstitialController
import org.prebid.mobile.PluginInterstitialListener
import org.prebid.mobile.PrebidAdError
import org.prebid.mobile.PrebidMobile
import org.prebid.mobile.PrebidMobilePluginRegister
import org.prebid.mobile.PrebidMobilePluginRenderer
import org.prebid.mobile.Reward
import org.prebid.mobile.RewardedAdUnit
import org.prebid.mobile.RewardedAdUnitListener

/** A plugin renderer: draws the bids made for it ("render-plugin") as a native label. */
private class DemoRenderer : PrebidMobilePluginRenderer {
    override val name = "DemoRenderer"
    override val version = "1.0"
    override val dataJson: String = """{"demo": true}"""
    override val sendsWinNotice = false

    override fun isSupportRenderingFor(adUnit: PluginAdUnit) = !adUnit.isInterstitial

    override fun createBannerView(container: PlatformView, bid: PluginBid, listener: BannerViewListener): PlatformView =
        TextView(container.context).apply {
            text = "Drawn by DemoRenderer: ${bid.width}x${bid.height}, \$${bid.price}"
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            setBackgroundColor(0x33AF52DE)
            post { listener.onAdLoaded(); listener.onAdDisplayed() }
        }

    override fun createInterstitialController(
        context: PlatformContext?,
        bid: PluginBid,
        listener: PluginInterstitialListener,
    ): PluginInterstitialController? = null
}

/**
 * Rendering API demo: banners (HTML and video), interstitials and rewarded ads from the local mock server
 * (`scripts/mock_pbs.py 18765 video.mp4`, reached through `adb reverse tcp:18765 tcp:18765`).
 */
class DemoActivity : Activity() {
    private lateinit var log: TextView
    private val banners = mutableListOf<BannerView>()
    private val units = mutableListOf<Pair<() -> Unit, () -> Unit>>()
    private val lines = ArrayDeque<String>()

    private inner class Events(val name: String) : BannerViewListener, InterstitialAdUnitListener, RewardedAdUnitListener {
        private fun add(text: String) {
            Log.i("PrebidDemo", "$name $text")
            lines.addLast("$name: $text")
            while (lines.size > 14) lines.removeFirst()
            log.text = lines.joinToString("\n")
        }
        override fun onAdLoaded() = add("loaded")
        override fun onAdDisplayed() = add("displayed")
        override fun onAdFailed(error: PrebidAdError) = add("failed ${error.resultCode} ${error.message}")
        override fun onAdClicked() = add("clicked")
        override fun onAdClosed() = add("closed")
        override fun onUserEarnedReward(reward: Reward?) = add("reward ${reward?.type} ${reward?.count}")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            // Edge-to-edge (target SDK 35+): keep the content out from under the status bar.
            fitsSystemWindows = true
        }
        log = TextView(this).apply { text = "Prebid KMP rendering demo"; typeface = Typeface.MONOSPACE; textSize = 11f }

        PrebidMobile.prebidServerAccountId = "demo"
        PrebidMobile.prebidServerHost = "http://127.0.0.1:18765/openrtb2/auction"
        PrebidMobile.logLevel = LogLevel.DEBUG
        PrebidMobile.initializeSdk(applicationContext) { Log.i("PrebidDemo", "init $it") }
        PrebidMobilePluginRegister.registerPlugin(DemoRenderer())

        val banner = BannerView(this, "render-banner", AdSize(320, 50)).apply {
            listener = Events("banner")
            autoRefreshDelaySeconds = 0
        }
        // `adb shell am start -n org.prebid.kmp.demo/.DemoActivity --ez cover true` lays an opaque view over
        // the banner: the SDK must then report no impression.
        val slot = FrameLayout(this)
        slot.addView(banner, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        if (intent.getBooleanExtra("cover", false)) {
            slot.addView(View(this).apply { setBackgroundColor(0xFF444444.toInt()) })
        }
        root.addView(slot, LinearLayout.LayoutParams(dp(320), dp(50)).apply { topMargin = dp(16) })

        val videoBanner = BannerView(this, "render-video-banner", AdSize(300, 250)).apply {
            adUnitFormats = setOf(AdUnitFormat.VIDEO)
            listener = Events("video-banner")
            autoRefreshDelaySeconds = 0
        }
        root.addView(videoBanner, LinearLayout.LayoutParams(dp(300), dp(250)).apply { topMargin = dp(8) })
        banners += listOf(banner, videoBanner)

        val grid = GridLayout(this).apply { columnCount = 3 }
        fun add(title: String, load: () -> Unit, show: () -> Unit) {
            units += load to show
            grid.addView(Button(this).apply {
                text = title
                isAllCaps = false
                setOnClickListener {
                    show()
                    // Load the next one for the next tap.
                    postDelayed(load, 1_000)
                }
            })
        }
        fun interstitial(title: String, configId: String, formats: Set<AdUnitFormat>) {
            val unit = InterstitialRenderingAdUnit(this, configId, formats).apply {
                listener = Events(title)
                skipDelay = 5
                isSoundButtonVisible = true
            }
            add(title, unit::loadAd, unit::show)
        }
        fun rewarded(title: String, configId: String) {
            val unit = RewardedAdUnit(this, configId).apply {
                listener = Events(title)
                isSoundButtonVisible = true
            }
            add(title, unit::loadAd, unit::show)
        }
        interstitial("interstitial", "render-interstitial", setOf(AdUnitFormat.BANNER))
        interstitial("video-int", "render-video-interstitial", setOf(AdUnitFormat.VIDEO))
        interstitial("wrapper", "render-video-wrapper", setOf(AdUnitFormat.VIDEO))
        rewarded("rewarded", "render-rewarded")
        rewarded("rewarded-html", "render-rewarded-html")
        root.addView(grid, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })
        val plugin = BannerView(this, "render-plugin", AdSize(320, 50)).apply {
            listener = Events("plugin")
            autoRefreshDelaySeconds = 0
        }
        root.addView(plugin, LinearLayout.LayoutParams(dp(320), dp(50)).apply { topMargin = dp(8) })
        banners += plugin
        root.addView(log, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT).apply {
            topMargin = dp(8)
            leftMargin = dp(16)
        })
        setContentView(root)

        banners.forEach { it.loadAd() }
        units.forEach { (load, _) -> load() }
    }

    override fun onDestroy() {
        banners.forEach { it.destroy() }
        super.onDestroy()
    }
}
