package org.prebid.mobile.internal.skadn

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import org.prebid.mobile.PrebidMobile
import org.prebid.mobile.internal.ClickRegistration
import org.prebid.mobile.internal.LocalCache
import org.prebid.mobile.internal.PrebidJson
import org.prebid.mobile.internal.PrebidLog
import org.prebid.mobile.internal.ScreenWatcher
import org.prebid.mobile.internal.WeakRef
import org.prebid.mobile.internal.obj
import org.prebid.mobile.internal.str

/**
 * SKAdNetwork for a Prebid creative the ad server (GAM) renders, as iOS `PrebidStoreKitAdsHelper` and
 * `SKOverlayInterstitialManager` do for the original API: find the bid in the creative (its `hb_cache_id_local`,
 * else its `hb_uuid`), then open the App Store product page on a tap, or show the bid's `SKOverlay`.
 * Taps still reach the creative. Main thread.
 */
internal class StoreKitAdsFlow(
    private val dispatcher: CoroutineDispatcher = PrebidMobile.callbackDispatcher,
    private val pollMillis: Long = 200,
    private val attempts: Int = 50,
) {
    private var job: Job? = null
    private var click: ClickRegistration? = null
    private var overlay: Any? = null

    /** Banner: the creative is in [adView]. */
    fun startProductPage(adView: Any) {
        val ref = WeakRef(adView)
        find(watcher = null, root = { ref.get() }) { view, skadn -> attachProductPage(view, skadn) }
    }

    /** Interstitial: the creative is in the next screen the app shows. */
    fun startProductPageOnNextScreen() {
        val screens = PrebidMobile.services?.views?.watchNewScreens() ?: return
        find(screens, root = screens::current) { view, skadn -> attachProductPage(view, skadn) }
    }

    /** The `SKOverlay` of the bid shown in the next interstitial. */
    fun showOverlayOnNextScreen() {
        val screens = PrebidMobile.services?.views?.watchNewScreens() ?: return
        find(screens, root = screens::current) { view, skadn ->
            val item = skadn.itunesItem
            val info = skadn.overlay
            if (item == null || info == null) {
                PrebidLog.error(TAG, "The bid has no SKOverlay configuration")
                return@find
            }
            val storeKit = PrebidMobile.services?.storeKit ?: return@find
            overlay?.let(storeKit::dismissOverlay)
            overlay = storeKit.presentOverlay(item, info, view)
        }
    }

    fun dismissOverlay() {
        overlay?.let { PrebidMobile.services?.storeKit?.dismissOverlay(it) }
        overlay = null
    }

    fun stop() {
        job?.cancel()
        job = null
        click?.remove()
        click = null
    }

    private fun attachProductPage(view: Any, skadn: SkadnInfo) {
        if (skadn.product == null) {
            PrebidLog.error(TAG, "The bid has no SKAdNetwork product parameters")
            return
        }
        val inspector = PrebidMobile.services?.views ?: return
        click?.remove()
        click = inspector.onTapThrough(view) { Skadn.openProductPage(skadn) }
    }

    private fun find(watcher: ScreenWatcher?, root: () -> Any?, found: (Any, SkadnInfo) -> Unit) {
        job?.cancel()
        val inspector = PrebidMobile.services?.views ?: return watcher?.close() ?: Unit
        val newJob = PrebidMobile.scope.launch(dispatcher) {
            repeat(attempts) {
                if (!isActive) return@launch
                val view = root()
                if (view == null && watcher == null) return@launch
                if (view != null) {
                    for (webView in inspector.findWebViews(view)) {
                        val skadn = bidIn(inspector.innerHtml(webView))?.let(SkadnInfo::parse) ?: continue
                        found(view, skadn)
                        return@launch
                    }
                }
                delay(pollMillis)
            }
            PrebidLog.warn(TAG, "No Prebid bid with SKAdNetwork data found in the creative")
        }
        newJob.invokeOnCompletion { watcher?.close() }
        job = newJob
    }

    internal companion object {
        private const val TAG = "SKAdNetwork"
        private val localCacheId = Regex(
            "hb_cache_id_local\\W+(Prebid_[0-9A-Fa-f]{8}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{12})",
        )

        /** The cached bid the creative's HTML names, by `hb_cache_id_local`, else by the `hb_uuid` it contains. */
        fun bidIn(html: String?): JsonObject? {
            html ?: return null
            localCacheId.find(html)?.groupValues?.get(1)?.let { id ->
                LocalCache.get(id)?.let { return parse(it) }
                PrebidLog.warn(TAG, "No cached bid for $id")
            }
            return LocalCache.values().asSequence().mapNotNull(::parse).firstOrNull { bid ->
                val uuid = bid.obj("ext")?.obj("prebid")?.obj("targeting")?.str("hb_uuid")
                uuid != null && uuid in html
            }
        }

        private fun parse(json: String): JsonObject? = runCatching { PrebidJson.parseToJsonElement(json) as? JsonObject }.getOrNull()
    }
}
