package org.prebid.mobile.api.data

import kotlin.jvm.JvmStatic
import org.prebid.mobile.ResultCode
import org.prebid.mobile.Signals

/** The result of a mediation ad unit's auction (Android `FetchDemandResult`). [toResultCode] gives the [ResultCode]. */
public enum class FetchDemandResult {
    SUCCESS,
    INVALID_ACCOUNT_ID,
    INVALID_CONFIG_ID,
    INVALID_SIZE,
    INVALID_CONTEXT,
    INVALID_AD_OBJECT,
    INVALID_HOST_URL,
    NETWORK_ERROR,
    TIMEOUT,
    NO_BIDS,
    SERVER_ERROR,
    NO_CACHED_BIDS,
    SDK_NOT_INITIALIZED;

    public fun toResultCode(): ResultCode = when (this) {
        SUCCESS -> ResultCode.SUCCESS
        INVALID_ACCOUNT_ID -> ResultCode.INVALID_ACCOUNT_ID
        INVALID_CONFIG_ID -> ResultCode.INVALID_CONFIG_ID
        INVALID_SIZE -> ResultCode.INVALID_SIZE
        INVALID_CONTEXT -> ResultCode.INVALID_CONTEXT
        INVALID_AD_OBJECT -> ResultCode.INVALID_AD_OBJECT
        INVALID_HOST_URL -> ResultCode.INVALID_HOST_URL
        NETWORK_ERROR -> ResultCode.NETWORK_ERROR
        TIMEOUT -> ResultCode.TIMEOUT
        NO_BIDS -> ResultCode.NO_BIDS
        NO_CACHED_BIDS -> ResultCode.NO_CACHED_BIDS
        SDK_NOT_INITIALIZED -> ResultCode.SDK_NOT_INITIALIZED
        SERVER_ERROR -> ResultCode.PREBID_SERVER_ERROR
    }

    public companion object {
        public const val NO_BIDS_MESSAGE: String = "Failed to parse bids. No winning bids were found."
        public const val NO_CACHED_BIDS_MESSAGE: String = "No bids with successful Prebid Cache entries were found."
        public const val SDK_NOT_INITIALIZED_MESSAGE: String = "Prebid SDK is not initialized."

        private val storedRequestNotFound = Regex("^Invalid request: Stored Request with ID=\".*\" not found.")
        private val storedImpNotFound = Regex("^Invalid request: Stored Imp with ID=\".*\" not found.")
        private val invalidBannerSize = Regex("^Invalid request: Request imp\\[\\d\\].banner.format\\[\\d\\] must define non-zero \"h\" and \"w\" properties.")
        private val invalidInterstitialSize = Regex("Invalid request: Unable to set interstitial size list")

        @JvmStatic
        public fun fromResultCode(resultCode: ResultCode): FetchDemandResult = when (resultCode) {
            ResultCode.SUCCESS -> SUCCESS
            ResultCode.INVALID_ACCOUNT_ID -> INVALID_ACCOUNT_ID
            ResultCode.INVALID_CONFIG_ID -> INVALID_CONFIG_ID
            ResultCode.INVALID_CONTEXT -> INVALID_CONTEXT
            ResultCode.INVALID_HOST_URL -> INVALID_HOST_URL
            ResultCode.INVALID_SIZE -> INVALID_SIZE
            ResultCode.INVALID_AD_OBJECT -> INVALID_AD_OBJECT
            ResultCode.NO_BIDS -> NO_BIDS
            ResultCode.NO_CACHED_BIDS -> NO_CACHED_BIDS
            ResultCode.SDK_NOT_INITIALIZED -> SDK_NOT_INITIALIZED
            ResultCode.PREBID_SERVER_ERROR -> SERVER_ERROR
            ResultCode.TIMEOUT -> TIMEOUT
            ResultCode.NETWORK_ERROR -> NETWORK_ERROR
            else -> NETWORK_ERROR
        }

        /** The result an error message of Prebid Server means, as on Android. */
        @JvmStatic
        public fun parseErrorMessage(msg: String): FetchDemandResult = when {
            SDK_NOT_INITIALIZED_MESSAGE in msg -> SDK_NOT_INITIALIZED
            NO_CACHED_BIDS_MESSAGE in msg -> NO_CACHED_BIDS
            "No bids" in msg || msg == NO_BIDS_MESSAGE -> NO_BIDS
            "Timeout" in msg -> TIMEOUT
            "Network Error" in msg || "No internet" in msg -> NETWORK_ERROR
            storedRequestNotFound.containsMatchIn(msg) || "No stored request" in msg -> INVALID_ACCOUNT_ID
            storedImpNotFound.containsMatchIn(msg) || "Stored Imp with ID" in msg -> INVALID_CONFIG_ID
            invalidBannerSize.containsMatchIn(msg) || invalidInterstitialSize.containsMatchIn(msg) ||
                "Request imp[0].banner.format" in msg -> INVALID_SIZE
            else -> SERVER_ERROR
        }
    }
}

/** Where a video plays in a `BannerView` (Android `VideoPlacementType`): sent as `imp.video.placement`. */
public enum class VideoPlacementType(public val value: Int) {
    IN_BANNER(2),
    IN_ARTICLE(3),
    IN_FEED(4);

    internal fun toPlacement(): Signals.Placement = when (this) {
        IN_BANNER -> Signals.Placement.InBanner
        IN_ARTICLE -> Signals.Placement.InArticle
        IN_FEED -> Signals.Placement.InFeed
    }

    public companion object {
        @JvmStatic
        public fun mapToVideoPlacementType(placementTypeValue: Int): VideoPlacementType? = entries.firstOrNull { it.value == placementTypeValue }

        internal fun from(placement: Signals.Placement?): VideoPlacementType? = placement?.let { mapToVideoPlacementType(it.value) }
    }
}
