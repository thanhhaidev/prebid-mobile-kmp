package org.prebid.mobile

import org.prebid.mobile.events.AdEventType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.prebid.mobile.internal.AdFormat
import org.prebid.mobile.internal.AdUnitConfig
import org.prebid.mobile.internal.Bid
import org.prebid.mobile.internal.PrebidException
import org.prebid.mobile.internal.PrebidLog
import org.prebid.mobile.internal.fireAndForget
import org.prebid.mobile.internal.measurement.FriendlyObstruction
import org.prebid.mobile.internal.platformIsIos
import org.prebid.mobile.internal.rendering.CreativeHtml
import org.prebid.mobile.internal.rendering.CreativeSurface
import org.prebid.mobile.internal.rendering.DisplayCallbacks
import org.prebid.mobile.internal.rendering.DisplaySession
import org.prebid.mobile.internal.rendering.FullScreenEvents
import org.prebid.mobile.internal.rendering.FullScreenHost
import org.prebid.mobile.internal.rendering.FullScreenSession
import org.prebid.mobile.internal.rendering.LoadedAd
import org.prebid.mobile.internal.rendering.VideoEnd
import org.prebid.mobile.internal.rendering.MraidPlacement
import org.prebid.mobile.internal.rendering.MraidState
import org.prebid.mobile.internal.rendering.RenderableAd
import org.prebid.mobile.internal.rendering.RenderingLoader
import org.prebid.mobile.internal.rendering.ButtonLayout
import org.prebid.mobile.internal.rendering.VideoOptions
import org.prebid.mobile.internal.skadn.SkadnInfo
import org.prebid.mobile.internal.video.EndCard
import org.prebid.mobile.internal.video.VideoAd
import org.prebid.mobile.internal.video.VideoCallbacks
import org.prebid.mobile.internal.video.VideoPlayer
import org.prebid.mobile.internal.video.VideoSession
import org.prebid.mobile.internal.video.awaitReady
import org.prebid.mobile.internal.video.expandVastMacros

/** Why an ad the SDK renders itself failed to load or show. */
@kotlin.native.ObjCName("PrebidAdError", exact = true)
public class PrebidAdError(public val resultCode: ResultCode, public val message: String) {
    override fun toString(): String = "PrebidAdError($resultCode: $message)"
}

/** Events of a `BannerView`. Called on the main thread. */
@kotlin.native.ObjCName("BannerViewListener", exact = true)
public interface BannerViewListener {
    public fun onAdLoaded()
    public fun onAdDisplayed()
    public fun onAdFailed(error: PrebidAdError)
    public fun onAdClicked()
    public fun onAdClosed()
}

/** Events of an [InterstitialRenderingAdUnit]. Called on the main thread. */
public interface InterstitialAdUnitListener {
    public fun onAdLoaded()
    public fun onAdDisplayed()
    public fun onAdFailed(error: PrebidAdError)
    public fun onAdClicked()
    public fun onAdClosed()
}

/** Events of a [RewardedAdUnit]. Called on the main thread. */
public interface RewardedAdUnitListener {
    public fun onAdLoaded()
    public fun onAdDisplayed()
    public fun onAdFailed(error: PrebidAdError)
    public fun onAdClicked()
    public fun onAdClosed()

    /** The user earned the reward: [reward] is the bid's `rwdd.reward`, null when it has none. */
    public fun onUserEarnedReward(reward: Reward?)
}

/**
 * A listener of a rendering ad unit (banner, interstitial, rewarded) that also implements this hears when the bid of
 * its loaded ad expires (the bid's `exp`, in seconds), as in the native SDKs: a refreshing banner loads a new ad, a
 * full-screen ad not shown yet stays showable.
 */
public interface AdExpirationListener {
    public fun onAdExpired()
}

/** Events of a video playing in a `BannerView` (Android `BannerVideoListener`, iOS `BannerViewVideoPlaybackDelegate`). */
public interface BannerVideoListener {
    public fun onVideoCompleted()

    /** Paused because the banner left the screen. */
    public fun onVideoPaused()

    /** Playing again once the banner is back on screen. */
    public fun onVideoResumed()
    public fun onVideoMuted()
    public fun onVideoUnMuted()
}

/** A rendering ad unit's winning bid, as the native SDKs' `getBidResponse()` gives it. */
@kotlin.native.ObjCName("BidResponse", exact = true)
public class BidResponse internal constructor(
    /** The request id. */
    public val id: String?,
    public val price: Double?,
    public val adm: String?,
    public val creativeId: String?,
    public val width: Int,
    public val height: Int,
    /** `hb_` keywords of the bid. */
    public val targeting: Map<String, String>,
    /** The bid's `exp` when positive, else null. */
    public val expirationTimeSeconds: Int?,
    /** The `ext.prebid.meta` renderer the bid asks for, if any. */
    public val preferredPluginRendererName: String?,
    public val preferredPluginRendererVersion: String?,
    /** The whole `seatbid[].bid[]` object. */
    public val bidJson: String,
)

internal fun Bid.toBidResponse(): BidResponse = BidResponse(
    id = responseId,
    price = price,
    adm = adm,
    creativeId = crid,
    width = w ?: 0,
    height = h ?: 0,
    targeting = targeting,
    expirationTimeSeconds = exp?.takeIf { it > 0 },
    preferredPluginRendererName = meta[org.prebid.mobile.internal.rendering.RenderingLoader.KEY_RENDERER_NAME],
    preferredPluginRendererVersion = meta[org.prebid.mobile.internal.rendering.RenderingLoader.KEY_RENDERER_VERSION],
    bidJson = json.toString(),
)

