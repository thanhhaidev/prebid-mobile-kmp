package org.prebid.mobile.api.rendering

import org.prebid.mobile.PlatformView
import org.prebid.mobile.*

import org.prebid.mobile.internal.measurement.FriendlyObstruction
import org.prebid.mobile.internal.measurement.ObstructionPurpose

import android.content.Context
import android.content.res.Configuration
import android.util.AttributeSet
import org.prebid.mobile.api.data.VideoPlacementType
import org.prebid.mobile.api.exceptions.AdException
import org.prebid.mobile.api.rendering.pluginrenderer.PluginEventListener
import org.prebid.mobile.kmp.R
import org.prebid.mobile.api.rendering.listeners.BannerVideoListener as NativeBannerVideoListener
import org.prebid.mobile.api.rendering.listeners.BannerViewListener as NativeBannerViewListener
import android.view.View
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import org.prebid.mobile.internal.rendering.AndroidCreativeSurface
import org.prebid.mobile.internal.rendering.CreativeSurface
import org.prebid.mobile.internal.rendering.DisplaySession
import org.prebid.mobile.internal.rendering.ScreenLayout
import org.prebid.mobile.internal.rendering.IconButton
import org.prebid.mobile.internal.rendering.SoundButtonFace
import org.prebid.mobile.internal.video.AndroidVideoPlayer
import org.prebid.mobile.internal.video.VideoPlayer
import kotlin.math.roundToInt

/** The native SDK's content description of a banner creative (`PrebidDisplayView`). */
private const val AD_VIEW_DESCRIPTION = "adView"

/**
 * A banner the SDK renders itself (rendering API), without a primary ad server: the winning bid's HTML / MRAID
 * creative is shown in a `WebView`, a video bid (with the `VIDEO` format) plays in it. Equivalent of Android `org.prebid.mobile.api.rendering.BannerView`.
 */
