package org.prebid.mobile.api.eid

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.serialization.json.JsonObject
import org.prebid.mobile.ExternalUserId
import org.prebid.mobile.internal.PrebidJson
import org.prebid.mobile.internal.toJsonOrNull
import org.prebid.mobile.internal.toPlain
import platform.Foundation.NSJSONSerialization
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create

@kotlin.native.ObjCName("ExtendedId", exact = true)
public actual interface ExtendedId {
    public actual val source: String

    /** iOS `toJSONDictionary()`: the ID's OpenRTB 2.6 JSON; empty when it has none. */
    @Suppress("UNCHECKED_CAST")
    public fun toJSONDictionary(): Map<String, Any> =
        ((this as? ExternalUserId)?.toJsonOrNull()?.toPlain() as? Map<String, Any>).orEmpty()
}

/** Through `NSJSONSerialization`, so the `NSNumber`s of a Swift dictionary stay numbers and booleans. */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal actual fun ExtendedId.eidJson(): JsonObject? {
    if (this is ExternalUserId) return toJsonOrNull()
    val dictionary = toJSONDictionary().takeIf { it.isNotEmpty() } ?: return null
    if (!NSJSONSerialization.isValidJSONObject(dictionary)) return null
    val data = NSJSONSerialization.dataWithJSONObject(dictionary, 0u, null) ?: return null
    val text = NSString.create(data, NSUTF8StringEncoding)?.toString() ?: return null
    return runCatching { PrebidJson.parseToJsonElement(text) as? JsonObject }.getOrNull()
}
