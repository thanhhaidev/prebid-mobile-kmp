package org.prebid.mobile.api.eid

import kotlinx.serialization.json.JsonObject
import org.json.JSONObject
import org.prebid.mobile.ExternalUserId
import org.prebid.mobile.internal.PrebidJson
import org.prebid.mobile.internal.toJsonOrNull

public actual interface ExtendedId {
    public actual val source: String

    /** The ID's OpenRTB 2.6 JSON; null when it has none (an [ExternalUserId] without a uid). */
    public fun getJson(): JSONObject? = (this as? ExternalUserId)?.toJsonOrNull()?.let { JSONObject(it.toString()) }

    public companion object {
        /**
         * Android `ExtendedId.wrap(json)`: an ID given as its OpenRTB 2.6 JSON, sent as it is. Throws
         * `IllegalArgumentException` when [json] has no non-empty `source` string or can't be encoded.
         */
        @JvmStatic
        public fun wrap(json: JSONObject): ExtendedId = RawExtendedId(json)
    }
}

private class RawExtendedId(json: JSONObject) : ExtendedId {
    private val encoded: String
    override val source: String

    init {
        val source = json.opt("source")
        require(source is String && source.isNotEmpty()) { "Extended ID JSON must contain a non-empty \"source\" string" }
        // toString() is null for JSON it can't encode (a NaN number). The message leaves out the JSON: it holds user IDs.
        encoded = json.toString() ?: throw IllegalArgumentException("Extended ID JSON from source $source can't be encoded")
        this.source = source
    }

    override fun getJson(): JSONObject = JSONObject(encoded)
}

internal actual fun ExtendedId.eidJson(): JsonObject? = when (this) {
    is ExternalUserId -> toJsonOrNull()
    else -> getJson()?.toString()?.let { runCatching { PrebidJson.parseToJsonElement(it) as? JsonObject }.getOrNull() }
}
