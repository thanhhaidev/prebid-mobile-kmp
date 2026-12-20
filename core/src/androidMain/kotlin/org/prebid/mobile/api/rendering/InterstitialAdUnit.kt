package org.prebid.mobile.api.rendering

import org.prebid.mobile.*

import android.content.Context
import org.prebid.mobile.api.exceptions.AdException
import org.prebid.mobile.api.rendering.pluginrenderer.PluginEventListener
import org.prebid.mobile.api.rendering.listeners.InterstitialAdUnitListener as NativeInterstitialAdUnitListener
import org.prebid.mobile.internal.rendering.AndroidInterstitialUi

/**
 * An interstitial the SDK renders itself (rendering API), full screen in its own activity: an HTML / MRAID
 * creative, or a VAST video and its end card. Equivalent of Android `org.prebid.mobile.api.rendering.InterstitialAdUnit`.
 */
public class InterstitialAdUnit private constructor(
    context: Context,
    configId: String,
    adUnitFormats: Set<AdUnitFormat>,
    eventHandler: InterstitialEventHandler?,
    mediationBid: MediationBid?,
) {
    public constructor(context: Context, configId: String, adUnitFormats: Set<AdUnitFormat>) :
        this(context, configId, adUnitFormats, null, null)

    /** Banner and video, as in the native SDKs. */
    public constructor(context: Context, configId: String) : this(context, configId, setOf(AdUnitFormat.BANNER, AdUnitFormat.VIDEO))

    /** Banner and video; the auction's bid goes to a primary ad server first. */
    public constructor(context: Context, configId: String, eventHandler: InterstitialEventHandler) :
        this(context, configId, setOf(AdUnitFormat.BANNER, AdUnitFormat.VIDEO), eventHandler, null)

    /** The auction's bid goes to a primary ad server first (`GamInterstitialEventHandler` of `prebid-mobile-kmp-gam-event-handlers`). */
    public constructor(context: Context, configId: String, adUnitFormats: Set<AdUnitFormat>, eventHandler: InterstitialEventHandler) :
        this(context, configId, adUnitFormats, eventHandler, null)

    /** Shows a bid a mediation adapter took with [PrebidMediation.takeBid]: `loadAd()` prepares it, `show()` shows it. */
    public constructor(context: Context, mediationBid: MediationBid) :
        this(context, mediationBid.config.configId, setOf(AdUnitFormat.BANNER, AdUnitFormat.VIDEO), null, mediationBid)

    private val controller = InterstitialController(
        configId, AndroidInterstitialUi(context), adUnitFormats, rewarded = false, eventHandler, mediationBid,
    )

    public var listener: InterstitialAdUnitListener?
        get() = controller.listener
        set(value) { controller.listener = value }

    /** `BANNER` and / or `VIDEO`. */
    public var adUnitFormats: Set<AdUnitFormat>
        get() = controller.adUnitFormats
        set(value) { controller.adUnitFormats = value }

    /** Seconds before a video can be skipped when its VAST has no `skipoffset`; 10 by default, at most 30. */
    public var skipDelay: Int
        get() = controller.skipDelaySeconds
        set(value) { controller.skipDelaySeconds = value }

    /** Whether a video starts muted. Default false. */
    public var isMuted: Boolean
        get() = controller.isMuted
        set(value) { controller.isMuted = value }

    /** Whether a video shows a mute / unmute button. Default false. */
    public var isSoundButtonVisible: Boolean
        get() = controller.isSoundButtonVisible
        set(value) { controller.isSoundButtonVisible = value }

    /**
     * iOS `isAutoCloseOnCompletionEnabled`. Unset, the end of the video shows the close button, as the Android SDK
     * does (on iOS too); true closes the interstitial, false offers Watch Again.
     */
    public var isAutoCloseOnCompletionEnabled: Boolean
        get() = controller.isAutoCloseOnCompletionEnabled
        set(value) { controller.isAutoCloseOnCompletionEnabled = value }

    /** iOS `isVideoProgressIndicatorVisible`: the video's countdown ring, bottom left. Off by default, as on Android. */
    public var isVideoProgressIndicatorVisible: Boolean
        get() = controller.isVideoProgressIndicatorVisible
        set(value) { controller.isVideoProgressIndicatorVisible = value }

    /** Close button side as a fraction (0.05–1) of the screen's shorter side; other values keep the default size. */
    public var closeButtonArea: Double
        get() = controller.closeButtonArea
        set(value) { controller.closeButtonArea = value }

    /** Close button corner: [Position.TOP_LEFT] or [Position.TOP_RIGHT] (default). */
    public var closeButtonPosition: Position
        get() = controller.closeButtonPosition
        set(value) { controller.closeButtonPosition = value }

    /** As [closeButtonArea], for the button that skips a video to its end card. */
    public var skipButtonArea: Double
        get() = controller.skipButtonArea
        set(value) { controller.skipButtonArea = value }

    /** As [closeButtonPosition], for the button that skips a video to its end card. */
    public var skipButtonPosition: Position
        get() = controller.skipButtonPosition
        set(value) { controller.skipButtonPosition = value }

    /** Longest video accepted, in seconds; a longer VAST ad fails to load. Default 3600. */
    public var maxVideoDuration: Int
        get() = controller.maxVideoDurationSeconds
        set(value) { controller.maxVideoDurationSeconds = value }

    /** `imp.video` settings; they override the SDK's defaults. */
    public var videoParameters: VideoParameters?
        get() = controller.config.videoParameters
        set(value) { controller.config.videoParameters = value }

    public val isLoaded: Boolean get() = controller.isLoaded

    /** `imp.ext.data.pbadslot`. */
    public var pbAdSlot: String?
        get() = controller.config.pbAdSlot
        set(value) { controller.config.pbAdSlot = value }

    /** OpenRTB JSON merged into this ad unit's `imp`. */
    public var impOrtbConfig: String?
        get() = controller.config.impOrtbConfig
        set(value) { controller.config.impOrtbConfig = value }

    /** OpenRTB JSON merged into the whole request, after [TargetingParams.globalOrtbConfig]. */
    public var globalOrtbConfig: String?
        get() = controller.config.globalOrtbConfig
        set(value) { controller.config.globalOrtbConfig = value }

    // region prebid-mobile-android names
    public fun setInterstitialAdUnitListener(listener: InterstitialAdUnitListener?) { this.listener = listener }

    /** A listener with the prebid-mobile-android signatures. */
    public fun setInterstitialAdUnitListener(listener: NativeInterstitialAdUnitListener?) {
        this.listener = listener?.let { native ->
            object : InterstitialAdUnitListener, AdExpirationListener {
                override fun onAdLoaded() = native.onAdLoaded(this@InterstitialAdUnit)
                override fun onAdDisplayed() = native.onAdDisplayed(this@InterstitialAdUnit)
                override fun onAdFailed(error: PrebidAdError) = native.onAdFailed(this@InterstitialAdUnit, AdException.from(error))
                override fun onAdClicked() = native.onAdClicked(this@InterstitialAdUnit)
                override fun onAdClosed() = native.onAdClosed(this@InterstitialAdUnit)
                override fun onAdExpired() = native.onAdExpired(this@InterstitialAdUnit)
            }
        }
    }

    /** A listener for the events of the plugin renderer it names. */
    public fun setPluginEventListener(listener: PluginEventListener?) { controller.pluginEventListener = listener }

    /** The winning bid of the loaded ad, or null. */
    public val bidResponse: BidResponse? get() = controller.bidResponse
    public fun setIsMuted(isMuted: Boolean) { this.isMuted = isMuted }
    public fun setIsSoundButtonVisible(visible: Boolean) { isSoundButtonVisible = visible }
    // endregion

    /** Smallest size, in percent of the screen, a display creative may have. */
    public var minSizePercentage: AdSize?
        get() = controller.config.minSizePercentage
        set(value) { controller.config.minSizePercentage = value }

    public fun loadAd(): Unit = controller.loadAd()

    /** Shows the loaded ad; [InterstitialAdUnitListener.onAdFailed] if there is none. */
    public fun show(): Unit = controller.show(null)

    public fun destroy(): Unit = controller.destroy()
}
