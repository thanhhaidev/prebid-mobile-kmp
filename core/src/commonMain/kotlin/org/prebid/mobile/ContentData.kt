@file:OptIn(kotlin.experimental.ExperimentalObjCRefinement::class)

package org.prebid.mobile

import kotlinx.serialization.json.JsonObject
import org.prebid.mobile.internal.PrebidJson
import org.prebid.mobile.internal.toJsonElement

/**
 * OpenRTB `app.content`: what the user is looking at when the ad shows (Android `ContentObject`). Set it as
 * [TargetingParams.appContent]. Every field is optional.
 */
public class ContentObject {
    public var id: String? = null
    public var episode: Int? = null
    public var title: String? = null
    public var series: String? = null
    public var season: String? = null
    public var artist: String? = null
    public var genre: String? = null
    public var album: String? = null
    public var isrc: String? = null
    public var url: String? = null
    public var categories: MutableList<String> = ArrayList()
    public var productionQuality: Int? = null
    public var context: Int? = null
    public var contentRating: String? = null
    public var userRating: String? = null
    public var qaMediaRating: Int? = null
    public var keywords: String? = null
    public var liveStream: Int? = null
    public var sourceRelationship: Int? = null
    public var length: Int? = null
    public var language: String? = null
    public var embeddable: Int? = null
    public var dataList: MutableList<DataObject> = ArrayList()
    public var producer: ProducerObject? = null

    public fun addCategory(category: String) { categories.add(category) }
    public fun addData(dataObject: DataObject) { dataList.add(dataObject) }
    public fun clearDataList() { dataList.clear() }

    /** This object as OpenRTB JSON. */
    public fun toJsonString(): String = PrebidJson.encodeToString(toMap().toJsonElement())

    internal fun toMap(): Map<String, Any?> = linkedMapOf(
        "id" to id, "episode" to episode, "title" to title, "series" to series, "season" to season, "artist" to artist,
        "genre" to genre, "album" to album, "isrc" to isrc, "url" to url, "prodq" to productionQuality,
        "context" to context, "contentrating" to contentRating, "userrating" to userRating,
        "qagmediarating" to qaMediaRating, "keywords" to keywords, "livestream" to liveStream,
        "sourcerelationship" to sourceRelationship, "len" to length, "language" to language, "embeddable" to embeddable,
        "producer" to producer?.toMap()?.takeIf { it.isNotEmpty() },
        "cat" to categories.toList().takeIf { it.isNotEmpty() },
        "data" to dataList.map { it.toMap() }.takeIf { it.isNotEmpty() },
    ).filterValues { it != null }

    /** Android `getJsonObject()`: this object as the request sends it. */
    @kotlin.native.HiddenFromObjC
    public fun getJsonObject(): PlatformJsonObject = platformJsonObject(toMap().toJsonElement() as JsonObject)

    override fun equals(other: Any?): Boolean = other is ContentObject && other.toMap() == toMap()
    override fun hashCode(): Int = toMap().hashCode()

    /** OpenRTB `content.producer`. */
    public class ProducerObject {
        public var id: String? = null
        public var name: String? = null
        public var categories: MutableList<String> = ArrayList()
        public var domain: String? = null

        public fun addCategory(category: String) { categories.add(category) }

        internal fun toMap(): Map<String, Any?> = linkedMapOf(
            "id" to id, "name" to name, "domain" to domain, "cat" to categories.toList().takeIf { it.isNotEmpty() },
        ).filterValues { it != null }

        /** Android `getJsonObject()`: this object as the request sends it. */
        @kotlin.native.HiddenFromObjC
        public fun getJsonObject(): PlatformJsonObject = platformJsonObject(toMap().toJsonElement() as JsonObject)

        override fun equals(other: Any?): Boolean = other is ProducerObject && other.toMap() == toMap()
        override fun hashCode(): Int = toMap().hashCode()
    }
}

/**
 * OpenRTB `data`: segments a data provider put the user or the content in (Android `DataObject`). Add it with
 * [TargetingParams.addUserData] (`user.data`) or [ContentObject.addData] (`app.content.data`).
 */
public class DataObject {
    public var id: String? = null
    public var name: String? = null
    public var segments: MutableList<SegmentObject> = ArrayList()

    /** `data.ext`, as JSON-compatible values. */
    public var ext: Map<String, Any?>? = null

    public fun addSegment(segmentObject: SegmentObject) { segments.add(segmentObject) }

    public fun toJsonString(): String = PrebidJson.encodeToString(toMap().toJsonElement())

    internal fun toMap(): Map<String, Any?> = linkedMapOf(
        "id" to id, "name" to name,
        "segment" to segments.map { it.toMap() }.takeIf { it.isNotEmpty() },
        "ext" to ext?.takeIf { it.isNotEmpty() },
    ).filterValues { it != null }

    /** Android `getJsonObject()`: this object as the request sends it. */
    @kotlin.native.HiddenFromObjC
    public fun getJsonObject(): PlatformJsonObject = platformJsonObject(toMap().toJsonElement() as JsonObject)

    override fun equals(other: Any?): Boolean = other is DataObject && other.toMap() == toMap()
    override fun hashCode(): Int = toMap().hashCode()

    /** OpenRTB `data.segment`. */
    public class SegmentObject {
        public var id: String? = null
        public var name: String? = null
        public var value: String? = null

        internal fun toMap(): Map<String, Any?> = linkedMapOf("id" to id, "name" to name, "value" to value).filterValues { it != null }

        /** Android `getJsonObject()`: this object as the request sends it. */
        @kotlin.native.HiddenFromObjC
        public fun getJsonObject(): PlatformJsonObject = platformJsonObject(toMap().toJsonElement() as JsonObject)

        override fun equals(other: Any?): Boolean = other is SegmentObject && other.toMap() == toMap()
        override fun hashCode(): Int = toMap().hashCode()
    }
}
