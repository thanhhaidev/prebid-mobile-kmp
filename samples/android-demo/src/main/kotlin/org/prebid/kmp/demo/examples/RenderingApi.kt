package org.prebid.kmp.demo.examples

import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.webkit.WebView
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.prebid.kmp.demo.AdExample
import org.prebid.kmp.demo.EventKind
import org.prebid.kmp.demo.ExampleHost
import org.prebid.kmp.demo.dp
import org.prebid.kmp.demo.PrebidEvents
import org.prebid.mobile.AdSize
import org.prebid.mobile.AdUnitFormat
import org.prebid.mobile.BannerView
import org.prebid.mobile.BannerViewListener
import org.prebid.mobile.api.eid.ExtendedIdProvider
import org.prebid.mobile.ExternalUserId
import org.prebid.mobile.InterstitialRenderingAdUnit
import org.prebid.mobile.NativeAdUnit
import org.prebid.mobile.PlatformContext
import org.prebid.mobile.PlatformView
import org.prebid.mobile.PluginAdUnit
import org.prebid.mobile.PluginBid
import org.prebid.mobile.PluginInterstitialController
import org.prebid.mobile.PluginInterstitialListener
import org.prebid.mobile.PrebidMobilePluginRegister
import org.prebid.mobile.PrebidMobilePluginRenderer
import org.prebid.mobile.PrebidNativeAd
import org.prebid.mobile.PrebidNativeAdEventListener
import org.prebid.mobile.RewardedAdUnit
import org.prebid.mobile.TargetingParams
import org.prebid.mobile.eventhandlers.GamBannerEventHandler
import org.prebid.mobile.eventhandlers.GamInterstitialEventHandler
import org.prebid.mobile.eventhandlers.GamRewardedEventHandler
import java.net.URL
import java.util.UUID
import kotlin.concurrent.thread

// The rendering API: Prebid renders the winning bid itself. With a GAM ad unit, GAM is the primary ad server and
// Prebid renders only when GAM's Prebid line item wins (event handlers); without one, it is In-App (no ad server).

class RenderingBanner(
    private val configId: String,
    private val size: AdSize,
    private val formats: Set<AdUnitFormat> = setOf(AdUnitFormat.BANNER),
    private val gamAdUnit: String? = null,
    private val pluginRenderer: Boolean = false,
    private val extendedIds: Boolean = false,
) : AdExample() {
    private var banner: BannerView? = null
    private val renderer = SampleRenderer()
    private val idProvider = SampleExtendedIdProvider()

    override fun load(host: ExampleHost) {
        destroy()
        if (pluginRenderer) {
            PrebidMobilePluginRegister.registerPlugin(renderer)
            host.log("Registered plugin renderer ${renderer.name} ${renderer.version}")
        }
        if (extendedIds) {
            TargetingParams.registerExtendedIdProvider(idProvider)
            host.log("Registered ExtendedIdProvider ${idProvider.providerInfo.name}")
        }
        val view = if (gamAdUnit != null) {
            BannerView(host.activity, configId, GamBannerEventHandler(host.activity, gamAdUnit, size))
        } else {
            BannerView(host.activity, configId, size)
        }
        view.adUnitFormats = formats
        view.autoRefreshDelaySeconds = host.refreshSeconds
        view.listener = PrebidEvents(host)
        banner = view
        host.container.addView(view, FrameLayout.LayoutParams(host.activity.dp(size.width), host.activity.dp(size.height), Gravity.CENTER))
        view.loadAd()
    }

    override fun destroy() {
        banner?.destroy()
        banner = null
        if (pluginRenderer) PrebidMobilePluginRegister.unregisterPlugin(renderer)
        if (extendedIds) TargetingParams.unregisterExtendedIdProvider(idProvider)
    }
}

class RenderingInterstitial(
    private val configId: String,
    private val formats: Set<AdUnitFormat>,
    private val gamAdUnit: String? = null,
) : AdExample() {
    override val isFullScreen = true
    private var adUnit: InterstitialRenderingAdUnit? = null

    override fun load(host: ExampleHost) {
        destroy()
        adUnit = (if (gamAdUnit != null) {
            InterstitialRenderingAdUnit(host.activity, configId, formats, GamInterstitialEventHandler(host.activity, gamAdUnit))
        } else {
            InterstitialRenderingAdUnit(host.activity, configId, formats)
        }).apply {
            listener = PrebidEvents(host)
            if (AdUnitFormat.VIDEO in formats) isSoundButtonVisible = true
            loadAd()
        }
    }

    override fun show(host: ExampleHost) {
        adUnit?.takeIf { it.isLoaded }?.show() ?: host.log("Not loaded yet", EventKind.ERROR)
    }

    override fun destroy() {
        adUnit?.destroy()
        adUnit = null
    }
}

class RenderingRewarded(private val configId: String, private val gamAdUnit: String? = null) : AdExample() {
    override val isFullScreen = true
    private var adUnit: RewardedAdUnit? = null

    override fun load(host: ExampleHost) {
        destroy()
        adUnit = (if (gamAdUnit != null) {
            RewardedAdUnit(host.activity, configId, GamRewardedEventHandler(host.activity, gamAdUnit))
        } else {
            RewardedAdUnit(host.activity, configId)
        }).apply {
            listener = PrebidEvents(host)
            isSoundButtonVisible = true
            loadAd()
        }
    }

    override fun show(host: ExampleHost) {
        adUnit?.takeIf { it.isLoaded }?.show() ?: host.log("Not loaded yet", EventKind.ERROR)
    }

    override fun destroy() {
        adUnit?.destroy()
        adUnit = null
    }
}

