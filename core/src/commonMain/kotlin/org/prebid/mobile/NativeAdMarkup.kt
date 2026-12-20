@file:OptIn(kotlin.experimental.ExperimentalObjCName::class)

package org.prebid.mobile

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import org.prebid.mobile.internal.PrebidJson
import org.prebid.mobile.internal.PrebidLog
import org.prebid.mobile.internal.arr
import org.prebid.mobile.internal.int
import org.prebid.mobile.internal.obj
import org.prebid.mobile.internal.plainMap
import org.prebid.mobile.internal.str
import kotlin.jvm.JvmStatic

/**
 * A native response as the bid sent it (OpenRTB Native 1.2, 5.1), field for field: iOS `NativeAdMarkup`. URLs keep
 * their price macros. [PrebidNativeAd] gives the same assets ready to show.
 */
@kotlin.native.ObjCName("NativeAdMarkup", exact = true)
public class NativeAdMarkup {
    /** `ver`. */
    public var version: String? = null
    public var assets: List<NativeAdMarkupAsset>? = null
    public var assetsurl: String? = null
    public var dcourl: String? = null
    public var link: NativeLink? = null
    public var imptrackers: List<String>? = null
    public var jstracker: String? = null
    public var eventtrackers: List<NativeEventTrackerResponse>? = null
    public var privacy: String? = null
    public var ext: Map<String, Any?>? = null

    public companion object {
        /** Reads a native response, wrapped in `{"native": …}` or not. Null if [json] is empty or not a JSON object. */
        @JvmStatic
        public fun fromJson(json: String?): NativeAdMarkup? {
            if (json.isNullOrEmpty()) return null
            return try {
                from(PrebidJson.parseToJsonElement(json).jsonObject)
            } catch (e: Exception) {
                PrebidLog.warn("NativeAdMarkup", "Can't read the native ad markup: ${e::class.simpleName}")
                null
            }
        }

        internal fun from(json: JsonObject): NativeAdMarkup {
            val native = json.obj("native") ?: json
            return NativeAdMarkup().apply {
                version = native.str("ver")
                assets = native.arr("assets")?.filterIsInstance<JsonObject>()?.map(NativeAdMarkupAsset::from)
                assetsurl = native.str("assetsurl")
                dcourl = native.str("dcourl")
                link = native.obj("link")?.let(NativeLink::from)
                imptrackers = native.arr("imptrackers")?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                jstracker = native.str("jstracker")
                eventtrackers = native.arr("eventtrackers")?.filterIsInstance<JsonObject>()?.map(::eventTracker)
                privacy = native.str("privacy")
                ext = native.plainMap("ext")
            }
        }

        internal fun eventTracker(json: JsonObject) = NativeEventTrackerResponse(
            event = json.int("event"),
            method = json.int("method"),
            url = json.str("url"),
            customdata = json.plainMap("customdata"),
            ext = json.plainMap("ext"),
        )
    }
}

/** One asset of a [NativeAdMarkup]: a title, an image, a data asset or a link (iOS `NativeAdMarkupAsset`). */
@kotlin.native.ObjCName("NativeAdMarkupAsset", exact = true)
public class NativeAdMarkupAsset internal constructor() {
    @kotlin.native.ObjCName("idNumber")
    public var id: Int? = null

    /** 1 if the request marked the asset as required. */
    @kotlin.native.ObjCName("requiredNumber")
    public var required: Int? = null
    public var title: NativeTitle? = null
    public var img: NativeImage? = null
    public var data: NativeData? = null
    public var link: NativeLink? = null
    public var ext: Map<String, Any?>? = null

    internal companion object {
        fun from(json: JsonObject) = NativeAdMarkupAsset().apply {
            id = json.int("id")
            required = json.int("required")
            title = json.obj("title")?.let { t ->
                NativeTitle(t.str("text").orEmpty()).apply { length = t.int("len"); ext = t.plainMap("ext") }
            }
            img = json.obj("img")?.let { i ->
                NativeImage(i.int("type") ?: 0, i.str("url").orEmpty())
                    .apply { width = i.int("w"); height = i.int("h"); ext = i.plainMap("ext") }
            }
            data = json.obj("data")?.let { d ->
                NativeData(d.int("type") ?: 0, d.str("value").orEmpty()).apply { length = d.int("len"); ext = d.plainMap("ext") }
            }
            link = json.obj("link")?.let(NativeLink::from)
            ext = json.plainMap("ext")
        }
    }
}

/** A native response's `link`, or an asset's (iOS `NativeLink`). */
@kotlin.native.ObjCName("NativeLink", exact = true)
public class NativeLink {
    public var url: String? = null
    public var clicktrackers: List<String>? = null
    public var fallback: String? = null
    public var ext: Map<String, Any?>? = null

    internal companion object {
        fun from(json: JsonObject) = NativeLink().apply {
            url = json.str("url")
            clicktrackers = json.arr("clicktrackers")?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            fallback = json.str("fallback")
            ext = json.plainMap("ext")
        }
    }
}
