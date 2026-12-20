package org.prebid.mobile.api.eid

import kotlinx.serialization.json.JsonObject

/**
 * One OpenRTB 2.6 extended ID (an entry of `user.eids`), as the native SDKs define it: [source], and its JSON —
 * Android `getJson()` (with `ExtendedId.wrap(json)` for raw JSON), iOS `toJSONDictionary()` (with `RawExtendedId`).
 * [org.prebid.mobile.ExternalUserId] is one; an [ExtendedIdProvider] can return any.
 */
@kotlin.native.ObjCName("ExtendedId", exact = true)
public expect interface ExtendedId {
    public val source: String
}

/** The `user.eids` entry of this ID, null when it has none (no source, no uid, JSON that isn't an object). */
internal expect fun ExtendedId.eidJson(): JsonObject?
