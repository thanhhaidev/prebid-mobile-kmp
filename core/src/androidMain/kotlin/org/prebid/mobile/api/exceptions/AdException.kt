package org.prebid.mobile.api.exceptions

import org.prebid.mobile.PrebidAdError
import org.prebid.mobile.ResultCode

/** Why an ad of the rendering or mediation API failed (Android `AdException`): `"<type>: <message>"`. */
public class AdException(type: String, message: String) : Exception() {
    private val msg: String = "$type: $message"

    override val message: String get() = msg

    override fun toString(): String = "PrebidException: $msg"

    override fun equals(other: Any?): Boolean = other is AdException && other.msg == msg

    override fun hashCode(): Int = msg.hashCode()

    public companion object {
        public const val INIT_ERROR: String = "Initialization failed"
        public const val FAILED_TO_LOAD_BIDS: String = "Failed to load bids"
        public const val FAILED_TO_PARSE_RESPONSE: String = "Failed to parse response"
        public const val NO_BIDS: String = "No bids"
        public const val SERVER_ERROR: String = "Server error"
        public const val THIRD_PARTY: String = "Third Party SDK"
        public const val INTERNAL_ERROR: String = "SDK internal error"

        /** The native type of a [PrebidAdError]. */
        internal fun from(error: PrebidAdError): AdException = AdException(
            when (error.resultCode) {
                ResultCode.NO_BIDS, ResultCode.NO_CACHED_BIDS -> NO_BIDS
                ResultCode.PREBID_SERVER_ERROR, ResultCode.NETWORK_ERROR, ResultCode.TIMEOUT -> SERVER_ERROR
                ResultCode.THIRD_PARTY -> THIRD_PARTY
                ResultCode.SDK_NOT_INITIALIZED -> INIT_ERROR
                ResultCode.INVALID_ACCOUNT_ID, ResultCode.INVALID_CONFIG_ID, ResultCode.INVALID_HOST_URL,
                ResultCode.INVALID_SIZE -> FAILED_TO_LOAD_BIDS
                else -> INTERNAL_ERROR
            },
            error.message,
        )
    }
}
