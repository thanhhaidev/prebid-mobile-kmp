package org.prebid.mobile.api.rendering

import org.prebid.mobile.*

import android.content.Context
import org.prebid.mobile.api.exceptions.AdException
import org.prebid.mobile.api.rendering.pluginrenderer.PluginEventListener
import org.prebid.mobile.api.rendering.listeners.RewardedAdUnitListener as NativeRewardedAdUnitListener
import org.prebid.mobile.internal.rendering.AndroidInterstitialUi

/**
 * A rewarded ad the SDK renders itself (rendering API): a video or HTML creative, full screen, that rewards the user
 * as the bid's `rwdd` rules say (by default at the end of the video, or after 120 s of an HTML creative).
 * Equivalent of Android `org.prebid.mobile.api.rendering.RewardedAdUnit`.
 */
public actual class RewardedAdUnit private constructor(
    context: Context,
    configId: String,
    eventHandler: RewardedEventHandler?,
    mediationBid: MediationBid?,
) {
    public constructor(context: Context, configId: String) : this(context, configId, null, null)

    /** The auction's bid goes to a primary ad server first (`GamRewardedEventHandler` of `prebid-mobile-kmp-gam-event-handlers`). */
    public constructor(context: Context, configId: String, eventHandler: RewardedEventHandler) :
        this(context, configId, eventHandler, null)

    /** Shows a bid a mediation adapter took with [PrebidMediation.takeBid]. */
    public constructor(context: Context, mediationBid: MediationBid) : this(context, mediationBid.config.configId, null, mediationBid)

    private val controller = InterstitialController(
        configId,
        AndroidInterstitialUi(context),
        setOf(AdUnitFormat.BANNER, AdUnitFormat.VIDEO),
        rewarded = true,
        eventHandler,
        mediationBid,
    )

    public actual var listener: RewardedAdUnitListener?
        get() = controller.rewardedListener
        set(value) { controller.rewardedListener = value }

    /** Whether the video starts muted. Default false. */
    public actual var isMuted: Boolean
        get() = controller.isMuted
        set(value) { controller.isMuted = value }

    /** Whether the video shows a mute / unmute button. Default false. */
    public actual var isSoundButtonVisible: Boolean
        get() = controller.isSoundButtonVisible
        set(value) { controller.isSoundButtonVisible = value }

    /** iOS `isVideoProgressIndicatorVisible`: the video's countdown ring, bottom left. Off by default, as on Android. */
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

    /** `imp.video` settings; they override the SDK's defaults. */
    public actual var videoParameters: VideoParameters?
        get() = controller.config.videoParameters
        set(value) { controller.config.videoParameters = value }

    public actual val isLoaded: Boolean get() = controller.isLoaded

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

    /** Seconds before a video can be skipped when its VAST has no `skipoffset`: 10 by default. */
    public actual var skipDelay: Int
        get() = controller.skipDelaySeconds
        set(value) { controller.skipDelaySeconds = value }

    // region prebid-mobile-android names
    public fun setRewardedAdUnitListener(listener: RewardedAdUnitListener?) { this.listener = listener }

    /** A listener with the prebid-mobile-android signatures. */
    public fun setRewardedAdUnitListener(listener: NativeRewardedAdUnitListener?) {
        this.listener = listener?.let { native ->
            object : RewardedAdUnitListener, AdExpirationListener {
                override fun onAdLoaded() = native.onAdLoaded(this@RewardedAdUnit)
                override fun onAdDisplayed() = native.onAdDisplayed(this@RewardedAdUnit)
                override fun onAdFailed(error: PrebidAdError) = native.onAdFailed(this@RewardedAdUnit, AdException.from(error))
                override fun onAdClicked() = native.onAdClicked(this@RewardedAdUnit)
                override fun onAdClosed() = native.onAdClosed(this@RewardedAdUnit)
                override fun onUserEarnedReward(reward: Reward?) = native.onUserEarnedReward(this@RewardedAdUnit, reward)
                override fun onAdExpired() = native.onAdExpired(this@RewardedAdUnit)
            }
        }
    }

    /** A listener for the events of the plugin renderer it names. */
    public fun setPluginEventListener(listener: PluginEventListener?) { controller.pluginEventListener = listener }

    /** The winning bid of the loaded ad, or null. */
    public actual val bidResponse: BidResponse? get() = controller.bidResponse
    public fun setIsMuted(isMuted: Boolean) { this.isMuted = isMuted }
    public fun setIsSoundButtonVisible(visible: Boolean) { isSoundButtonVisible = visible }
    // endregion

    public actual fun loadAd(): Unit = controller.loadAd()

    /** Shows the loaded ad; [RewardedAdUnitListener.onAdFailed] if there is none. */
    public actual fun show(): Unit = controller.show(null)

    public actual fun destroy(): Unit = controller.destroy()
}
