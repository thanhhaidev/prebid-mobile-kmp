package org.prebid.mobile.addendum

import kotlin.jvm.JvmStatic
import kotlinx.coroutines.launch
import org.prebid.mobile.CacheManager
import org.prebid.mobile.PrebidMobile
import org.prebid.mobile.PrebidNativeAd
import org.prebid.mobile.PrebidNativeAdListener
import org.prebid.mobile.internal.PrebidLog

/**
 * Helpers for Prebid creatives that the primary ad server renders with the original API (Android
 * `org.prebid.mobile.addendum.AdViewUtils`, iOS `AdViewUtils`). Results arrive on the main thread.
 */
@kotlin.native.ObjCName("AdViewUtils", exact = true)
public object AdViewUtils {
    private const val TAG = "AdViewUtils"
    private val sizeRegex = Regex("hb_size\\W+([0-9]+)x([0-9]+)")
    private val sizeKeyRegex = Regex("hb_size\\W+")
    private val nativeRegex = Regex("%%Prebid%%.*%%Prebid%%")

    /** Receives the size of the Prebid creative in an ad view. */
    public interface PbFindSizeListener {
        public fun success(width: Int, height: Int)
        public fun failure(error: PbFindSizeError)
    }

    /**
     * Finds the size of the Prebid creative (its `hb_size`) in [adView], a GAM `AdManagerAdView` / `GAMBannerView`
     * or any view holding its web view, so the app can resize the ad view: GAM shows Prebid creatives in a
     * 1x1 slot.
     */
    @JvmStatic
    public fun findPrebidCreativeSize(adView: Any?, listener: PbFindSizeListener) {
        val inspector = PrebidMobile.services?.views
        val webViews = if (adView == null || inspector == null) emptyList() else inspector.findWebViews(adView)
        if (inspector == null || webViews.isEmpty()) return fail(listener, PbFindSizeError.NO_WEB_VIEW)
        PrebidMobile.scope.launch(PrebidMobile.callbackDispatcher) {
            val errors = ArrayList<PbFindSizeError>()
            // The last web view is the one GAM added last, as in the native SDKs.
            for (webView in webViews.asReversed()) {
                val html = inspector.innerHtml(webView)
                val error = when {
                    html.isNullOrEmpty() -> PbFindSizeError.NO_HTML
                    !sizeKeyRegex.containsMatchIn(html) -> PbFindSizeError.NO_SIZE_OBJECT
                    else -> {
                        val match = sizeRegex.find(html)
                        val width = match?.groupValues?.get(1)?.toIntOrNull()
                        val height = match?.groupValues?.get(2)?.toIntOrNull()
                        when {
                            match == null -> PbFindSizeError.NO_SIZE_VALUE
                            width == null || height == null -> PbFindSizeError.SIZE_UNPARSED
                            else -> return@launch listener.success(width, height)
                        }
                    }
                }
                errors += error
            }
            fail(listener, errors.singleOrNull() ?: PbFindSizeError.composite(errors))
        }
    }

    /**
     * Finds the Prebid native ad behind a GAM ad: a custom native format ad (`NativeCustomFormatAd` /
     * `GADCustomNativeAd`) with `isPrebid` = 1, or an ad view whose creative holds `%%Prebid%%<cache id>%%Prebid%%`.
     * [listener] is called once.
     */
    @JvmStatic
    public fun findNative(adObject: Any, listener: PrebidNativeAdListener) {
        val inspector = PrebidMobile.services?.views ?: return listener.onPrebidNativeNotFound()
        val isPrebid = inspector.customNativeText(adObject, "isPrebid")
        if (isPrebid != null) {
            if (isPrebid != "1") return listener.onPrebidNativeNotFound()
            val cacheId = inspector.customNativeText(adObject, "hb_cache_id_local")
            return deliver(cacheId, listener)
        }
        val webViews = inspector.findWebViews(adObject)
        if (webViews.isEmpty()) return listener.onPrebidNativeNotFound()
        PrebidMobile.scope.launch(PrebidMobile.callbackDispatcher) {
            for (webView in webViews.asReversed()) {
                val marker = inspector.innerHtml(webView)?.let { nativeRegex.find(it)?.value } ?: continue
                return@launch deliver(marker.split("%%").getOrNull(2), listener)
            }
            listener.onPrebidNativeNotFound()
        }
    }

    private fun deliver(cacheId: String?, listener: PrebidNativeAdListener) {
        val ad = cacheId?.takeIf { CacheManager.isValid(it) }?.let { PrebidNativeAd.create(it) }
        if (ad != null) listener.onPrebidNativeLoaded(ad) else listener.onPrebidNativeNotValid()
    }

    private fun fail(listener: PbFindSizeListener, error: PbFindSizeError) {
        PrebidLog.warn(TAG, error.description)
        listener.failure(error)
    }
}

/** Why [AdViewUtils.findPrebidCreativeSize] failed: the codes of the native SDKs. */
public class PbFindSizeError internal constructor(public val code: Int, public val description: String) {
    override fun toString(): String = "PbFindSizeError($code: $description)"

    public companion object {
        public const val UNSPECIFIED_CODE: Int = 201
        public const val COMPOSITE_FAILURE_CODE: Int = 203
        public const val NO_WEBVIEW_CODE: Int = 210
        public const val NO_HTML_CODE: Int = 230
        public const val NO_SIZE_OBJECT_CODE: Int = 240
        public const val NO_SIZE_VALUE_CODE: Int = 250
        public const val SIZE_UNPARSED_CODE: Int = 260

        internal val NO_WEB_VIEW = PbFindSizeError(NO_WEBVIEW_CODE, "The view doesn't include WebView")
        internal val NO_HTML = PbFindSizeError(NO_HTML_CODE, "The WebView doesn't have HTML")
        internal val NO_SIZE_OBJECT = PbFindSizeError(NO_SIZE_OBJECT_CODE, "The HTML doesn't contain a size object")
        internal val NO_SIZE_VALUE = PbFindSizeError(NO_SIZE_VALUE_CODE, "The size object doesn't contain a value")
        internal val SIZE_UNPARSED = PbFindSizeError(SIZE_UNPARSED_CODE, "The size value has a wrong format")

        internal fun composite(errors: List<PbFindSizeError>) = PbFindSizeError(
            COMPOSITE_FAILURE_CODE,
            "Detected issues: " + errors.joinToString(" ") { "Code:${it.code} Description:${it.description};" },
        )
    }
}