private fun Throwable.toAdError(): PrebidAdError = when (this) {
    is PrebidException -> PrebidAdError(resultCode, message ?: resultCode.name)
    else -> PrebidAdError(ResultCode.PREBID_SERVER_ERROR, message ?: this::class.simpleName.orEmpty())
}

/** Loads a rendering-API ad off the main thread. */
private suspend fun loadCreative(config: AdUnitConfig): LoadedAd =
    withContext(Dispatchers.Default) { RenderingLoader.load(config) }

/** The ad of a bid the auction already won (mediation, or after the primary ad server picked Prebid), made off the main thread. */
private suspend fun prepareCreative(config: AdUnitConfig, bid: Bid): LoadedAd =
    withContext(Dispatchers.Default) { RenderingLoader.prepare(config, bid) }

/** What a primary ad server's event handler decided about one request. */
private sealed class AdServerDecision {
    object PrebidWon : AdServerDecision()
    class AdServerWon(val view: PlatformView?, val size: AdSize? = null) : AdServerDecision()
    class Failed(val error: PrebidAdError) : AdServerDecision()
}

/** Prebid renders [ad], or the ad server's own ad won. */
private sealed class AdServerOutcome {
    class Prebid(val ad: LoadedAd) : AdServerOutcome()
    class AdServer(val view: PlatformView?, val size: AdSize?) : AdServerOutcome()
}

/**
 * Prebid's auction, then the primary ad server's answer to its winning bid (Android `BannerView` with a
 * `GamBannerEventHandler`): Prebid renders when the ad server says so, or when the ad server fails and Prebid has a bid.
 */
private suspend fun auctionWithAdServer(
    config: AdUnitConfig,
    decision: CompletableDeferred<AdServerDecision>,
    requestAd: (PrebidBid?) -> Unit,
): AdServerOutcome {
    val auction = try {
        Result.success(withContext(Dispatchers.Default) { RenderingLoader.auction(config) })
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }
    val bid = auction.getOrNull()
    requestAd(bid?.let { PrebidBid(it.price ?: 0.0, it.targeting) })
    return when (val answer = decision.await()) {
        is AdServerDecision.AdServerWon -> {
            config.events.show(null)
            config.events.emit(AdEventType.AD_SERVER_WON)
            AdServerOutcome.AdServer(answer.view, answer.size)
        }
        is AdServerDecision.PrebidWon -> {
            val won = bid ?: throw auction.exceptionOrNull()!!
            config.events.show(won)
            config.events.emit(AdEventType.PREBID_WON)
            AdServerOutcome.Prebid(prepareCreative(config, won))
        }
        is AdServerDecision.Failed -> {
            if (bid == null) {
                val prebid = auction.exceptionOrNull()?.message ?: "Unknown"
                throw PrebidException(ResultCode.NO_BIDS, "Ad server status: \"${answer.error.message}\". Prebid status: \"$prebid\"")
            }
            // The ad server failed: Prebid's bid fills the slot.
            config.events.show(bid)
            config.events.emit(AdEventType.PREBID_WON)
            AdServerOutcome.Prebid(prepareCreative(config, bid))
        }
    }
}

/** The SDK's own ad of a plugin's bid, made off the main thread. */
private suspend fun LoadedAd.Plugin.loadFallback(): LoadedAd = withContext(Dispatchers.Default) { fallback() }

/** Runs a plugin's code: what it throws is logged, and the call counts as returning null. */
private inline fun <T> pluginCall(what: String, block: () -> T?): T? =
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        PrebidLog.error("PluginRenderer", "$what failed: ${e.message}")
        null
    }

/** The ad formats of a rendering ad unit: `BANNER` → [AdFormat.BANNER] or [AdFormat.INTERSTITIAL], `VIDEO` → VAST. */
private fun AdUnitConfig.setRenderingFormats(formats: Set<AdUnitFormat>, interstitial: Boolean) {
    if (formats.isEmpty()) return PrebidLog.warn("AdUnit", "Ad unit formats must contain at least one item. The current value is kept.")
    adFormats.clear()
    if (AdUnitFormat.BANNER in formats || interstitial) adFormats += if (interstitial) AdFormat.INTERSTITIAL else AdFormat.BANNER
    if (AdUnitFormat.VIDEO in formats) adFormats += AdFormat.VAST
}

private fun AdUnitConfig.renderingFormats(): Set<AdUnitFormat> = buildSet {
    if (isAdType(AdFormat.BANNER) || isAdType(AdFormat.INTERSTITIAL)) add(AdUnitFormat.BANNER)
    if (isAdType(AdFormat.VAST)) add(AdUnitFormat.VIDEO)
}

private fun EndCard.toRenderable(skadn: SkadnInfo?) = RenderableAd(CreativeHtml.wrap(html), width, height, viewUrls, skadn)

// region Banner

/** Taps on a banner's video. */
internal interface InlineVideoHost {
    fun onVideoTapped()
    fun onSoundTapped()
    fun onWatchAgainTapped() {}
}

/** The platform half of a `BannerView`: makes web views and players and puts them on screen. Main thread only. */
internal interface BannerUi {
    /** The banner view itself, for on-screen checks. */
    val container: Any

