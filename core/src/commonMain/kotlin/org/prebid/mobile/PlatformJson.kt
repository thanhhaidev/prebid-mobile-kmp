package org.prebid.mobile

import kotlinx.serialization.json.JsonObject

/**
 * Android's `org.json.JSONObject`: the type of the native SDK's `getJsonObject()` and `getJson()`, which give the
 * OpenRTB JSON an object adds to a request. iOS has no such methods; there the type is never handed out.
 */
public expect class PlatformJsonObject

internal expect fun platformJsonObject(json: JsonObject): PlatformJsonObject
