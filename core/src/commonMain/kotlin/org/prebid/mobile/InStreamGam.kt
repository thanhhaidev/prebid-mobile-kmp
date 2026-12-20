@file:OptIn(kotlin.experimental.ExperimentalObjCRefinement::class)

package org.prebid.mobile

import kotlin.jvm.JvmStatic
import kotlin.native.HiddenFromObjC

/**
 * Android `Util`, for its one method an app calls: [generateInstreamUriForGam]. The rest of the native class is the
 * SDK's own plumbing and isn't ported. iOS: `IMAUtils.shared.generateInstreamUriForGAM` in the `PrebidMobile` module.
 */
@HiddenFromObjC
public object Util {
    /**
     * The GAM ad tag URL for an in-stream video player (IMA), with the bid's [prebidKeywords] in `cust_params`, as
     * prebid-mobile-android builds it. [sizes] must be 640x480 or 400x300.
     *
     * @throws IllegalArgumentException if [adUnit] or [sizes] is empty, or a size is another one.
     */
    @JvmStatic
    public fun generateInstreamUriForGam(adUnit: String, sizes: Set<AdSize>?, prebidKeywords: Map<String, String>?): String =
        InStreamGam.androidUri(adUnit, sizes, prebidKeywords)
}

/** The GAM in-stream ad tag URL of each native SDK; they differ in parameter order and keyword encoding. */
internal object InStreamGam {
    private const val GAM_ADS = "https://pubads.g.doubleclick.net/gampad/ads?"

    fun androidUri(adUnit: String, sizes: Set<AdSize>?, keywords: Map<String, String>?): String {
        require(adUnit.isNotEmpty()) { "adUnit should not be empty" }
        require(!sizes.isNullOrEmpty()) { "sizes should not be empty" }
        val sz = sizes.joinToString("|") { size ->
            require((size.width == 640 && size.height == 480) || (size.width == 400 && size.height == 300)) {
                "size should be either 640x480 or 400x300"
            }
            "${size.width}x${size.height}"
        }
        val uri = StringBuilder(GAM_ADS)
            .append("sz=").append(sz).append("&iu=").append(adUnit)
            .append("&impl=s&gdfp_req=1&env=vp&output=xml_vast4&unviewed_position_start=1")
        if (keywords != null) {
            uri.append("&cust_params=")
            keywords.forEach { (key, value) -> uri.append(key).append("%3D").append(value).append("%26") }
        }
        return uri.toString()
    }

    /** iOS: [sizes] as `WxH`; the keywords are joined with `&` and `=`, then those and `"#%/<>?@\^`{|}` escaped. */
    fun iosUri(adUnitId: String, sizes: List<String>, keywords: Map<String, String>?): String {
        require(sizes.isNotEmpty()) { "adslot size not provided" }
        val params = keywords.orEmpty().entries.joinToString("&") { "${it.key}=${it.value}" }
        return GAM_ADS + "output=xml_vast4&unviewed_position_start=1&gdfp_req=1&env=vp" +
            "&sz=" + sizes.joinToString("|") + "&iu=" + adUnitId + "&cust_params=" + escape(params)
    }

    private const val ESCAPED = "&=\"#%/<>?@\\^`{|}"

    private fun escape(text: String): String = buildString {
        for (c in text) {
            if (c in ESCAPED) append('%').append(c.code.toString(16).uppercase().padStart(2, '0')) else append(c)
        }
    }
}
