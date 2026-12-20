@file:OptIn(ExperimentalForeignApi::class)

package org.prebid.mobile.api.rendering


import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import org.prebid.mobile.*
import org.prebid.mobile.PlatformView
import org.prebid.mobile.internal.TapTarget
import org.prebid.mobile.internal.measurement.FriendlyObstruction
import org.prebid.mobile.internal.measurement.ObstructionPurpose
import org.prebid.mobile.internal.rendering.CreativeSurface
import org.prebid.mobile.internal.rendering.DisplaySession
import org.prebid.mobile.internal.rendering.IosCreativeSurface
import org.prebid.mobile.internal.rendering.ScreenLayout
import org.prebid.mobile.internal.rendering.SoundButtonFace
import org.prebid.mobile.internal.rendering.cgRect
import org.prebid.mobile.internal.rendering.iconButton
import org.prebid.mobile.internal.rendering.showIcon
import org.prebid.mobile.internal.rendering.watchAgainButton
import org.prebid.mobile.internal.video.IosVideoPlayer
import org.prebid.mobile.internal.video.VideoPlayer
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRect
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSSelectorFromString
import platform.UIKit.UIButton
import platform.UIKit.UITapGestureRecognizer
import platform.UIKit.UIView
import platform.UIKit.UIViewAutoresizingFlexibleHeight
import platform.UIKit.UIViewAutoresizingFlexibleRightMargin
import platform.UIKit.UIViewAutoresizingFlexibleTopMargin
import platform.UIKit.UIViewAutoresizingFlexibleWidth
import platform.UIKit.accessibilityLabel

/**
 * A banner the SDK renders itself (rendering API), without a primary ad server: the winning bid's HTML / MRAID
 * creative is shown in a `WKWebView`, a video bid (with the `VIDEO` format) plays in it. Equivalent of iOS `BannerView`.
 *
 * Kotlin/Native can't export a Kotlin subclass of `UIView` to Swift, so the banner is a plain object that owns
 * its [view]: `parent.addSubview(banner.view)`.
 */
