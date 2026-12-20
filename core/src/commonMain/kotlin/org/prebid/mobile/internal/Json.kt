package org.prebid.mobile.internal

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull

internal val PrebidJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

/** Converts what a publisher passes as a plain map/list/primitive into JSON. Unknown types become their string form. */
internal fun Any?.toJsonElement(): JsonElement = when (this) {
    null -> JsonNull
    is JsonElement -> this
    is String -> JsonPrimitive(this)
    is Number -> JsonPrimitive(this)
    is Boolean -> JsonPrimitive(this)
    is Map<*, *> -> JsonObject(entries.associate { (k, v) -> k.toString() to v.toJsonElement() })
    is Iterable<*> -> JsonArray(map { it.toJsonElement() })
    is Array<*> -> JsonArray(map { it.toJsonElement() })
    is IntArray -> JsonArray(map { JsonPrimitive(it) })
    else -> JsonPrimitive(toString())
}

/** A JSON object that is built up in place, then frozen with [toJsonObject]. Null values are dropped. */
internal class JsonBuilder(initial: Map<String, JsonElement> = emptyMap()) {
    private val map = LinkedHashMap<String, JsonElement>(initial)
    private val children = LinkedHashMap<String, JsonBuilder>()

    operator fun set(key: String, value: Any?) {
        children.remove(key)
        if (value == null) map.remove(key) else map[key] = value.toJsonElement()
    }

    fun obj(key: String): JsonBuilder = children.getOrPut(key) { JsonBuilder((map[key] as? JsonObject) ?: emptyMap()) }

    fun remove(key: String) {
        map.remove(key)
        children.remove(key)
    }

    fun toJsonObject(): JsonObject {
        val result = LinkedHashMap(map)
        for ((key, child) in children) {
            val json = child.toJsonObject()
            if (json.isEmpty()) result.remove(key) else result[key] = json
        }
        return JsonObject(result)
    }
}

internal fun json(block: JsonBuilder.() -> Unit): JsonObject = JsonBuilder().apply(block).toJsonObject()

internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

/** Plain Kotlin values (maps, lists, strings, numbers, booleans, null) of a JSON element. */
internal fun JsonElement.toPlain(): Any? = when (this) {
    is JsonObject -> mapValues { it.value.toPlain() }
    is JsonArray -> map { it.toPlain() }
    JsonNull -> null
    is JsonPrimitive -> if (isString) content else booleanOrNull ?: longOrNull ?: doubleOrNull ?: content
}

@Suppress("UNCHECKED_CAST")
internal fun JsonObject.plainMap(key: String): Map<String, Any?>? = obj(key)?.toPlain() as? Map<String, Any?>
internal fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray
internal fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
internal fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
internal fun JsonObject.double(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull

/** `{"k": "v", "n": 1}` as `{"k": "v", "n": "1"}`, the way `JSONObject.optString` reads targeting values. */
internal fun JsonObject?.toStringMap(): Map<String, String> {
    if (this == null) return emptyMap()
    val out = LinkedHashMap<String, String>()
    for ((k, v) in this) {
        out[k] = when (v) {
            is JsonPrimitive -> v.contentOrNull ?: ""
            else -> v.toString()
        }
    }
    return out
}

/**
 * Merges a publisher's OpenRTB JSON into the request the SDK built, like `OpenRtbMerger` on Android and
 * `PBMORTBRequestMerger`-style logic on iOS: objects merge key by key, arrays of the same item type are
 * appended, anything else is replaced. Fields the SDK owns for privacy reasons are removed first.
 */
internal object OrtbMerger {
    private val userExtFields = setOf("consent")
    private val regsFields = setOf("gdpr", "us_privacy", "coppa")
    private val geoFields = setOf(
        "lat", "lon", "type", "accuracy", "lastfix", "country", "region", "regionfips104", "metro", "city", "zip", "utcoffset",
    )
    private val deviceFields = setOf(
        "ua", "dnt", "lmt", "ip", "ipv6", "devicetype", "make", "model", "os", "osv", "hwv", "flashver", "language",
        "carrier", "mccmnc", "ifa", "didsha1", "didmd5", "dpidsha1", "dpidmd5", "macsha1", "macmd5",
    )

    fun merge(request: JsonObject, openRtb: String?): JsonObject {
        if (openRtb.isNullOrBlank()) return request
        val parsed = try {
            PrebidJson.parseToJsonElement(openRtb) as? JsonObject
        } catch (e: Exception) {
            null
        }
        if (parsed == null) {
            PrebidLog.error("OrtbMerger", "Can't merge OpenRTB config: it is not a JSON object")
            return request
        }
        return mergeObjects(request, removeSensitiveData(parsed))
    }

    private fun removeSensitiveData(json: JsonObject): JsonObject {
        val out = json.toMutableMap()
        json.obj("user")?.let { user ->
            val userOut = user.toMutableMap()
            user.obj("ext")?.let { userOut["ext"] = JsonObject(it - userExtFields) }
            out["user"] = JsonObject(userOut)
        }
        json.obj("regs")?.let { out["regs"] = JsonObject(it - regsFields) }
        json.obj("geo")?.let { out["geo"] = JsonObject(it - geoFields) }
        json.obj("device")?.let { out["device"] = JsonObject(it - deviceFields) }
        return JsonObject(out)
    }

    fun mergeObjects(base: JsonObject, overlay: JsonObject): JsonObject {
        val out = LinkedHashMap<String, JsonElement>(base)
        for ((key, value) in overlay) {
            val existing = out[key]
            out[key] = when {
                existing == null -> value
                existing is JsonObject && value is JsonObject -> mergeObjects(existing, value)
                existing is JsonArray && value is JsonArray -> mergeArrays(existing, value)
                else -> value
            }
        }
        return JsonObject(out)
    }

    private fun mergeArrays(base: JsonArray, overlay: JsonArray): JsonArray {
        if (overlay.isEmpty()) return base
        if (base.isEmpty()) return overlay
        if (base[0]::class != overlay[0]::class || (base[0] as? JsonPrimitive)?.isString != (overlay[0] as? JsonPrimitive)?.isString) {
            return overlay
        }
        return JsonArray(base + overlay)
    }
}

/** Puts the request's EIDs where [placement] says, de-duplicating `user.eids` and `user.ext.eids`. */
internal fun placeEids(request: JsonObject, placement: org.prebid.mobile.EidsPlacement): JsonObject {
    val user = request.obj("user") ?: return request
    val userExt = user.obj("ext") ?: JsonObject(emptyMap())
    val eids = ArrayList<JsonElement>()
    val seen = HashSet<String>()
    user.arr("eids")?.forEach { eids += it; seen += it.toString() }
    userExt.arr("eids")?.forEach { if (seen.add(it.toString())) eids += it }
    if (eids.isEmpty()) return request

    val newUser = user.toMutableMap()
    val newExt = userExt.toMutableMap()
    val array = JsonArray(eids)
    when (placement) {
        org.prebid.mobile.EidsPlacement.OPEN_RTB_2_6 -> { newUser["eids"] = array; newExt.remove("eids") }
        org.prebid.mobile.EidsPlacement.OPEN_RTB_2_5 -> { newUser.remove("eids"); newExt["eids"] = array }
        org.prebid.mobile.EidsPlacement.COMPATIBLE -> { newUser["eids"] = array; newExt["eids"] = array }
    }
    if (newExt.isEmpty()) newUser.remove("ext") else newUser["ext"] = JsonObject(newExt)
    return JsonObject(request + ("user" to JsonObject(newUser)))
}
