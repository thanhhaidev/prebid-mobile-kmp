package org.prebid.mobile.compose

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntSize
import org.prebid.mobile.api.data.BidInfo
import org.prebid.mobile.NativeAdUnit
import org.prebid.mobile.PrebidNativeAd
import org.prebid.mobile.PrebidNativeAdEventListener
import org.prebid.mobile.ResultCode
import kotlin.concurrent.Volatile

/** Where an In-App native ad is. */
public enum class PrebidNativeAdStatus {
    /** Not loaded yet: call [PrebidNativeAdState.load]. */
    IDLE,
    LOADING,

    /** [PrebidNativeAdState.ad] holds the ad: [PrebidNativeAdBox] draws it. */
    LOADED,

    /** No ad: [PrebidNativeAdState.resultCode] says why. */
    FAILED,

    /** The bid ran out before it was shown long enough: it must not be shown any more. Load again for another. */
    EXPIRED,
}

/**
 * An In-App native ad with Compose state: [status], [ad] and [resultCode] are snapshot state. [load] runs the auction
 * of [adUnit] and reads the winning native bid from the SDK's cache, as `PrebidNativeAd.create(cacheId)` does.
 */
@Stable
public class PrebidNativeAdState internal constructor(
    public val adUnit: NativeAdUnit,
    private val fetch: (onDone: (BidInfo) -> Unit) -> Unit,
) {
    public var status: PrebidNativeAdStatus by mutableStateOf(PrebidNativeAdStatus.IDLE)
        private set

    /** The ad to draw while [status] is [PrebidNativeAdStatus.LOADED]; null otherwise. */
    public var ad: PrebidNativeAd? by mutableStateOf(null)
        private set

    /**
     * The auction's result code; null while loading. A successful auction without a native ad in the cache fails
     * with [ResultCode.NO_CACHED_BIDS].
     */
    public var resultCode: ResultCode? by mutableStateOf(null)
        private set

    // A load answered after a newer load started is dropped.
    private var generation = 0

    /** Runs an auction for a new ad, in place of the one shown. */
    public fun load() {
        val current = ++generation
        ad?.unregisterView()
        ad = null
        resultCode = null
        status = PrebidNativeAdStatus.LOADING
        fetch { info ->
            if (current == generation) {
                onFetched(info.resultCode, info.nativeCacheId ?: info.targetingKeywords?.get(LOCAL_CACHE_KEY))
            }
        }
    }

    internal fun onFetched(code: ResultCode, cacheId: String?) {
        val created = if (code == ResultCode.SUCCESS) cacheId?.let { PrebidNativeAd.create(it) } else null
        ad = created
        resultCode = if (code == ResultCode.SUCCESS && created == null) ResultCode.NO_CACHED_BIDS else code
        status = if (created != null) PrebidNativeAdStatus.LOADED else PrebidNativeAdStatus.FAILED
    }

    internal fun onExpired(expired: PrebidNativeAd) {
        if (ad !== expired) return
        ad = null
        status = PrebidNativeAdStatus.EXPIRED
    }

    internal fun dispose() {
        generation++
        ad?.unregisterView()
        adUnit.destroy()
    }

    private companion object {
        const val LOCAL_CACHE_KEY = "hb_cache_id_local"
    }
}

/**
 * An In-App native ad unit for [configId], kept across recompositions and destroyed when it leaves the composition.
 * [configure] sets its assets and event trackers (`nativeParameters`) once, when it is made: a native request needs
 * at least one asset. Call [PrebidNativeAdState.load], then draw the ad with [PrebidNativeAdBox].
 */
@Composable
public fun rememberPrebidNativeAd(configId: String, configure: NativeAdUnit.() -> Unit): PrebidNativeAdState {
    val state = remember(configId) {
        val unit = NativeAdUnit(configId).apply(configure)
        PrebidNativeAdState(unit) { onDone -> unit.fetchDemand { info -> onDone(info) } }
    }
    DisposableEffect(state) { onDispose { state.dispose() } }
    return state
}

/**
 * Draws the loaded native ad of [state] with [content], the app's own layout; nothing while there is none. As
 * `registerView` does for views: the impression trackers fire once at least half of the box has been on screen for
 * a second, and a tap anywhere in it opens the ad's click URL and fires the click trackers. A button of its own
 * inside [content] takes its taps: call [PrebidNativeAd.performClick] from it. When the bid expires, the box
 * empties and [state] turns [PrebidNativeAdStatus.EXPIRED]. [listener] gets the ad's events.
 */
@Composable
public fun PrebidNativeAdBox(
    state: PrebidNativeAdState,
    modifier: Modifier = Modifier,
    listener: PrebidNativeAdEventListener? = null,
    content: @Composable BoxScope.(ad: PrebidNativeAd) -> Unit,
) {
    val ad = state.ad
    if (ad != null && state.status == PrebidNativeAdStatus.LOADED) {
        NativeAdBox(state, ad, modifier, listener, content)
    }
}

@Composable
private fun NativeAdBox(
    state: PrebidNativeAdState,
    ad: PrebidNativeAd,
    modifier: Modifier,
    listener: PrebidNativeAdEventListener?,
    content: @Composable BoxScope.(ad: PrebidNativeAd) -> Unit,
) {
    val app by rememberUpdatedState(listener)
    val exposure = remember(ad) { Exposure() }
    val window = LocalWindowInfo.current
    DisposableEffect(ad) {
        val expired = {
            state.onExpired(ad)
            app?.onAdExpired()
            Unit
        }
        val registered = ad.registerExposure({ exposure.share }, object : PrebidNativeAdEventListener {
            override fun onAdClicked() { app?.onAdClicked() }
            override fun onAdImpression() { app?.onAdImpression() }
            override fun onAdExpired() = expired()
        })
        // It ran out between the load and the box: nobody was listening then.
        if (!registered) expired()
        onDispose {
            exposure.share = 0.0
            ad.unregisterView()
        }
    }
    Box(
        modifier
            .onGloballyPositioned { exposure.share = visibleShare(it.size, it.boundsInWindow(), window.containerSize) }
            .clickable(interactionSource = null, indication = null) { ad.performClick() },
    ) {
        content(ad)
    }
}

/** The share of the box on screen, written by layout and read by the SDK's impression check on the main thread. */
private class Exposure {
    @Volatile var share: Double = 0.0
}

/**
 * The share (0 to 1) of a layout of [size] that is on screen: [visible] is its bounds in the window, already clipped
 * by its parents (a scrolling list, for one), and is clipped here to the [window] itself.
 */
internal fun visibleShare(size: IntSize, visible: Rect, window: IntSize): Double {
    val area = size.width.toDouble() * size.height
    if (area <= 0.0) return 0.0
    val onScreen = visible.intersect(Rect(0f, 0f, window.width.toFloat(), window.height.toFloat()))
    if (onScreen.isEmpty) return 0.0
    return (onScreen.width.toDouble() * onScreen.height / area).coerceIn(0.0, 1.0)
}