    /** A web view for [session], not shown yet: it starts loading when the session starts it. */
    fun createSurface(session: DisplaySession): CreativeSurface

    /** Puts [surface] in the banner, in place of the creative shown before. */
    fun show(surface: CreativeSurface)

    /** A player for [url], loading but not shown. */
    fun createPlayer(url: String): VideoPlayer

    /** Puts [player]'s view in the banner with a sound button, in place of the creative shown before. */
    fun showVideo(player: VideoPlayer, muted: Boolean, host: InlineVideoHost)

    /** iOS's Watch Again in the middle of the video, after a video without an end card; Android has none. */
    fun setWatchAgain(visible: Boolean) {}

    fun setMuted(muted: Boolean)

    /** Puts a plugin renderer's view in the banner, in place of the creative shown before. */
    fun showPluginView(view: PlatformView)

    /** The banner's own controls over the ad (the video's sound button), for Open Measurement. */
    fun friendlyObstructions(): List<FriendlyObstruction> = emptyList()

    /** Shows or hides the video's sound button. */
    fun setSoundButtonVisible(visible: Boolean) {}

    /** Removes the creative: the banner shows nothing until the next ad. */
    fun clear() {}
}

/**
 * The shared logic of `BannerView` (Android `org.prebid.mobile.api.rendering.BannerView`, iOS `BannerView`):
 * auction, display, refresh and events. The view classes are thin platform wrappers around it.
 */