/** In-App native: the app fetches the native bid and draws it from the SDK's cache. */
class InAppNative(private val configId: String) : AdExample() {
    private var adUnit: NativeAdUnit? = null
    private var nativeAd: PrebidNativeAd? = null

    override fun load(host: ExampleHost) {
        destroy()
        adUnit = NativeAdUnit(configId).apply {
            nativeParameters.demoAssets()
            fetchDemand { info ->
                host.logResult(info)
                val cacheId = info.nativeCacheId ?: info.targetingKeywords?.get("hb_cache_id_local") ?: return@fetchDemand
                val ad = PrebidNativeAd.create(cacheId) ?: return@fetchDemand host.log("No native ad in the cache", EventKind.ERROR)
                nativeAd = ad
                NativeAdView.render(host, ad)
            }
        }
    }

    override fun destroy() {
        nativeAd?.unregisterView()
        adUnit?.destroy()
        nativeAd = null
        adUnit = null
    }
}

/** Draws a `PrebidNativeAd` like the native layout of Prebid's demo apps, and registers it for tracking. */
object NativeAdView {
    fun render(host: ExampleHost, ad: PrebidNativeAd) {
        val context = host.activity
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(host.activity.dp(12), host.activity.dp(12), host.activity.dp(12), host.activity.dp(12))
            background = GradientDrawable().apply {
                cornerRadius = host.activity.dp(12).toFloat()
                setColor(Color.WHITE)
                setStroke(host.activity.dp(1), 0xFFE0E0E0.toInt())
            }
        }
        val header = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val icon = ImageView(context)
        header.addView(icon, LinearLayout.LayoutParams(host.activity.dp(44), host.activity.dp(44)))
        val titles = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(host.activity.dp(10), 0, 0, 0) }
        val title = TextView(context).apply { text = ad.title; textSize = 16f; setTypeface(typeface, Typeface.BOLD); setTextColor(0xFF202124.toInt()) }
        val sponsor = TextView(context).apply { text = "Sponsored · ${ad.sponsoredBy}"; textSize = 12f; setTextColor(0xFF5F6368.toInt()) }
        titles.addView(title)
        titles.addView(sponsor)
        header.addView(titles)
        card.addView(header)
        val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; adjustViewBounds = true }
        card.addView(image, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, host.activity.dp(170)).apply { topMargin = host.activity.dp(10) })
        val description = TextView(context).apply { text = ad.description; textSize = 14f; setTextColor(0xFF3C4043.toInt()); setPadding(0, host.activity.dp(8), 0, host.activity.dp(8)) }
        card.addView(description)
        val cta = Button(context).apply { text = ad.callToAction.ifEmpty { "Learn more" }; isAllCaps = false }
        card.addView(cta, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.END })
        host.container.addView(card, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        download(host, ad.iconUrl, icon)
        download(host, ad.imageUrl, image)
        val registered = ad.registerView(card, listOf<View>(icon, title, image, description, cta), object : PrebidNativeAdEventListener {
            override fun onAdClicked() = host.log("Native: clicked")
            override fun onAdImpression() = host.log("Native: impression", EventKind.SUCCESS)
            override fun onAdExpired() = host.log("Native: expired", EventKind.ERROR)
        })
        host.log("Native ad drawn by the app (registerView: $registered)", EventKind.SUCCESS)
    }

    private fun download(host: ExampleHost, url: String, into: ImageView) {
        if (url.isEmpty()) return
        thread {
            val bitmap = runCatching { URL(url).openStream().use { BitmapFactory.decodeStream(it) } }.getOrNull()
            host.activity.runOnUiThread { if (bitmap != null) into.setImageBitmap(bitmap) }
        }
    }
}

/**
 * A plugin renderer, like Prebid's `SampleRenderer`: the test server's
 * `prebid-demo-display-banner-320-50-custom-ad-view-renderer` bids ask for it by name and version. It shows the
 * creative in its own web view under a label.
 */
class SampleRenderer : PrebidMobilePluginRenderer {
    override val name = "SampleRenderer"
    override val version = "1.0.0"
    override val dataJson: String? = null
    override val sendsWinNotice = false

    override fun isSupportRenderingFor(adUnit: PluginAdUnit) = !adUnit.isInterstitial

    override fun createBannerView(container: PlatformView, bid: PluginBid, listener: BannerViewListener): PlatformView {
        val context = container.context
        return FrameLayout(context).apply {
            val web = WebView(context).apply { loadDataWithBaseURL("https://prebid.org", bid.adm.orEmpty(), "text/html", "utf-8", null) }
            addView(web, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(TextView(context).apply {
                text = "SampleRenderer"
                textSize = 9f
                setTextColor(Color.WHITE)
                setBackgroundColor(0xCC8E44AD.toInt())
                setPadding(6, 2, 6, 2)
            }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END))
            post { listener.onAdLoaded(); listener.onAdDisplayed() }
        }
    }

    override fun createInterstitialController(context: PlatformContext?, bid: PluginBid, listener: PluginInterstitialListener):
        PluginInterstitialController? = null
}

/** An extended-ID provider, like Prebid's `SampleExtendedIdProvider`: one made-up device id. */
class SampleExtendedIdProvider : ExtendedIdProvider {
    private val userId = UUID.randomUUID().toString()
    override val providerInfo = ExtendedIdProvider.Info("sample-id-provider.example", "1.0")
    override fun getExtendedIds(): List<ExternalUserId> =
        listOf(ExternalUserId(providerInfo.name, listOf(ExternalUserId.UniqueId(userId, 1))))
}
