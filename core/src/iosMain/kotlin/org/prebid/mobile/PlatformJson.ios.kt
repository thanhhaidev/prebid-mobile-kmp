@file:OptIn(kotlin.experimental.ExperimentalObjCRefinement::class)

package org.prebid.mobile

import kotlinx.serialization.json.JsonObject

/** Only Android hands this type out; on iOS it holds the JSON text. */
@kotlin.native.HiddenFromObjC
public actual class PlatformJsonObject internal constructor(public val json: String) {
    override fun toString(): String = json
}

internal actual fun platformJsonObject(json: JsonObject): PlatformJsonObject = PlatformJsonObject(json.toString())
