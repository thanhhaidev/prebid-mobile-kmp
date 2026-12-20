package org.prebid.mobile.api.rendering

import org.prebid.mobile.internal.IosViewInspector
import org.prebid.mobile.*

import org.prebid.mobile.internal.rendering.IosInterstitialUi
import platform.UIKit.UIViewController

/**
 * An interstitial the SDK renders itself (rendering API), presented full screen: an HTML / MRAID creative, or a VAST
 * video and its end card. Equivalent of iOS `InterstitialRenderingAdUnit`.
 */
@kotlin.native.ObjCName("InterstitialRenderingAdUnit", exact = true)
public actual class InterstitialRenderingAdUnit private constructor(
    configId: String,
    adUnitFormats: Set<AdUnitFormat>,
    eventHandler: InterstitialEventHandler?,
    mediationBid: MediationBid?,
) {
    public constructor(configId: String, adUnitFormats: Set<AdUnitFormat>) : this(configId, adUnitFormats, null, null)

    /** Banner and video, as in the native SDKs. */
    public constructor(configId: String) : this(configId, setOf(AdUnitFormat.BANNER, AdUnitFormat.VIDEO))

    /** The auction's bid goes to a primary ad server first (the GAM event handler). */
    public constructor(configId: String, adUnitFormats: Set<AdUnitFormat>, eventHandler: InterstitialEventHandler) :
        this(configId, adUnitFormats, eventHandler, null)

    /** Shows a bid a mediation adapter took with [PrebidMediation.takeBid]: `loadAd()` prepares it, `show` shows it. */
    public constructor(mediationBid: MediationBid) :
        this(mediationBid.config.configId, setOf(AdUnitFormat.BANNER, AdUnitFormat.VIDEO), null, mediationBid)

    private val controller = InterstitialController(configId, IosInterstitialUi, adUnitFormats, rewarded = false, eventHandler, mediationBid)

    public actual var listener: InterstitialAdUnitListener?
        get() = controller.listener
        set(value) { controller.listener = value }

    /** `BANNER` and / or `VIDEO`. */
    public actual var adUnitFormats: Set<AdUnitFormat>
        get() = controller.adUnitFormats
        set(value) { controller.adUnitFormats = value }

    /** `imp.pos`; full screen by default. */
    public var adPosition: AdPosition
        get() = controller.config.adPosition
        set(value) { controller.config.adPosition = value }

    /** `imp.banner` settings (`api`) for display bids. */
    public var bannerParameters: BannerParameters?
        get() = controller.config.bannerParameters
        set(value) { controller.config.bannerParameters = value }

    /**
     * Seconds before a video can be skipped when its VAST has no `skipoffset`; 10 by default, at most 30. Swift sees
     * `skipDelay` as a `Double`, as natively (the `PrebidMobile` module).
     */
    @OptIn(kotlin.experimental.ExperimentalObjCRefinement::class)
    // Its own selector: the `PrebidMobile` module's `skipDelay` takes the native one.
    @kotlin.native.ObjCName("kmpSkipDelay")
    @kotlin.native.ShouldRefineInSwift
    public actual var skipDelay: Int
        get() = controller.skipDelaySeconds
        set(value) { controller.skipDelaySeconds = value }

    /** Whether a video starts muted. Default false. */
    /**
     * Asks for bids that can show the App Store overlay of the advertised app (`imp.ext.skadn.skoverlay`, sent with
     * the app's SKAdNetwork ids). A bid with `ext.skadn.skoverlay` gets it while the ad is on screen.
     */
    public var supportSKOverlay: Boolean
        get() = controller.config.supportSKOverlay
        set(value) { controller.config.supportSKOverlay = value }

    public actual var isMuted: Boolean
        get() = controller.isMuted
        set(value) { controller.isMuted = value }

    /** Whether a video shows a mute / unmute button. Default false. */
    public actual var isSoundButtonVisible: Boolean
        get() = controller.isSoundButtonVisible
        set(value) { controller.isSoundButtonVisible = value }

    /**
     * True closes the interstitial when its video ends; false offers Watch Again. Unset (false), the close button
     * shows, as on Android. The iOS SDK closes the ad by default: set this to true for its behavior.
     */
    public actual var isAutoCloseOnCompletionEnabled: Boolean
        get() = controller.isAutoCloseOnCompletionEnabled
        set(value) { controller.isAutoCloseOnCompletionEnabled = value }

    /** The video's countdown ring, bottom left; shown by default on rewarded ads. */
    public actual var isVideoProgressIndicatorVisible: Boolean
        get() = controller.isVideoProgressIndicatorVisible
        set(value) { controller.isVideoProgressIndicatorVisible = value }

    /** Close button side as a fraction (0.05–1) of the screen's shorter side; other values keep the default size. */
    public actual var closeButtonArea: Double
        get() = controller.closeButtonArea
        set(value) { controller.closeButtonArea = value }

    /** Close button corner: [Position.TOP_LEFT] or [Position.TOP_RIGHT] (default). */
    public actual var closeButtonPosition: Position
        get() = controller.closeButtonPosition
        set(value) { controller.closeButtonPosition = value }

    /** As [closeButtonArea], for the button that skips a video to its end card. */
    public actual var skipButtonArea: Double
        get() = controller.skipButtonArea
        set(value) { controller.skipButtonArea = value }

    /** As [closeButtonPosition], for the button that skips a video to its end card. */
    public actual var skipButtonPosition: Position
        get() = controller.skipButtonPosition
        set(value) { controller.skipButtonPosition = value }

    /** Longest video accepted, in seconds; a longer VAST ad fails to load. Default 3600. */
    public actual var maxVideoDuration: Int
        get() = controller.maxVideoDurationSeconds
        set(value) { controller.maxVideoDurationSeconds = value }

    /** `imp.video` settings; they override the SDK's defaults. Swift: never nil, as natively (the `PrebidMobile` module). */
    @OptIn(kotlin.experimental.ExperimentalObjCRefinement::class)
    // Its own selector: the `PrebidMobile` module's `videoParameters` takes the native one.
    @kotlin.native.ObjCName("kmpVideoParameters")
    @kotlin.native.ShouldRefineInSwift
    public actual var videoParameters: VideoParameters?
        get() = controller.config.videoParameters
        set(value) { controller.config.videoParameters = value }

    public actual val isLoaded: Boolean get() = controller.isLoaded

    /** The app's listener for the events of the plugin renderer it names (iOS `pluginEventDelegate`). */
    public var pluginEventListener: PluginEventListener?
        get() = controller.pluginEventListener
        set(value) { controller.pluginEventListener = value }

    /** The winning bid of the loaded ad, or null. */
    public actual val bidResponse: BidResponse? get() = controller.bidResponse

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

    /** Smallest size, in percent of the screen, a display creative may have. */
    public actual var minSizePercentage: AdSize?
        get() = controller.config.minSizePercentage
        set(value) { controller.config.minSizePercentage = value }

    public actual fun loadAd(): Unit = controller.loadAd()

    /** Presents the loaded ad from [controller]; [InterstitialAdUnitListener.onAdFailed] if there is none. */
    public fun show(controller: UIViewController): Unit = this.controller.show(controller)

    /** Presents the loaded ad from the app's top view controller. */
    public actual fun show(): Unit = controller.show(IosViewInspector.topViewController())

    public actual fun destroy(): Unit = controller.destroy()
}