internal class BannerController(
    configId: String,
    adSize: AdSize?,
    private val ui: BannerUi,
    eventHandler: BannerEventHandler? = null,
    /** A bid a mediation adapter renders: no auction, no refresh. */
    private val mediationBid: MediationBid? = null,
) {
    val config = AdUnitConfig(configId, mutableSetOf(AdFormat.BANNER)).apply {
        isOriginalAdUnit = false
        adSize?.let { sizes += it }
        eventHandler?.let { sizes += it.adSizes }
        videoPlacement = Signals.Placement.InBanner
    }
    var listener: BannerViewListener? = null
    var videoListener: BannerVideoListener? = null

    /** A video bid starts muted (the default) or with sound. */
    var isMuted: Boolean = true
        set(value) {
            field = value
            (current as? VideoCreative)?.setMuted(value)
        }

    /** The video's sound button is shown (the default). */
    var isSoundButtonVisible: Boolean = true
        set(value) {
            field = value
            ui.setSoundButtonVisible(value)
        }

    /** The app's listener for a plugin renderer's own events. */
    var pluginEventListener: PluginEventListener? = null
        set(value) {
            field?.let { PrebidMobilePluginRegister.unregisterEventListener(config.fingerprint) }
            field = value
            value?.let { PrebidMobilePluginRegister.registerEventListener(it, config.fingerprint) }
        }

    /** The winning bid of the ad shown, or null (no ad, or the ad server's own ad). */
    var bidResponse: BidResponse? = null
        private set

    /** The size of the creative shown: the winning bid's, or the one the ad server's event handler reported. */
    var creativeSize: AdSize? = null
        private set

    private var decision: CompletableDeferred<AdServerDecision>? = null
    private var mediationShown = false
    private var expiryJob: Job? = null

    /** The expiry of the ad being loaded, started once it is shown. */
    private var loadingExpirySeconds: Int? = null

    /** Ad events: a mediation bid's describe the mediation ad unit that won it. */
    private val adEvents get() = (mediationBid?.config ?: config).events

    private fun clicked() {
        adEvents.emit(AdEventType.CLICK)
        listener?.onAdClicked()
    }

    private fun closed() {
        adEvents.emit(AdEventType.CLOSE)
        listener?.onAdClosed()
    }

    private fun failed(error: PrebidAdError) {
        adEvents.emit(AdEventType.AD_FAILED, errorCode = error.resultCode)
        listener?.onAdFailed(error)
    }

    private fun loaded() {
        adEvents.emit(AdEventType.AD_LOADED)
        listener?.onAdLoaded()
    }

    /** The ad of the current bid is on screen and its expiry runs: as Android, an expired ad is reported once. */
    private fun adLoaded() {
        loaded()
        val seconds = loadingExpirySeconds ?: return
        expiryJob?.cancel()
        expiryJob = PrebidMobile.scope.launch(PrebidMobile.callbackDispatcher) {
            delay(seconds * 1000L)
            expired()
        }
    }

    /**
     * The bid of the ad shown expired. A banner that refreshes drops the ad and loads a new one; one that doesn't
     * keeps showing it, and only the listener hears it.
     */
    private fun expired() {
        expiryJob = null
        val refreshes = refreshIntervalSeconds > 0 && job?.isActive == true && mediationBid == null
        if (refreshes) {
            current?.destroy()
            current = null
            ui.clear()
            creativeSize = null
        }
        adEvents.emit(AdEventType.EXPIRED)
        (listener as? AdExpirationListener)?.onAdExpired()
        if (refreshes) loadAd()
    }

    private fun cancelExpiry() {
        expiryJob?.cancel()
        expiryJob = null
    }

    private val adServerEvents = object : BannerEventListener {
        override fun onPrebidSdkWin() { decision?.complete(AdServerDecision.PrebidWon) }
        override fun onAdServerWin(view: PlatformView, adSize: AdSize?) { decision?.complete(AdServerDecision.AdServerWon(view, adSize)) }
        override fun onAdFailed(error: PrebidAdError) {
            if (decision?.complete(AdServerDecision.Failed(error)) != true) failed(error)
        }
        override fun onAdClicked() { clicked() }
        override fun onAdClosed() { closed() }
    }

    /**
     * The primary ad server (GAM) the auction's bid goes to; null: the SDK renders the bid itself. Android's
     * `BannerView.setEventHandler` replaces it; the next load uses the new one, with its ad sizes.
     */
    var eventHandler: BannerEventHandler? = eventHandler
        set(value) {
            field = value
            value?.let {
                config.sizes += it.adSizes
                it.setBannerEventListener(adServerEvents)
            }
        }

    init {
        eventHandler?.setBannerEventListener(adServerEvents)
    }

    /** Prebid's creative is on screen: the listener hears it, and the ad server records its impression. */
    private fun displayed() {
        listener?.onAdDisplayed()
        eventHandler?.trackImpression()
    }

    /** `BANNER` (the default) and / or `VIDEO`: a video bid plays in the banner, muted, while it is on screen. */
    var adUnitFormats: Set<AdUnitFormat>
        get() = config.renderingFormats()
        set(value) {
            config.setRenderingFormats(value, interstitial = false)
            if (value.isNotEmpty()) formatsConfigured = true
        }

    /** [adUnitFormats] was set, so [setVideoPlacement] keeps it. */
    private var formatsConfigured = false

    /** Android `setVideoPlacementType`: a video-only banner, unless [adUnitFormats] was set. */
    fun setVideoPlacement(placement: Signals.Placement) {
        if (!formatsConfigured) config.setRenderingFormats(setOf(AdUnitFormat.VIDEO), interstitial = false)
        config.videoPlacement = placement
    }

    /** Seconds between refreshes, 30 to 120; 0 turns refresh off. The default is 60, as in the native SDKs. */
    var refreshIntervalSeconds: Int = DEFAULT_REFRESH_SECONDS
        set(value) {
            field = if (value <= 0) 0 else value.coerceIn(PrebidMobile.AUTO_REFRESH_DELAY_MIN_SECONDS, PrebidMobile.AUTO_REFRESH_DELAY_MAX_SECONDS)
        }

    private var job: Job? = null
    private var current: Shown? = null
    private var pending: Creative? = null

    fun loadAd() {
        if (mediationBid != null) {
            // The bid can be rendered (and its win notice sent) once.
            if (mediationShown) return PrebidLog.warn("BannerView", "A mediation bid is shown once.")
            mediationShown = true
        }
        job?.cancel()
        job = PrebidMobile.scope.launch(PrebidMobile.callbackDispatcher) {
            while (true) {
                loadOnce()
                if (refreshIntervalSeconds == 0 || mediationBid != null) break
                // As the native SDKs, a tick when refresh isn't allowed is skipped: the next one is a full interval later.
                do delay(refreshIntervalSeconds * 1000L) while (!refreshAllowed())
                adEvents.emit(AdEventType.REFRESH)
            }
        }
    }

    /**
     * No refresh while the banner is off screen, the creative is expanded / resized (as on Android) or its video
     * hasn't finished.
     */
    private fun refreshAllowed(): Boolean {
        val onScreen = PrebidMobile.services?.views?.exposure(ui.container)?.let { it > 0.0 } ?: true
        return onScreen && current?.isBusy != true
    }

    private suspend fun loadOnce() {
        adEvents.loadStarted()
        try {
            val handler = eventHandler
            when {
                mediationBid != null -> {
                    // The mediation network picked Prebid's line item: its bid is shown.
                    adEvents.show(mediationBid.bid)
                    adEvents.emit(AdEventType.PREBID_WON)
                    show(prepareCreative(mediationBid.config, mediationBid.bid))
                }
                handler == null -> show(loadCreative(config))
                else -> {
                    val round = CompletableDeferred<AdServerDecision>()
                    decision = round
                    val outcome = try {
                        auctionWithAdServer(config, round, handler::requestAd)
                    } finally {
                        decision = null
                    }
                    when (outcome) {
                        is AdServerOutcome.Prebid -> show(outcome.ad)
                        is AdServerOutcome.AdServer -> displayAdServerView(
                            outcome.view ?: throw PrebidException(ResultCode.THIRD_PARTY, "The ad server sent no view."),
                            outcome.size,
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            PrebidLog.warn("BannerView", "Failed to load an ad: ${e.message}")
            failed(e.toAdError())
        }
    }

    private suspend fun show(ad: LoadedAd) {
        // A new bid replaces the previous ad: it doesn't inherit its timer.
        cancelExpiry()
        loadingExpirySeconds = ad.expirationSeconds
        adEvents.show(ad.winningBid)
        bidResponse = ad.winningBid?.toBidResponse()
        when (ad) {
            is LoadedAd.Html -> display(ad.ad)
            is LoadedAd.Video -> displayVideo(ad.ad, ad)
            is LoadedAd.Plugin -> displayPlugin(ad)
        }
    }

    /** A plugin renderer's view; its events go straight to the listener. */
    private suspend fun displayPlugin(ad: LoadedAd.Plugin) {
        val container = ui.container as? PlatformView ?: return show(ad.loadFallback())
        val view = pluginCall("${ad.renderer.name}.createBannerView") {
            ad.renderer.createBannerView(container, ad.bid, pluginListener)
        } ?: return show(ad.loadFallback())
        creativeSize = AdSize(ad.bid.width, ad.bid.height).takeIf { it.width > 0 && it.height > 0 }
        pending?.destroy()
        pending = null
        ui.showPluginView(view)
        current?.destroy()
        current = PluginView
    }

    /** The primary ad server's own creative won: its view is shown as is. */
    private fun displayAdServerView(view: PlatformView, size: AdSize?) {
        cancelExpiry()
        loadingExpirySeconds = null
        bidResponse = null
        creativeSize = size
        pending?.destroy()
        pending = null
        ui.showPluginView(view)
        current?.destroy()
        current = PluginView
        loaded()
        // As the native SDKs: Android's reports the ad server's own ad as displayed, iOS's only Prebid's.
        if (!platformIsIos) listener?.onAdDisplayed()
    }

    private val pluginListener = object : BannerViewListener {
        override fun onAdLoaded() { adLoaded() }
        override fun onAdDisplayed() { listener?.onAdDisplayed() }
        override fun onAdFailed(error: PrebidAdError) { failed(error) }
        override fun onAdClicked() { clicked() }
        override fun onAdClosed() { closed() }
    }

    private object PluginView : Shown {
        override val isBusy: Boolean get() = false
        override fun destroy() {}
    }

    /** What the banner shows: an HTML creative, a video or a plugin's view. */
    private interface Shown {
        /** Refresh waits while this is true. */
        val isBusy: Boolean
        fun onLayoutChanged() {}
        fun destroy()
    }

    /** One HTML creative of the banner, or the end card of its video: its session and web view, made together. */
    private inner class Creative(ad: RenderableAd, private val endCard: EndCard? = null) : DisplayCallbacks, Shown {
        // An end card belongs to the video's impression: its own page isn't counted again.
        val session = DisplaySession(ad, MraidPlacement.INLINE, this, adEvents = adEvents.takeIf { endCard == null })
        val surface: CreativeSurface = ui.createSurface(session)

        override val isBusy: Boolean
            get() = session.mraid.state.let { it != MraidState.DEFAULT && it != MraidState.HIDDEN }

        override fun onLoaded() {
            if (pending !== this) return
            pending = null
            ui.show(surface)
            current?.destroy()
            current = this
            if (endCard == null) {
                creativeSize = session.ad?.let { AdSize(it.width, it.height) }
                adLoaded()
                displayed()
            }
        }

        override fun onClicked() {
            endCard?.clickTracking?.forEach { fireAndForget(expandVastMacros(it)) }
            clicked()
        }

        override fun onClosed() { closed() }

        // As the native banners: an expanded ad is presented over the app like a click-through, and closing either
        // is the banner's close event.
        override fun onExpanded() { clicked() }
        override fun onModalDismissed() { closed() }

        // iOS: the resized ad's modal (`bannerViewWillPresentModal`), not a click.
        override fun onResized() { listener?.onAdClicked() }

        override fun onFailed(message: String) {
            if (pending === this) pending = null
            if (endCard == null) failed(PrebidAdError(ResultCode.PREBID_SERVER_ERROR, message))
        }

        override fun onLayoutChanged() = session.onLayoutChanged()
        override fun destroy() = session.destroy()
    }

    private fun display(ad: RenderableAd, endCard: EndCard? = null) {
        pending?.destroy()
        // Shown once its page has loaded; the previous creative stays until then.
        pending = Creative(ad, endCard).also { it.session.start(it.surface) }
    }

    /** A video bid: plays muted while at least half of it is on screen, then shows its end card if it has one. */
    private inner class VideoCreative(ad: VideoAd, player: VideoPlayer, loaded: LoadedAd) : VideoCallbacks, InlineVideoHost, Shown {
        private val skadn = loaded.skadn
        val session = VideoSession(ad, player, this, muted = isMuted, minExposure = MIN_VIDEO_EXPOSURE, skadn = skadn, adEvents = adEvents)

        override val isBusy: Boolean get() = !session.isCompleted && !session.isDestroyed

        override fun onStarted() {}
        override fun onProgress(positionMillis: Long, durationMillis: Long) {}

        override fun onCompleted() {
            videoListener?.onVideoCompleted()
            val card = session.ad.endCard
            // As the native iOS SDK (a built-in video): Watch Again plays it again. The Android SDK's banner has none.
            if (card == null) return ui.setWatchAgain(current === this)
            if (current === this) display(card.toRenderable(skadn), card)
        }

        override fun onWatchAgainTapped() {
            if (current !== this || !session.isCompleted) return
            ui.setWatchAgain(false)
            session.replay()
        }

        override fun onClicked() { clicked() }

        // As an HTML banner's click-through: closing the SDK's browser is the banner's close event.
        override fun onClickThroughClosed() { closed() }

        override fun onFailed(message: String) {
            failed(PrebidAdError(ResultCode.INVALID_AD_OBJECT, message))
        }

        override fun onPaused() { videoListener?.onVideoPaused() }
        override fun onResumed() { videoListener?.onVideoResumed() }

        override fun onMuteChanged(muted: Boolean) {
            ui.setMuted(muted)
            if (muted) videoListener?.onVideoMuted() else videoListener?.onVideoUnMuted()
        }

        override fun onVideoTapped() = session.onTapped()

        override fun onSoundTapped() = session.toggleMute()

        fun setMuted(muted: Boolean) = session.setMuted(muted)

        override fun destroy() = session.destroy()
    }

    private suspend fun displayVideo(ad: VideoAd, loaded: LoadedAd) {
        val player = ui.createPlayer(ad.mediaUrl)
        try {
            awaitReady(player, ad)
        } catch (e: Throwable) {
            player.release()
            throw e
        }
        pending?.destroy()
        pending = null
        val creative = VideoCreative(ad, player, loaded)
        ui.showVideo(player, creative.session.isMuted, creative)
        ui.setSoundButtonVisible(isSoundButtonVisible)
        ui.friendlyObstructions().forEach(creative.session::addFriendlyObstruction)
        current?.destroy()
        current = creative
        // The slot's size, as for HTML: the bid's, else the banner's. The media file's size is only the size the
        // video was encoded at (a 300x250 slot can get a 640x360 file); the player fits the video in the slot.
        val bid = loaded.winningBid
        creativeSize = if (bid?.w != null && bid.w > 0 && bid.h != null && bid.h > 0) AdSize(bid.w, bid.h)
        else config.sizes.firstOrNull() ?: AdSize(ad.width, ad.height)
        creative.session.start()
        adLoaded()
        displayed()
    }

    /** The banner moved or changed size: MRAID creatives get the new geometry. */
    fun onLayoutChanged() {
        current?.onLayoutChanged()
    }

    fun stopRefresh() {
        job?.cancel()
        job = null
    }

    fun destroy() {
        stopRefresh()
        cancelExpiry()
        pending?.destroy()
        current?.destroy()
        pending = null
        current = null
        eventHandler?.destroy()
        if (pluginEventListener != null) PrebidMobilePluginRegister.unregisterEventListener(config.fingerprint)
    }

    companion object {
        const val DEFAULT_REFRESH_SECONDS = 60

        /** A banner video plays while half of it is on screen (IAB video viewability). */
        const val MIN_VIDEO_EXPOSURE = 0.5
    }
}

// endregion

// region Interstitial and rewarded

/** The platform half of an interstitial: players and the full-screen screen. Main thread only. */
internal interface InterstitialUi {
    /** What plugin renderers get to make their ads: the ad unit's context on Android, null on iOS. */
    val context: PlatformContext?

    /** A player for [url], loading but not shown. */
    fun createPlayer(url: String): VideoPlayer

    /**
     * Opens a full-screen screen for [host]; it calls [FullScreenHost.onScreenReady] once it can show the ad.
     * [presenter]: the iOS view controller to present from, or null. False when it can't.
     */
    fun present(presenter: Any?, host: FullScreenHost): Boolean
}

/**
 * Shared logic of [InterstitialRenderingAdUnit] and [RewardedAdUnit]: auction, loading the video, showing it full
 * screen. Events go to [listener] or [rewardedListener], whichever the public class uses.
 */
internal class InterstitialController(
    configId: String,
    private val ui: InterstitialUi,
    formats: Set<AdUnitFormat>,
    private val rewarded: Boolean,
    /** The primary ad server (GAM): an [InterstitialEventHandler] or a [RewardedEventHandler]; null: none. */
    private val eventHandler: Any? = null,
    /** A bid a mediation adapter renders: no auction. */
    private val mediationBid: MediationBid? = null,
) {
    val config = AdUnitConfig(configId, mutableSetOf(AdFormat.INTERSTITIAL)).apply {
        isOriginalAdUnit = false
        adPosition = AdPosition.FULLSCREEN
        isRewarded = rewarded
        // Like Android: an interstitial always asks for a banner, and for a video when it has the format.
        setRenderingFormats(formats, interstitial = true)
    }
    var listener: InterstitialAdUnitListener? = null
    var rewardedListener: RewardedAdUnitListener? = null

    /** The app's listener for a plugin renderer's own events. */
    var pluginEventListener: PluginEventListener? = null
        set(value) {
            field?.let { PrebidMobilePluginRegister.unregisterEventListener(config.fingerprint) }
            field = value
            value?.let { PrebidMobilePluginRegister.registerEventListener(it, config.fingerprint) }
        }

    /** The winning bid of the loaded ad, or null. */
    var bidResponse: BidResponse? = null
        private set

    /** True once the bid of the loaded ad expired; the ad can still be shown. */
    var isExpired: Boolean = false
        private set
    private var expiryJob: Job? = null

    private fun startExpiry(seconds: Int?) {
        cancelExpiry()
        seconds ?: return
        expiryJob = PrebidMobile.scope.launch(PrebidMobile.callbackDispatcher) {
            delay(seconds * 1000L)
            expiryJob = null
            // Only an ad loaded and not shown yet expires; the app is told, and may load a new one.
            if (!isLoaded || showing != null || isExpired) return@launch
            isExpired = true
            adEvents.emit(AdEventType.EXPIRED)
            (listener as? AdExpirationListener)?.onAdExpired()
            (rewardedListener as? AdExpirationListener)?.onAdExpired()
        }
    }

    private fun cancelExpiry() {
        expiryJob?.cancel()
        expiryJob = null
    }

    var adUnitFormats: Set<AdUnitFormat>
        get() = config.renderingFormats()
        set(value) = config.setRenderingFormats(value, interstitial = true)

    /** Seconds before a video can be skipped when its VAST has no `skipoffset`: 10 by default, at most 30. */
    var skipDelaySeconds: Int = DEFAULT_SKIP_DELAY_SECONDS
        set(value) { field = value.coerceAtLeast(0) }
    var isMuted: Boolean = false
    var isSoundButtonVisible: Boolean = false
    var closeButtonArea: Double = 0.0
    var closeButtonPosition: Position = Position.TOP_RIGHT
    var skipButtonArea: Double = 0.0
    var skipButtonPosition: Position = Position.TOP_RIGHT

    /** End of a video interstitial without end card: the close button by default, on both platforms. */
    var videoEnd: VideoEnd = VideoEnd.DEFAULT

    /**
     * iOS `isAutoCloseOnCompletionEnabled`: true closes the interstitial at the end of its video, false offers Watch
     * Again. Unset (false), the close button shows, as on Android.
     */
    var isAutoCloseOnCompletionEnabled: Boolean
        get() = videoEnd.autoCloses
        set(value) { videoEnd = VideoEnd.of(value) }

    /** Set by the app; null: shown on rewarded ads on iOS. */
    var progressIndicatorOverride: Boolean? = null

    /** iOS `isVideoProgressIndicatorVisible`: the countdown ring of the video. */
    var isVideoProgressIndicatorVisible: Boolean
        get() = progressIndicatorOverride ?: VideoEnd.defaultProgressIndicator(rewarded)
        set(value) { progressIndicatorOverride = value }

    /** Longest video accepted, in seconds; a longer VAST ad fails to load. Default 3600, as on Android. */
    var maxVideoDurationSeconds: Int
        get() = config.maxVideoDurationSeconds ?: DEFAULT_MAX_VIDEO_DURATION_SECONDS
        set(value) { config.maxVideoDurationSeconds = value }

    private var job: Job? = null
    private var loaded: LoadedAd? = null
    private var loadedPlayer: VideoPlayer? = null
    private var showing: FullScreenSession? = null
    private var plugin: PluginInterstitialController? = null
    private var pluginLoaded = false
    private var adServerLoaded = false
    private var decision: CompletableDeferred<AdServerDecision>? = null
    private var pluginExpirySeconds: Int? = null

    val isLoaded: Boolean get() = loaded != null || pluginLoaded || adServerLoaded

    /** The ad server's events: its decision, then the events of its own ad. */
    private val adServerEvents = object : RewardedEventListener {
        override fun onPrebidSdkWin() { decision?.complete(AdServerDecision.PrebidWon) }
        override fun onAdServerWin() { decision?.complete(AdServerDecision.AdServerWon(null)) }
        override fun onAdFailed(error: PrebidAdError) {
            if (decision?.complete(AdServerDecision.Failed(error)) != true) failed(error)
        }
        override fun onAdDisplayed() { listener?.onAdDisplayed(); rewardedListener?.onAdDisplayed() }
        override fun onAdClicked() { clicked() }
        override fun onAdClosed() = closed()
        override fun onUserEarnedReward(reward: Reward?) { rewarded(reward) }
    }

    init {
        when (eventHandler) {
            is RewardedEventHandler -> eventHandler.setRewardedEventListener(adServerEvents)
            is InterstitialEventHandler -> eventHandler.setInterstitialEventListener(adServerEvents)
        }
        mediationBid?.videoOptions?.let {
            skipDelaySeconds = it.skipDelaySeconds
            isMuted = it.muted
            isSoundButtonVisible = it.soundButtonVisible
            closeButtonArea = it.closeButton.area
            closeButtonPosition = it.closeButton.position
            skipButtonArea = it.skipButton.area
            skipButtonPosition = it.skipButton.position
            videoEnd = it.videoEnd
            progressIndicatorOverride = it.progressIndicator
        }
        if (config.maxVideoDurationSeconds == null) config.maxVideoDurationSeconds = DEFAULT_MAX_VIDEO_DURATION_SECONDS
    }

    private fun requestAdServerAd(bid: PrebidBid?) = when (eventHandler) {
        is RewardedEventHandler -> eventHandler.requestAd(bid)
        is InterstitialEventHandler -> eventHandler.requestAd(bid)
        else -> Unit
    }

    private fun showAdServerAd(presenter: Any?) = when (eventHandler) {
        is RewardedEventHandler -> eventHandler.show(presenter)
        is InterstitialEventHandler -> eventHandler.show(presenter)
        else -> Unit
    }

    /** A plugin renderer's ad reports straight to the listeners. */
    private val pluginEvents = object : PluginInterstitialListener {
        override fun onAdLoaded() {
            pluginLoaded = true
            loaded()
            startExpiry(pluginExpirySeconds)
        }
        override fun onAdDisplayed() = events.onDisplayed()
        override fun onAdFailed(error: PrebidAdError) = failed(error)
        override fun onAdClicked() = events.onClicked()
        override fun onAdClosed() = events.onClosed()
        override fun onUserEarnedReward(reward: Reward?) = events.onReward(reward)
    }

    private val events = object : FullScreenEvents {
        override fun onDisplayed() {
            listener?.onAdDisplayed()
            rewardedListener?.onAdDisplayed()
            if (showing != null) trackAdServerImpression()
        }
        override fun onClicked() { clicked() }
        override fun onClosed() {
            showing = null
            closed()
        }
        override fun onFailed(error: PrebidAdError) {
            showing = null
            failed(error)
        }
        override fun onReward(reward: Reward?) { rewarded(reward) }
    }

    private fun trackAdServerImpression() = when (eventHandler) {
        is RewardedEventHandler -> eventHandler.trackImpression()
        is InterstitialEventHandler -> eventHandler.trackImpression()
        else -> Unit
    }

    /** Ad events: a mediation bid's describe the mediation ad unit that won it. */
    private val adEvents get() = (mediationBid?.config ?: config).events

    private fun loaded() {
        adEvents.emit(AdEventType.AD_LOADED)
        listener?.onAdLoaded()
        rewardedListener?.onAdLoaded()
    }

    private fun clicked() {
        adEvents.emit(AdEventType.CLICK)
        listener?.onAdClicked()
        rewardedListener?.onAdClicked()
    }

    private fun closed() {
        adEvents.emit(AdEventType.CLOSE)
        listener?.onAdClosed()
        rewardedListener?.onAdClosed()
    }

    private fun rewarded(reward: Reward?) {
        adEvents.emit(AdEventType.REWARD)
        rewardedListener?.onUserEarnedReward(reward)
    }

    private fun failed(error: PrebidAdError) {
        adEvents.emit(AdEventType.AD_FAILED, errorCode = error.resultCode)
        listener?.onAdFailed(error)
        rewardedListener?.onAdFailed(error)
    }

    fun loadAd() {
        job?.cancel()
        clearLoaded()
        adEvents.loadStarted()
        job = PrebidMobile.scope.launch(PrebidMobile.callbackDispatcher) {
            try {
                var ad = when {
                    mediationBid != null -> {
                        // The mediation network picked Prebid's line item: its bid is shown.
                        adEvents.show(mediationBid.bid)
                        adEvents.emit(AdEventType.PREBID_WON)
                        prepareCreative(mediationBid.config, mediationBid.bid)
                    }
                    eventHandler == null -> loadCreative(config)
                    else -> {
                        val round = CompletableDeferred<AdServerDecision>()
                        decision = round
                        val outcome = try {
                            auctionWithAdServer(config, round, ::requestAdServerAd)
                        } finally {
                            decision = null
                        }
                        when (outcome) {
                            is AdServerOutcome.Prebid -> outcome.ad
                            is AdServerOutcome.AdServer -> {
                                // Shown through the handler; its events come through adServerEvents.
                                adServerLoaded = true
                                loaded()
                                return@launch
                            }
                        }
                    }
                }
                adEvents.show(ad.winningBid)
                bidResponse = ad.winningBid?.toBidResponse()
                val expirySeconds = ad.expirationSeconds
                if (ad is LoadedAd.Plugin) {
                    val plugin = ad
                    val controller = pluginCall("${plugin.renderer.name}.createInterstitialController") {
                        plugin.renderer.createInterstitialController(ui.context, plugin.bid, pluginEvents)
                    }
                    if (controller != null) {
                        // Loaded when the plugin says so.
                        this@InterstitialController.plugin = controller
                        pluginExpirySeconds = expirySeconds
                        return@launch
                    }
                    ad = plugin.loadFallback()
                }
                if (ad is LoadedAd.Video) {
                    // Loaded means playable: the player buffers before the ad is reported loaded.
                    val player = ui.createPlayer(ad.ad.mediaUrl)
                    try {
                        awaitReady(player, ad.ad)
                    } catch (e: Throwable) {
                        player.release()
                        throw e
                    }
                    loadedPlayer = player
                }
                loaded = ad
                loaded()
                startExpiry(expirySeconds)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                PrebidLog.warn("Interstitial", "Failed to load an ad: ${e.message}")
                failed(e.toAdError())
            }
        }
    }

    fun show(presenter: Any?) {
        cancelExpiry()
        if (adServerLoaded) {
            adServerLoaded = false
            showAdServerAd(presenter)
            return
        }
        val plugin = plugin
        if (plugin != null && pluginLoaded) {
            pluginLoaded = false
            pluginCall("The plugin's show") { plugin.show(presenter) }
            return
        }
        val ad = loaded ?: return failed(PrebidAdError(ResultCode.NO_BIDS, "No ad loaded: call loadAd() first."))
        val player = loadedPlayer
        loaded = null
        loadedPlayer = null
        val options = VideoOptions(
            skipDelaySeconds,
            isMuted,
            isSoundButtonVisible,
            ButtonLayout(closeButtonArea, closeButtonPosition),
            ButtonLayout(skipButtonArea, skipButtonPosition),
            videoEnd,
            progressIndicatorOverride,
        )
        // Prebid Server's `prebidmobilesdk` passthrough overrides the ad unit's settings for this ad.
        val session = FullScreenSession(ad, player, rewarded, ad.serverConfig.applyTo(options), events, adEvents = adEvents)
        showing = session
        if (!ui.present(presenter, session)) {
            showing = null
            player?.release()
            failed(PrebidAdError(ResultCode.INVALID_AD_OBJECT, "Can't present the interstitial."))
        }
    }

    private fun clearLoaded() {
        cancelExpiry()
        isExpired = false
        bidResponse = null
        adServerLoaded = false
        plugin?.destroy()
        plugin = null
        pluginLoaded = false
        loaded = null
        loadedPlayer?.release()
        loadedPlayer = null
    }

    fun destroy() {
        job?.cancel()
        clearLoaded()
        showing?.destroy()
        showing = null
        when (eventHandler) {
            is RewardedEventHandler -> eventHandler.destroy()
            is InterstitialEventHandler -> eventHandler.destroy()
        }
        if (pluginEventListener != null) PrebidMobilePluginRegister.unregisterEventListener(config.fingerprint)
    }

    companion object {
        const val DEFAULT_SKIP_DELAY_SECONDS = 10
        const val DEFAULT_MAX_VIDEO_DURATION_SECONDS = 3600
    }
}

// endregion