public actual class BannerView private constructor(
    context: Context,
    configId: String,
    adSize: AdSize?,
    eventHandler: BannerEventHandler?,
    mediationBid: MediationBid?,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {
    public constructor(context: Context, configId: String, adSize: AdSize) : this(context, configId, adSize, null, null)

    /**
     * A banner declared in a layout: `app:configId`, `app:adWidth`, `app:adHeight` and `app:refreshIntervalSec`, as in
     * prebid-mobile-android.
     */
    public constructor(context: Context, attrs: AttributeSet?) :
        this(context, XmlAttributes.read(context, attrs).configId, XmlAttributes.read(context, attrs).size, null, null, attrs) {
        XmlAttributes.read(context, attrs).refreshSeconds?.let { autoRefreshDelaySeconds = it }
    }

    private class XmlAttributes(val configId: String, val size: AdSize?, val refreshSeconds: Int?) {
        companion object {
            fun read(context: Context, attrs: AttributeSet?): XmlAttributes {
                if (attrs == null) return XmlAttributes("", null, null)
                val values = context.obtainStyledAttributes(attrs, R.styleable.BannerView)
                try {
                    val width = values.getInt(R.styleable.BannerView_adWidth, -1)
                    val height = values.getInt(R.styleable.BannerView_adHeight, -1)
                    val refresh = values.getInt(R.styleable.BannerView_refreshIntervalSec, -1)
                    return XmlAttributes(
                        values.getString(R.styleable.BannerView_configId).orEmpty(),
                        if (width >= 0 && height >= 0) AdSize(width, height) else null,
                        refresh.takeIf { it >= 0 },
                    )
                } finally {
                    values.recycle()
                }
            }
        }
    }

    /**
     * A banner whose auction result goes to a primary ad server first (`GamBannerEventHandler` of `prebid-mobile-kmp-gam-event-handlers`): the
     * ad server's own creative or Prebid's bid is shown, whichever wins. The sizes are the handler's.
     */
    public constructor(context: Context, configId: String, eventHandler: BannerEventHandler) :
        this(context, configId, null, eventHandler, null)

    /**
     * Shows a bid a mediation adapter took with [PrebidMediation.takeBid] (AdMob, MAX): `loadAd()` renders it once,
     * without an auction or refresh.
     */
    public constructor(context: Context, mediationBid: MediationBid) :
        this(context, mediationBid.config.configId, null, null, mediationBid)

    private val controller = BannerController(configId, adSize, object : BannerUi {
        override val container: Any get() = this@BannerView

        // As the native SDK (`PrebidWebViewBanner`): the web view in a frame of its own, the creative's size, which
        // UI tests written against it look for. Expanded or resized, the web view leaves the frame and comes back.
        override fun createSurface(session: DisplaySession): CreativeSurface =
            AndroidCreativeSurface(context, session, FrameLayout(context)) {
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }

        override fun show(surface: CreativeSurface) {
            surface as AndroidCreativeSurface
            removeAllViews()
            soundButton = null
            // The native SDK's id and description of a banner creative: UI tests written against it find it.
            surface.webView.id = org.prebid.mobile.kmp.R.id.web_view_banner
            surface.webView.contentDescription = AD_VIEW_DESCRIPTION
            val frame = surface.home
            frame.removeAllViews()
            frame.addView(surface.webView, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(frame, layoutParamsFor(null, surface))
        }

        override fun createPlayer(url: String): VideoPlayer = AndroidVideoPlayer(context, url)

        override fun showVideo(player: VideoPlayer, muted: Boolean, host: InlineVideoHost) {
            removeAllViews()
            val video = player.view as View
            (video.parent as? ViewGroup)?.removeView(video)
            video.setOnClickListener { host.onVideoTapped() }
            video.contentDescription = AD_VIEW_DESCRIPTION
            addView(video, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            val size = (ScreenLayout.INLINE_SOUND_SIZE * density).roundToInt()
            val margin = (ScreenLayout.INLINE_SOUND_MARGIN * density).roundToInt()
            soundButton = IconButton(context).apply {
                setOnClickListener { host.onSoundTapped() }
            }.also { addView(it, LayoutParams(size, size, Gravity.BOTTOM or Gravity.LEFT).apply { setMargins(margin, 0, 0, margin) }) }
            setMuted(muted)
        }

        override fun showPluginView(view: PlatformView) {
            removeAllViews()
            soundButton = null
            (view.parent as? ViewGroup)?.removeView(view)
            addView(view, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        }

        override fun friendlyObstructions(): List<FriendlyObstruction> =
            listOfNotNull(soundButton?.let { FriendlyObstruction(it, ObstructionPurpose.MEDIA_CONTROLS, "Mute button") })

        override fun setMuted(muted: Boolean) {
            val face = SoundButtonFace.of(muted)
            soundButton?.icon = face.icon
            soundButton?.contentDescription = face.description
        }

        override fun setSoundButtonVisible(visible: Boolean) {
            soundButton?.visibility = if (visible) View.VISIBLE else View.GONE
        }

        override fun clear() {
            removeAllViews()
            soundButton = null
        }
    }, eventHandler, mediationBid)

    private var soundButton: IconButton? = null

    private val density = context.resources.displayMetrics.density
    private var lastSize: Pair<Int, Int> =
        (adSize ?: controller.config.sizes.firstOrNull() ?: mediationBid?.config?.sizes?.firstOrNull() ?: AdSize(0, 0)).let { it.width to it.height }

    private fun layoutParamsFor(session: DisplaySession?, surface: AndroidCreativeSurface? = null): ViewGroup.LayoutParams {
        session?.ad?.let { lastSize = it.width to it.height }
        val (w, h) = lastSize
        return LayoutParams((w * density).roundToInt(), (h * density).roundToInt(), Gravity.CENTER)
    }

    /** This banner: on Android it is the view to add to the layout. */
    public actual val adView: PlatformView get() = this

    /** Seconds between refreshes, as [autoRefreshDelaySeconds]: the name both platforms have. */
    public actual var refreshIntervalSeconds: Int
        get() = autoRefreshDelaySeconds
        set(value) { autoRefreshDelaySeconds = value }

    public actual var listener: BannerViewListener?
        get() = controller.listener
        set(value) { controller.listener = value }

    /** Events of a video bid playing in the banner. */
    public actual var videoListener: BannerVideoListener?
        get() = controller.videoListener
        set(value) { controller.videoListener = value }

    /** A video bid starts muted (the default) or with sound. */
    public actual var isMuted: Boolean
        get() = controller.isMuted
        set(value) { controller.isMuted = value }

    /** A video bid shows its sound button (the default). */
    public actual var isSoundButtonVisible: Boolean
        get() = controller.isSoundButtonVisible
        set(value) { controller.isSoundButtonVisible = value }

    /**
     * `imp.video.placement` of video bids: in-banner (the default), in-article or in-feed. As the native SDK, setting it
     * makes a video-only banner, unless you set [adUnitFormats].
     */
    public var videoPlacementType: VideoPlacementType?
        get() = VideoPlacementType.from(controller.config.videoPlacement)
        set(value) { controller.setVideoPlacement(value?.toPlacement() ?: org.prebid.mobile.Signals.Placement.InBanner) }

    /** The winning bid of the ad shown; null when none, or when the ad server's own ad won. */
    public actual val bidResponse: BidResponse? get() = controller.bidResponse

    /** The size of the creative shown, or null. */
    public actual val creativeSize: AdSize? get() = controller.creativeSize

    /** Seconds between refreshes, 30 to 120; 0 turns refresh off. Default 60. */
    public var autoRefreshDelaySeconds: Int
        get() = controller.refreshIntervalSeconds
        set(value) { controller.refreshIntervalSeconds = value }

    /** `BANNER` (the default) and / or `VIDEO`: a video bid plays in the banner, muted, while half of it is on screen. */
    public actual var adUnitFormats: Set<AdUnitFormat>
        get() = controller.adUnitFormats
        set(value) { controller.adUnitFormats = value }

    /** `imp.video` settings for video bids; they override the SDK's defaults. */
    public actual var videoParameters: VideoParameters?
        get() = controller.config.videoParameters
        set(value) { controller.config.videoParameters = value }

    /** GPID sent in `imp.ext.gpid`. */
    public actual var gpid: String?
        get() = controller.config.gpid
        set(value) { controller.config.gpid = value }

    /** `imp.ext.data.pbadslot`. */
    public actual var pbAdSlot: String?
        get() = controller.config.pbAdSlot
        set(value) { controller.config.pbAdSlot = value }

    /** OpenRTB JSON merged into this ad unit's `imp`. */
    public actual var impOrtbConfig: String?
        get() = controller.config.impOrtbConfig
        set(value) { controller.config.impOrtbConfig = value }

    /** OpenRTB JSON merged into the whole request, after [TargetingParams.globalOrtbConfig]. */
    public actual var globalOrtbConfig: String?
        get() = controller.config.globalOrtbConfig
        set(value) { controller.config.globalOrtbConfig = value }

    public actual var adPosition: AdPosition
        get() = controller.config.adPosition
        set(value) { controller.config.adPosition = value }

    // region prebid-mobile-android names
    public fun setBannerListener(listener: BannerViewListener?) { this.listener = listener }

    /** A listener with the prebid-mobile-android signatures. */
    public fun setBannerListener(listener: NativeBannerViewListener?) {
        this.listener = listener?.let { NativeListener(it) }
    }

    public fun setBannerVideoListener(listener: NativeBannerVideoListener?) {
        videoListener = listener?.let { native ->
            object : BannerVideoListener {
                override fun onVideoCompleted() = native.onVideoCompleted(this@BannerView)
                override fun onVideoPaused() = native.onVideoPaused(this@BannerView)
                override fun onVideoResumed() = native.onVideoResumed(this@BannerView)
                override fun onVideoMuted() = native.onVideoMuted(this@BannerView)
                override fun onVideoUnMuted() = native.onVideoUnMuted(this@BannerView)
            }
        }
    }

    /** A listener for the events of the plugin renderer it names. */
    public fun setPluginEventListener(listener: PluginEventListener?) { controller.pluginEventListener = listener }

    /**
     * Android `setEventHandler`: the primary ad server (GAM's `GamBannerEventHandler`) the next [loadAd] sends the
     * bid to, with its ad sizes added to the request; null: the SDK renders the bid itself.
     */
    public fun setEventHandler(eventHandler: BannerEventHandler?) { controller.eventHandler = eventHandler }

    public fun setIsMuted(isMuted: Boolean) { this.isMuted = isMuted }
    public fun setIsSoundButtonVisible(visible: Boolean) { isSoundButtonVisible = visible }

    private inner class NativeListener(val native: NativeBannerViewListener) : BannerViewListener, AdExpirationListener {
        override fun onAdLoaded() = native.onAdLoaded(this@BannerView)
        override fun onAdDisplayed() = native.onAdDisplayed(this@BannerView)
        override fun onAdFailed(error: PrebidAdError) = native.onAdFailed(this@BannerView, AdException.from(error))
        override fun onAdClicked() = native.onAdClicked(this@BannerView)
        override fun onAdClosed() = native.onAdClosed(this@BannerView)
        override fun onAdExpired() = native.onAdExpired(this@BannerView)
    }

    /** Seconds between refreshes, as [autoRefreshDelaySeconds]. */
    public fun setAutoRefreshDelay(seconds: Int) { autoRefreshDelaySeconds = seconds }
    public fun getAutoRefreshDelayInMs(): Int = autoRefreshDelaySeconds * 1_000

    /** More sizes the banner accepts, after the one it was made with. */
    public fun addAdditionalSizes(vararg sizes: AdSize) { controller.config.sizes += sizes }
    public fun getAdditionalSizes(): Set<AdSize> = controller.config.sizes.drop(1).toSet()
    // endregion

    public actual fun loadAd(): Unit = controller.loadAd()

    public actual fun stopRefresh(): Unit = controller.stopRefresh()

    public actual fun destroy() {
        controller.destroy()
        removeAllViews()
    }

    override fun onConfigurationChanged(newConfig: Configuration?) {
        super.onConfigurationChanged(newConfig)
        controller.onLayoutChanged()
    }
}
