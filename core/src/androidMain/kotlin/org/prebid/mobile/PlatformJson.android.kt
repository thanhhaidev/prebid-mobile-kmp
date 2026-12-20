package org.prebid.mobile

import kotlinx.serialization.json.JsonObject
import org.json.JSONObject

public actual typealias PlatformJsonObject = JSONObject

internal actual fun platformJsonObject(json: JsonObject): PlatformJsonObject = JSONObject(json.toString())