public actual class BannerView private constructor(
    configId: String,
    adSize: AdSize?,
    eventHandler: BannerEventHandler?,
    mediationBid: MediationBid?,
) {
    public constructor(configId: String, adSize: AdSize) : this(configId, adSize, null, null)

    /**
     * A banner whose auction result goes to a primary ad server first (the GAM event handler): the ad server's own
     * creative or Prebid's bid is shown, whichever wins. The sizes are the handler's.
     */
    public constructor(configId: String, eventHandler: BannerEventHandler) : this(configId, null, eventHandler, null)

    /** Shows a bid a mediation adapter took with [PrebidMediation.takeBid]: `loadAd()` renders it once. */
    public constructor(mediationBid: MediationBid) : this(mediationBid.config.configId, null, null, mediationBid)

    private val initialSize: AdSize =
        adSize ?: eventHandler?.adSizes?.firstOrNull() ?: mediationBid?.config?.sizes?.firstOrNull() ?: AdSize(0, 0)

    /** The view to add to the app's hierarchy, `adSize` points large to start with; the creative stays centered in it. */
    public val view: UIView = UIView(CGRectMake(0.0, 0.0, initialSize.width.toDouble(), initialSize.height.toDouble()))

    private var lastSize: Pair<Int, Int> = initialSize.width to initialSize.height

    private val controller = BannerController(configId, adSize, object : BannerUi {
        override val container: Any get() = view

        override fun createSurface(session: DisplaySession): CreativeSurface =
            IosCreativeSurface(session, view) { centeredFrame(session.ad.width to session.ad.height) }

        override fun show(surface: CreativeSurface) {
            surface as IosCreativeSurface
            view.subviews.forEach { (it as? UIView)?.removeFromSuperview() }
            surface.adView.setFrame(centeredFrame(null))
            view.addSubview(surface.adView)
            soundButton = null
            watchAgainButton = null
        }

        override fun createPlayer(url: String): VideoPlayer = IosVideoPlayer(url)

        override fun showVideo(player: VideoPlayer, muted: Boolean, host: InlineVideoHost) {
            view.subviews.forEach { (it as? UIView)?.removeFromSuperview() }
            targets.clear()
            val video = player.view as UIView
            video.setFrame(view.bounds)
            video.autoresizingMask = UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight
            val tap = TapTarget { host.onVideoTapped() }.also { targets += it }
            video.addGestureRecognizer(UITapGestureRecognizer(tap, NSSelectorFromString("onTap")))
            view.addSubview(video)
            watchAgainButton = watchAgainButton(TapTarget { host.onWatchAgainTapped() }.also { targets += it }).apply {
                hidden = true
                view.bounds.useContents { center = CGPointMake(size.width / 2, size.height / 2) }
            }.also { view.addSubview(it) }
            val sound = TapTarget { host.onSoundTapped() }.also { targets += it }
            soundButton = iconButton(sound).apply {
                val frame = view.bounds.useContents { ScreenLayout.inlineSound(this.size.height) }
                setFrame(frame.cgRect())
                autoresizingMask = UIViewAutoresizingFlexibleTopMargin or UIViewAutoresizingFlexibleRightMargin
            }.also { view.addSubview(it) }
            setMuted(muted)
        }

        override fun showPluginView(view: PlatformView) {
            this@BannerView.view.subviews.forEach { (it as? UIView)?.removeFromSuperview() }
            soundButton = null
            watchAgainButton = null
            view.setFrame(this@BannerView.view.bounds)
            view.autoresizingMask = UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight
            this@BannerView.view.addSubview(view)
        }

        override fun friendlyObstructions(): List<FriendlyObstruction> =
            listOfNotNull(soundButton?.let { FriendlyObstruction(it, ObstructionPurpose.MEDIA_CONTROLS, "Mute button") })

        override fun setWatchAgain(visible: Boolean) {
            watchAgainButton?.let {
                it.hidden = !visible
                if (visible) view.bringSubviewToFront(it)
            }
        }

        override fun setSoundButtonVisible(visible: Boolean) {
            soundButton?.hidden = !visible
        }

        override fun clear() {
            view.subviews.forEach { (it as? UIView)?.removeFromSuperview() }
            soundButton = null
            watchAgainButton = null
        }

        override fun setMuted(muted: Boolean) {
            val face = SoundButtonFace.of(muted)
            soundButton?.showIcon(face.icon)
            soundButton?.accessibilityLabel = face.description
        }
    }, eventHandler, mediationBid)

    private var soundButton: UIButton? = null
    private var watchAgainButton: UIButton? = null
    private val targets = mutableListOf<TapTarget>()

    private fun centeredFrame(size: Pair<Int, Int>?): CValue<CGRect> {
        size?.let { lastSize = it }
        val (w, h) = lastSize
        return view.bounds.useContents {
            // As the native SDK in a banner of a fixed size: a creative bigger than the banner is shown at the
            // banner's size, so all of it that shows takes touches. A smaller one keeps its size, centered.
            val width = if (this.size.width > 0) minOf(w.toDouble(), this.size.width) else w.toDouble()
            val height = if (this.size.height > 0) minOf(h.toDouble(), this.size.height) else h.toDouble()
            ScreenLayout.centered(this.size.width, this.size.height, width, height)
        }.cgRect()
    }

    /** [view]: the view to add to the layout, under the name both platforms have. */
    public actual val adView: PlatformView get() = view

    public actual var listener: BannerViewListener?
        get() = controller.listener
        set(value) { controller.listener = value }

    /** Events of a video bid playing in the banner (iOS `videoPlaybackDelegate`). */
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

    /** The app's listener for the events of the plugin renderer it names (iOS `pluginEventDelegate`). */
    public var pluginEventListener: PluginEventListener?
        get() = controller.pluginEventListener
        set(value) { controller.pluginEventListener = value }

    /** The winning bid of the ad shown; null when none, or when the ad server's own ad won. */
    public actual val bidResponse: BidResponse? get() = controller.bidResponse

    /** The size of the creative shown, or null. */
    public actual val creativeSize: AdSize? get() = controller.creativeSize

    /** Sizes other than the first that the banner accepts (iOS `additionalSizes`). */
    public var additionalSizes: List<AdSize>
        get() = controller.config.sizes.drop(1)
        set(value) {
            val first = controller.config.sizes.firstOrNull()
            controller.config.sizes.clear()
            first?.let { controller.config.sizes += it }
            controller.config.sizes += value
        }

    /** Seconds between refreshes, 30 to 120; 0 turns refresh off. Default 60. */
    public actual var refreshIntervalSeconds: Int
        get() = controller.refreshIntervalSeconds
        set(value) { controller.refreshIntervalSeconds = value }

    /** `BANNER` (the default) and / or `VIDEO`: a video bid plays in the banner, muted, while half of it is on screen. */
    public actual var adUnitFormats: Set<AdUnitFormat>
        get() = controller.adUnitFormats
        set(value) { controller.adUnitFormats = value }

    /** `imp.video` settings for video bids; they override the SDK's defaults. */
    /** `imp.banner` settings (`api`) for display bids. */
    public var bannerParameters: BannerParameters?
        get() = controller.config.bannerParameters
        set(value) { controller.config.bannerParameters = value }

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

    public actual fun loadAd(): Unit = controller.loadAd()

    public actual fun stopRefresh(): Unit = controller.stopRefresh()

    private companion object {
        const val SOUND_BUTTON_SIZE = ScreenLayout.INLINE_SOUND_SIZE
    }

    public actual fun destroy() {
        controller.destroy()
        view.subviews.forEach { (it as? UIView)?.removeFromSuperview() }
    }
}
