package org.prebid.mobile.internal.rendering

import kotlin.time.TimeSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.prebid.mobile.PrebidMobile
import org.prebid.mobile.events.AdEventType
import org.prebid.mobile.internal.AdEventEmitter
import org.prebid.mobile.internal.ViewabilityMeter
import org.prebid.mobile.internal.fireAndForget
import org.prebid.mobile.internal.measurement.FriendlyObstruction
import org.prebid.mobile.internal.measurement.MEASUREMENT_FINISH_DELAY_MILLIS
import org.prebid.mobile.internal.measurement.MeasurementSession
import org.prebid.mobile.internal.openClickThrough
import org.prebid.mobile.internal.platformIsIos
import org.prebid.mobile.internal.skadn.Skadn

/** A platform web view showing one creative, made by the platform's banner / interstitial view. */
internal interface CreativeSurface {
    /** The web view, for on-screen checks. */
    val webView: Any

    fun load(html: String)
    fun evaluate(script: String)
    fun metrics(): MraidMetrics
    /** Full screen: the ad's own web view, or [twoPart]'s page in a second one ([TwoPartPage.attach]). */
    fun expand(twoPart: TwoPartPage?): Boolean
    fun resize(frame: MraidRect, closePosition: ClosePosition): Boolean
    fun collapse()

    /** The inline creative closed itself. */
    fun hide()
    fun destroy()

    /** MRAID `storePicture`: asks the user, then saves the picture; see [MraidHost.storePicture]. */
    fun storePicture(url: String, onFailed: (String) -> Unit): Boolean = false

    /** MRAID `createCalendarEvent`: the platform's screen to add the event. */
    fun createCalendarEvent(event: MraidCalendarEvent): Boolean = false

    /** See [MraidHost.lockOrientation]; [collapse] and [destroy] give the orientation back. */
    fun lockOrientation(lock: OrientationLock?) {}

    /** MRAID `supports` on this platform. */
    fun mraidSupports(): Map<String, Boolean> = DEFAULT_MRAID_SUPPORTS

    /** The device's media volume, from 0 to 100, or null when unknown (MRAID 3 `audioVolumeChange`). */
    fun audioVolume(): Double? = null

    /** Whether the app keeps its screens in one orientation (MRAID 3 `getCurrentAppOrientation`). */
    fun orientationLocked(): Boolean = false
}

/** No telephony, calendar, photos or location; inline video. */
internal val DEFAULT_MRAID_SUPPORTS = linkedMapOf(
    "sms" to false, "tel" to false, "calendar" to false, "storePicture" to false,
    "inlineVideo" to true, "location" to false, "vpaid" to false,
)

/**
 * Frame of a [width] x [height] creative in a full-screen [container]: centered at its own size when it fits,
 * scaled down to fit otherwise, the whole container when the bid has no size.
 */
internal fun fullScreenFrame(width: Int, height: Int, container: MraidRect): MraidRect {
    if (width <= 0 || height <= 0) return container
    val scale = minOf(1.0, container.width.toDouble() / width, container.height.toDouble() / height)
    val w = (width * scale).toInt()
    val h = (height * scale).toInt()
    return MraidRect(container.x + (container.width - w) / 2, container.y + (container.height - h) / 2, w, h)
}

internal interface DisplayCallbacks {
    /** The page finished loading: the creative can be shown. */
    fun onLoaded()
    fun onClicked()

    /** The creative asked to close (`mraid.close()` in the default state) or the user closed the interstitial. */
    fun onClosed()
    fun onFailed(message: String)

    /** MRAID `expand`: the ad now covers the app. */
    fun onExpanded() {}

    /** iOS: MRAID `resize` from the default state, which the native SDK presents as a modal. */
    fun onResized() {}

    /** What the ad opened over the app closed: its click-through browser, or its expanded state. */
    fun onModalDismissed() {}
}

/**
 * One creative being shown: MRAID, click-throughs and the impression. The platform view forwards the web view's
 * events to it; it runs on the main thread.
 */
