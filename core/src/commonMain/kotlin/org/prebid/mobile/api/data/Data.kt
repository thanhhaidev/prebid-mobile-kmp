package org.prebid.mobile.api.data

import org.prebid.mobile.*

import kotlin.jvm.JvmOverloads
import org.prebid.mobile.internal.ImpressionPayload

/** Ad formats an ad unit asks bids for. */
@kotlin.native.ObjCName("AdFormat", "AdUnitFormat", exact = true)
public enum class AdUnitFormat { BANNER, VIDEO, NATIVE }

public enum class InitializationStatus {
    SUCCEEDED,
    SERVER_STATUS_WARNING,
    FAILED,

    /** iOS only, as in the native SDK: [PrebidMobile.shouldDisableStatusCheck] skipped the check. Android reports [SUCCEEDED]. */
    SERVER_STATUS_SKIPPED,
    ;

    /**
     * Android `getDescription()`: why the last initialization ended with this status ([FAILED] or
     * [SERVER_STATUS_WARNING]), or null. Shared by every initialization, as in the native SDK.
     */
    @OptIn(kotlin.experimental.ExperimentalObjCRefinement::class)
    @kotlin.native.HiddenFromObjC
    @kotlin.concurrent.Volatile
    public var description: String? = null
        internal set
}

/** Where the SDK puts the close and skip buttons of a full-screen ad. The SDK honors [TOP_LEFT] and [TOP_RIGHT], as the native SDKs do. */
public enum class Position {
    TOP_LEFT, TOP, TOP_RIGHT, RIGHT, BOTTOM_RIGHT, BOTTOM, BOTTOM_LEFT, LEFT;

    public companion object {
        /** The server's spelling: `topleft`, `topright`, `bottom`... `null` for anything else. */
        @kotlin.jvm.JvmStatic
        public fun fromString(value: String?): Position? = when (value?.lowercase()) {
            "topleft" -> TOP_LEFT
            "top" -> TOP
            "topright" -> TOP_RIGHT
            "right" -> RIGHT
            "bottomright" -> BOTTOM_RIGHT
            "bottom" -> BOTTOM
            "bottomleft" -> BOTTOM_LEFT
            "left" -> LEFT
            else -> null
        }
    }
}

/** What a finished bid request gives back to the publisher. */
@kotlin.native.ObjCName("PBMBidInfo", swiftName = "BidInfo", exact = true)
public class BidInfo internal constructor(
    public val resultCode: ResultCode,
    /** Keywords to pass to the primary ad server (GAM `customTargeting`, etc.). Null unless [resultCode] is SUCCESS. */
    public val targetingKeywords: Map<String, String>?,
    /** Seconds the winning bid stays valid, from `bid.exp`. */
    public val exp: Int?,
    /** Cache id of the response, for native ads rendered from the SDK's local cache. */
    public val nativeCacheId: String?,
    /** Win/impression event URLs of the winning bid, keyed by [EVENT_WIN] and [EVENT_IMP]. */
    public val events: Map<String, String>,
    /** The bid Prebid Server picked had no Prebid Cache entry, so the best cached bid was used instead. */
    public val isTopBidFiltered: Boolean = false,
    /** CPM of the winning bid (`bid.price`); null when no bid was designated or it had no price. */
    public val price: Double? = null,
    /** `cur` of the response, as sent. */
    public val currency: String? = null,
    public val creativeId: String? = null,
    public val adId: String? = null,
    /** `id` of the bid response. */
    public val requestId: String? = null,
    internal val impression: ImpressionPayload? = null,
) {
    /** The local cache id of a native bid: the `hb_cache_id_local` keyword, else [nativeCacheId]. */
    internal val localCacheId: String?
        get() = targetingKeywords?.get(org.prebid.mobile.internal.BidFetcher.KEY_LOCAL_CACHE_ID) ?: nativeCacheId

    public companion object {
        /** Keys of [events], the same strings as `BidInfo.EVENT_WIN`/`EVENT_IMP` on Android. */
        public const val EVENT_WIN: String = "ext.prebid.events.win"
        public const val EVENT_IMP: String = "ext.prebid.events.imp"
    }

    override fun toString(): String =
        "BidInfo(resultCode=$resultCode, price=$price $currency, targetingKeywords=$targetingKeywords, exp=$exp)"
}
