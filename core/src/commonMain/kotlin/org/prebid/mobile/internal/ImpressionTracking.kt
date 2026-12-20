package org.prebid.mobile.internal

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.prebid.mobile.PrebidMobile

/** What it takes to report a Prebid creative's impression: the bid's `burl` and the cache id it was rendered from. */
internal class ImpressionPayload(
    val burl: String?,
    val cacheId: String,
    /** The bid's SKAdNetwork view-through: an `SKAdImpression` starts with the impression (iOS `SkadnEventTracker`). */
    val skadn: org.prebid.mobile.internal.skadn.SkadnInfo? = null,
)

/**
 * The platform's view hierarchy, seen by the shared impression logic. Views are passed as `Any`
 * (Android `View`, iOS `UIView`); every call is made on the main thread.
 */
internal interface ViewInspector {
    /** First web view (`WebView` / `WKWebView`) in [root], depth first. */
    fun findWebView(root: Any): Any?

    /** Every web view in [root], depth first. */
    fun findWebViews(root: Any): List<Any> = listOfNotNull(findWebView(root))

    /** Text asset [key] of a GAM custom native format ad (`getText` / `string(forKey:)`), or null. */
    fun customNativeText(ad: Any, key: String): String? = null

    /** `document.body.innerHTML` of [webView], or null when it can't be read yet. */
    suspend fun innerHtml(webView: Any): String?

    /** Part of [view] that is on screen, from 0 to 1 (see [viewExposure] for [focused]). */
    fun exposure(view: Any, focused: Boolean = true): Double = viewExposure(view, focused).fraction

    /**
     * Part of [view] that is on screen, with what is visible and what hides it, for MRAID 3. With [focused], as the
     * native SDKs' exposure checkers, none while the view's window doesn't have focus (Android: under the
     * notification shade, a dialog, another app's window) or the app isn't active (iOS: in the background, under
     * Control Center or a call): the ad isn't being seen then, so its video pauses, MRAID reports it not viewable,
     * and impressions and refreshes wait. Native ads count without it, as in the native SDKs.
     */
    fun viewExposure(view: Any, focused: Boolean = true): ViewExposure

    /** Reports screens shown from now on (activities / presented view controllers), for interstitials. */
    fun watchNewScreens(): ScreenWatcher

    /** Calls [action] when [view] is tapped, until the registration is removed. Keep it as long as it is needed. */
    fun onClick(view: Any, action: () -> Unit): ClickRegistration

    /** Calls [action] on a tap in [view] without taking the tap from what is under it (a third-party creative). */
    fun onTapThrough(view: Any, action: () -> Unit): ClickRegistration = onClick(view, action)

    /** Opens [url] outside the app. */
    fun openUrl(url: String): Boolean

    /**
     * Opens [url] (http or https) in the SDK's in-app browser, as the native SDKs open an ad's click-through.
     * [onClosed] runs on the main thread once the user closes it. False when it can't be shown.
     */
    fun openInAppBrowser(url: String, onClosed: () -> Unit): Boolean = false

    /**
     * Plays the video at [url] (http or https) in the SDK's full-screen player, with a close button, for MRAID
     * `playVideo`. [onClosed] runs on the main thread once the user closes it. False when it can't be shown.
     */
    fun playVideo(url: String, onClosed: () -> Unit): Boolean = false
}

/** The click-through of a rendered ad: an http(s) [url] in the in-app browser, anything else outside the app. */
internal fun ViewInspector.openClickThrough(url: String, onBrowserClosed: () -> Unit): Boolean =
    (isWebUrl(url) && openInAppBrowser(url, onBrowserClosed)) || openUrl(url)

internal fun isWebUrl(url: String): Boolean =
    url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

internal fun interface ClickRegistration {
    fun remove()
}

internal interface ScreenWatcher {
    /** Root view of the latest screen shown since the watcher was made, or null. */
    fun current(): Any?
    fun close()
}

internal expect class WeakRef<T : Any>(value: T) {
    fun get(): T?
}

/** Finds the Prebid cache id GAM put in a creative, like `AdViewUtils.findPrebidCacheID` on iOS. */
internal object CacheIdFinder {
    // \W+ skips the JSON/escaping between the key and the value, however the HTML was serialized.
    // hb_cache_id_local doesn't match: "_" is a word character.
    private val regex = Regex("hb_cache_id\\W+([0-9A-Za-z][0-9A-Za-z-]*)")

    fun find(html: String?): String? = html?.let { regex.find(it)?.groupValues?.get(1) }
}

/**
 * Reports the impression of a Prebid creative that the primary ad server (GAM…) renders, the way
 * `VisibilityMonitor` (Android) and `PrebidImpressionTracker` (iOS) do: wait for a web view in the ad view,
 * check that it renders the winning bid (same `hb_cache_id`), and fire `burl` once when any of it is on screen.
 */
internal class CreativeImpressionMonitor(
    private val inspector: ViewInspector,
    private val fire: (String) -> Unit,
    private val dispatcher: CoroutineDispatcher = PrebidMobile.callbackDispatcher,
    private val pollMillis: Long = 200,
    /** Called once the Prebid creative is on screen, with the share of it shown. */
    private val onImpression: (exposure: Double) -> Unit = {},
) {
    private var job: Job? = null

    /** Banner: the web view is somewhere in [adView]. Stops when the view is gone. */
    fun trackBanner(adView: Any, payload: ImpressionPayload) {
        val ref = WeakRef(adView)
        start(payload, interstitial = false, watcher = null) { ref.get() }
    }

    /** Interstitial: the web view is in the next screen the app shows. */
    fun trackInterstitial(payload: ImpressionPayload) {
        stop()
        val screens = inspector.watchNewScreens()
        start(payload, interstitial = true, watcher = screens) { screens.current() }
    }

    private fun start(payload: ImpressionPayload, interstitial: Boolean, watcher: ScreenWatcher?, root: () -> Any?) {
        stop()
        val newJob = PrebidMobile.scope.launch(dispatcher) {
            var checkedWebView: WeakRef<Any>? = null
            var matched = false
            while (isActive) {
                val rootView = root()
                if (rootView == null && !interstitial) break
                val webView = rootView?.let(inspector::findWebView)
                if (webView != null && webView !== checkedWebView?.get()) {
                    // A new web view: the first creative, or the ad view reloaded.
                    val cacheId = CacheIdFinder.find(inspector.innerHtml(webView))
                    if (cacheId != null) {
                        checkedWebView = WeakRef(webView)
                        matched = cacheId == payload.cacheId
                        if (!matched) {
                            PrebidLog.debug("Impression", "The creative isn't the Prebid winner ($cacheId)")
                            // An interstitial shows one creative: if it isn't ours, there is nothing to wait for.
                            if (interstitial) break
                        }
                    }
                }
                val exposure = if (matched && webView != null && webView === checkedWebView?.get()) inspector.exposure(webView) else 0.0
                if (exposure > 0.0) {
                    PrebidLog.debug("Impression", "Prebid creative on screen, firing burl")
                    payload.burl?.let(fire)
                    org.prebid.mobile.internal.skadn.Skadn.trackImpression(payload.skadn)
                    onImpression(exposure)
                    break
                }
                delay(pollMillis)
            }
        }
        // Also runs when the job is cancelled before it started.
        newJob.invokeOnCompletion { watcher?.close() }
        job = newJob
    }

    fun stop() {
        job?.cancel()
        job = null
    }
}