internal class DisplaySession(
    val ad: RenderableAd,
    val placement: MraidPlacement,
    private val callbacks: DisplayCallbacks,
    private val pollMillis: Long = 200,
    /**
     * The OM session of the video before this end card, as iOS: it goes on measuring the ad, already loaded and
     * counted, and is finished with this page.
     */
    private val continuedMeasurement: MeasurementSession? = null,
    /** The ad unit's ad events: impression and viewability of this creative; null: not counted (an end card). */
    private val adEvents: AdEventEmitter? = null,
) : MraidHost {
    private val clock = TimeSource.Monotonic.markNow()
    private val viewability = ViewabilityMeter(ViewabilityMeter.DISPLAY_MILLIS)
    private lateinit var surface: CreativeSurface
    val mraid = MraidController(placement, this)
    private var watcher: Job? = null
    private var loaded = false
    private var impressionFired = false
    private var measurement: MeasurementSession? = continuedMeasurement
    private val obstructions = ArrayList<FriendlyObstruction>()
    var isDestroyed = false
        private set

    /** The web view, once the session started in one. */
    val surfaceView: Any? get() = if (::surface.isInitialized) surface.webView else null

    fun start(surface: CreativeSurface) {
        this.surface = surface
        // The OM SDK JS service goes in the page, for the creative's verification scripts.
        surface.load(PrebidMobile.services?.measurement?.injectScript(ad.html) ?: ad.html)
    }

    /** A view of the SDK over the creative (close button): the OM session doesn't count it as hiding the ad. */
    fun addFriendlyObstruction(obstruction: FriendlyObstruction) {
        obstructions += obstruction
        measurement?.addFriendlyObstruction(obstruction)
    }

    /** As on Android: the OM session starts once the page has loaded, and reports it loaded. */
    private fun startMeasurement() {
        if (continuedMeasurement != null) return
        val session = PrebidMobile.services?.measurement?.createHtmlSession(surface.webView) ?: return
        obstructions.forEach(session::addFriendlyObstruction)
        session.start()
        session.loaded()
        measurement = session
    }

    // region events from the web view

    fun onPageLoaded() {
        if (loaded || isDestroyed) return
        loaded = true
        mraid.onPageLoaded()
        startMeasurement()
        callbacks.onLoaded()
        watchExposure()
    }

    fun onMessage(message: String) {
        if (!isDestroyed) mraid.onMessage(message)
    }

    /** A navigation the user started (a link, `window.open`): opened outside the app. */
    fun onLinkClicked(url: String) {
        if (!isDestroyed) open(url)
    }

    private val actionUrls = HashMap<String, () -> Unit>()

    /** A navigation to [url] runs [action] instead, once: the `rwdd` reward events of rewarded creatives. */
    fun registerActionUrl(url: String, action: () -> Unit) {
        actionUrls[url] = action
    }

    /**
     * The creative tried to navigate after it loaded (the web view blocks it). An action URL runs its action;
     * otherwise a navigation the user started is a click-through and any other is ignored.
     */
    fun onNavigation(url: String, byUser: Boolean) {
        if (isDestroyed) return
        actionUrls.remove(url)?.let { return it() }
        if (byUser) open(url)
    }

    fun onRenderFailed(message: String) {
        if (isDestroyed) return
        destroy()
        callbacks.onFailed(message)
    }

    /** The SDK's close button. */
    fun onCloseTapped() {
        if (isDestroyed) return
        // Before the page loaded there is no MRAID state to go back from: just close.
        if (mraid.state == MraidState.LOADING) closeAd() else mraid.closeFromUser()
    }

    fun onLayoutChanged() {
        if (!isDestroyed) mraid.onLayoutChanged()
    }

    // endregion

    private fun watchExposure() {
        val views = PrebidMobile.services?.views ?: return
        watcher = PrebidMobile.scope.launch(PrebidMobile.callbackDispatcher) {
            var lastPosition: MraidRect? = null
            while (isActive) {
                // Moves and size changes reach MRAID here, whatever the platform's layout callbacks are.
                val position = surface.metrics().currentPosition
                if (lastPosition != null && position != lastPosition) mraid.onLayoutChanged()
                lastPosition = position
                val exposure = views.viewExposure(surface.webView)
                val onScreen = exposure.fraction > 0.0
                mraid.onViewableChanged(onScreen)
                mraid.onExposureChanged(exposure)
                mraid.onVolumeChanged(surface.audioVolume())
                if (onScreen && !impressionFired) {
                    impressionFired = true
                    ad.impressionUrls.forEach(::fireAndForget)
                    if (continuedMeasurement == null) measurement?.impression()
                    Skadn.trackImpression(ad.skadn)
                    adEvents?.emit(AdEventType.IMPRESSION, exposure = exposure.fraction)
                }
                if (viewability.update(exposure.fraction, clock.elapsedNow().inWholeMilliseconds)) {
                    adEvents?.emit(AdEventType.VIEWABLE_IMPRESSION, exposure = exposure.fraction)
                }
                delay(pollMillis)
            }
        }
    }

    fun destroy() {
        if (isDestroyed) return
        isDestroyed = true
        watcher?.cancel()
        if (impressionFired) {
            viewability.finish(clock.elapsedNow().inWholeMilliseconds)
            adEvents?.emit(AdEventType.VIEW_ENDED, durationMillis = viewability.timeInViewMillis, exposure = viewability.maxExposure)
        }
        if (!::surface.isInitialized) return
        val session = measurement ?: return surface.destroy()
        measurement = null
        session.finish()
        // The OM SDK still talks to the page for a moment after the session finished.
        val surface = surface
        PrebidMobile.scope.launch(PrebidMobile.callbackDispatcher) {
            delay(MEASUREMENT_FINISH_DELAY_MILLIS)
            surface.destroy()
        }
    }

    // region MraidHost

    override fun evaluate(script: String) = surface.evaluate(script)
    override fun metrics(): MraidMetrics = surface.metrics()

    override fun open(url: String) {
        // A bid with SKAdNetwork click attribution opens the App Store product page instead (iOS).
        val opened = Skadn.openProductPage(ad.skadn) ||
            PrebidMobile.services?.views?.openClickThrough(url) { if (!isDestroyed) callbacks.onModalDismissed() } == true
        if (opened) callbacks.onClicked()
    }

    override fun playVideo(url: String): Boolean {
        // As the native SDKs: closing the player is the banner's close event on iOS only.
        val shown = PrebidMobile.services?.views?.playVideo(url) {
            if (platformIsIos && !isDestroyed) callbacks.onModalDismissed()
        } == true
        if (shown) callbacks.onClicked()
        return shown
    }

    // As Android: neither is a click, and the ad stays as it was.
    override fun storePicture(url: String, onFailed: (String) -> Unit): Boolean =
        !isDestroyed && surface.storePicture(url) { if (!isDestroyed) onFailed(it) }

    override fun createCalendarEvent(event: MraidCalendarEvent): Boolean = !isDestroyed && surface.createCalendarEvent(event)

    override fun lockOrientation(lock: OrientationLock?) {
        if (!isDestroyed) surface.lockOrientation(lock)
    }

    private var expanded = false

    override fun expand(url: String?): Boolean {
        if (!surface.expand(url?.let { TwoPartPage(it, this) })) return false
        expanded = true
        callbacks.onExpanded()
        return true
    }

    /** The page of a two-part expand closed: back to the ad, as the SDK's close button. */
    fun closeExpanded() {
        if (!isDestroyed && mraid.state == MraidState.EXPANDED) mraid.closeFromUser()
    }

    fun audioVolume(): Double? = surface.audioVolume()

    private var resized = false

    override fun resize(frame: MraidRect, closePosition: ClosePosition): Boolean {
        if (!surface.resize(frame, closePosition)) return false
        // As the native iOS SDK, which presents a resized ad in a modal: the first resize is its presentation.
        // The Android SDK reports nothing.
        if (platformIsIos && !resized && !expanded) {
            resized = true
            callbacks.onResized()
        }
        return true
    }

    override fun collapse() {
        surface.collapse()
        // As the native SDKs: back from expanded closes what the ad opened; back from resized does on iOS only.
        if (expanded || resized) {
            expanded = false
            resized = false
            callbacks.onModalDismissed()
        }
    }

    override fun closeAd() {
        if (placement == MraidPlacement.INLINE) surface.hide()
        callbacks.onClosed()
    }

    override fun unloadAd(loaded: Boolean) {
        if (!loaded) return onRenderFailed("The ad called mraid.unload()")
        if (placement == MraidPlacement.INLINE) surface.hide()
    }

    override fun device(): MraidDevice {
        // As the bid request: the location only when the app shares it.
        val geo = if (PrebidMobile.shareGeoLocation) runCatching { PrebidMobile.services?.location() }.getOrNull() else null
        return MraidDevice(
            supports = surface.mraidSupports(),
            orientationLocked = surface.orientationLocked(),
            location = geo?.let {
                MraidLocation(it.latitude, it.longitude, it.accuracyMeters ?: -1.0, it.fixEpochSeconds ?: currentEpochSeconds())
            },
        )
    }

    // endregion
}

@OptIn(kotlin.time.ExperimentalTime::class)
private fun currentEpochSeconds(): Long = kotlin.time.Clock.System.now().epochSeconds
