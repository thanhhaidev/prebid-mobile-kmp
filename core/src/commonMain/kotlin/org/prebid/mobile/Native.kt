@file:OptIn(kotlin.experimental.ExperimentalObjCName::class, kotlin.experimental.ExperimentalObjCRefinement::class)

package org.prebid.mobile

import kotlin.jvm.JvmOverloads
import kotlinx.serialization.json.JsonObject
import org.prebid.mobile.internal.json
import org.prebid.mobile.internal.toJsonElement
import kotlin.jvm.JvmName

/** OpenRTB Native 1.2 request assets. */
@kotlin.native.ObjCName("NativeAsset", exact = true)
public sealed class NativeAsset(required: Boolean) {
    /**
     * Whether the bid must fill this asset. Named as Kotlin reads the Android SDK (`asset.isRequired = true`); Java:
     * `isRequired()` / `setRequired()`; iOS: `required`.
     */
    @kotlin.native.ObjCName("required")
    public var isRequired: Boolean = required

    public var ext: Map<String, Any?>? = null

    /** Android `getAssetExt` / `setAssetExt`: the asset's `ext`, [ext]. */
    public var assetExt: Map<String, Any?>?
        get() = ext
        set(value) { ext = value }

    /** The kind of asset (Android `NativeAsset.getType()`). */
    @kotlin.native.ObjCName("requestAssetType")
    public abstract val type: REQUEST_ASSET

    @Suppress("ClassName")
    public enum class REQUEST_ASSET { TITLE, IMAGE, DATA }

    internal abstract fun body(): Pair<String, JsonObject>

    /**
     * Android `getJsonObject(idCount)`: the asset as the request sends it, with `id` [idCount] when
     * [PrebidMobile.shouldAssignNativeAssetID] is on.
     */
    @kotlin.native.HiddenFromObjC
    public fun getJsonObject(idCount: Int): PlatformJsonObject =
        platformJsonObject(toJson(if (PrebidMobile.shouldAssignNativeAssetID) idCount else null))

    internal fun toJson(id: Int?): JsonObject = json {
        this["id"] = id
        this["required"] = if (isRequired) 1 else 0
        this["ext"] = ext
        val (key, value) = body()
        this[key] = value
    }
}

@kotlin.native.ObjCName("NativeAssetTitle", "NativeTitleAsset", exact = true)
public class NativeTitleAsset @JvmOverloads constructor(public var length: Int, required: Boolean = true) : NativeAsset(required) {
    /** Android `new NativeTitleAsset()`: not required, length set later with [length]. */
    public constructor() : this(0, required = false)

    public var titleExt: Map<String, Any?>? = null

    /** Android `getLen()`: [length]. */
    public val len: Int get() = length

    override val type: REQUEST_ASSET get() = REQUEST_ASSET.TITLE

    override fun body(): Pair<String, JsonObject> = "title" to json {
        this["len"] = length
        this["ext"] = titleExt
    }
}

@kotlin.native.ObjCName("NativeAssetImage", "NativeImageAsset", exact = true)
public class NativeImageAsset @JvmOverloads constructor(
    public var minWidth: Int,
    public var minHeight: Int,
    required: Boolean = true,
) : NativeAsset(required) {
    /** Android `NativeImageAsset(w, h, minWidth, minHeight)`: exact and minimum sizes. */
    public constructor(width: Int, height: Int, minWidth: Int, minHeight: Int) : this(minWidth, minHeight) {
        this.width = width
        this.height = height
    }

    override val type: REQUEST_ASSET get() = REQUEST_ASSET.IMAGE

    // region prebid-mobile-android names
    public var w: Int
        get() = width
        set(value) { width = value }
    public var h: Int
        get() = height
        set(value) { height = value }
    public var wMin: Int
        get() = minWidth
        set(value) { minWidth = value }
    public var hMin: Int
        get() = minHeight
        set(value) { minHeight = value }
    // endregion

    @kotlin.native.ObjCName("ImageAsset", "NativeImageAssetImageType", exact = true)
    public enum class ImageType(public val id: Int) { ICON(1), MAIN(3), CUSTOM(500) }

    public var imageType: ImageType? = null
    public var width: Int = 0
    public var height: Int = 0
    public var mimes: List<String> = emptyList()

    public fun addMime(mime: String) {
        mimes = mimes + mime
    }
    public var imageExt: Map<String, Any?>? = null

    override fun body(): Pair<String, JsonObject> = "img" to json {
        this["type"] = imageType?.id
        if (width > 0) this["w"] = width
        this["wmin"] = minWidth
        if (height > 0) this["h"] = height
        this["hmin"] = minHeight
        this["ext"] = imageExt
        if (mimes.isNotEmpty()) this["mimes"] = mimes
    }
}

@kotlin.native.ObjCName("NativeAssetData", "NativeDataAsset", exact = true)
public class NativeDataAsset @JvmOverloads constructor(public var dataType: DataType, required: Boolean = true) : NativeAsset(required) {
    /** Android `new NativeDataAsset()`: not required, type set later with [dataType]. */
    public constructor() : this(DataType.CUSTOM, required = false)

    public enum class DataType(public val id: Int) {
        SPONSORED(1), DESCRIPTION(2), RATING(3), LIKES(4), DOWNLOADS(5), PRICE(6), SALE_PRICE(7),
        PHONE(8), ADDRESS(9), DESCRIPTION2(10), DISPLAY_URL(11), CTA_TEXT(12), CUSTOM(500);

        /** prebid-mobile-android's spellings. */
        public companion object {
            @kotlin.native.HiddenFromObjC @kotlin.jvm.JvmField public val DESC: DataType = DESCRIPTION
            @kotlin.native.HiddenFromObjC @kotlin.jvm.JvmField public val DESC2: DataType = DESCRIPTION2
            @kotlin.native.HiddenFromObjC @kotlin.jvm.JvmField public val DESPLAYURL: DataType = DISPLAY_URL
            @kotlin.native.HiddenFromObjC @kotlin.jvm.JvmField public val SALEPRICE: DataType = SALE_PRICE
            @kotlin.native.HiddenFromObjC @kotlin.jvm.JvmField public val CTATEXT: DataType = CTA_TEXT
        }
    }

    public var length: Int? = null
    public var dataExt: Map<String, Any?>? = null

    /** Android `setLen` / `getLen`: [length]. */
    public var len: Int?
        get() = length
        set(value) { length = value }

    override val type: REQUEST_ASSET get() = REQUEST_ASSET.DATA

    override fun body(): Pair<String, JsonObject> = "data" to json {
        this["type"] = dataType.id
        this["len"] = length
        this["ext"] = dataExt
    }
}

@kotlin.native.ObjCName("NativeEventTracker", exact = true)
public class NativeEventTracker(public val event: EventType, public val methods: List<TrackingMethod>) {
    @kotlin.native.ObjCName("EventType", "NativeEventTrackerEventType", exact = true)
    public enum class EventType(public val id: Int) {
        IMPRESSION(1), VIEWABLE_MRC50(2), VIEWABLE_MRC100(3), VIEWABLE_VIDEO50(4), CUSTOM(500)
    }

    @kotlin.native.ObjCName("EventTracking", "NativeEventTrackerTrackingMethod", exact = true)
    public enum class TrackingMethod(public val id: Int) { IMAGE(1), JS(2), CUSTOM(500) }

    public var ext: Map<String, Any?>? = null

    /** Android `getExtObject()`: [ext] as JSON; null without it. */
    @kotlin.native.HiddenFromObjC
    public fun getExtObject(): PlatformJsonObject? = ext?.let { platformJsonObject(it.toJsonElement() as JsonObject) }
}

@kotlin.native.ObjCName("NativeParameters", exact = true)
public class NativeParameters() {
    /** Android `new NativeParameters(assets)`. */
    public constructor(assets: List<NativeAsset>) : this() {
        assets.forEach(::addAsset)
    }

    @kotlin.native.ObjCName("ContextType", "NativeParametersContextType", exact = true)
    public enum class ContextType(public val id: Int) { CONTENT_CENTRIC(1), SOCIAL_CENTRIC(2), PRODUCT(3), CUSTOM(500) }

    @kotlin.native.ObjCName("ContextSubType", "NativeParametersContextSubtype", exact = true)
    public enum class ContextSubtype(public val id: Int) {
        GENERAL(10), ARTICLE(11), VIDEO(12), AUDIO(13), IMAGE(14), USER_GENERATED(15), GENERAL_SOCIAL(20),
        EMAIL(21), CHAT_IM(22), SELLING(30), APPLICATION_STORE(31), PRODUCT_REVIEW_SITES(32), CUSTOM(500);

        /** prebid-mobile-android's spelling of [ARTICLE]. */
        public companion object {
            @kotlin.native.HiddenFromObjC @kotlin.jvm.JvmField public val ARTICAL: ContextSubtype = ARTICLE
        }
    }

    @kotlin.native.ObjCName("PlacementType", "NativeParametersPlacementType", exact = true)
    public enum class PlacementType(public val id: Int) {
        CONTENT_FEED(1), CONTENT_ATOMIC_UNIT(2), OUTSIDE_CORE_CONTENT(3), RECOMMENDATION_WIDGET(4), CUSTOM(500)
    }

    public var contextType: ContextType? = null
    public var contextSubtype: ContextSubtype? = null
    public var placementType: PlacementType? = null
    public var placementCount: Int? = null
    /** `seq`: 0 unless set, as both native SDKs send it. */
    public var seq: Int? = 0
    public var aUrlSupport: Boolean = false
    public var dUrlSupport: Boolean = false
    public var privacy: Boolean = false
    public var ext: Map<String, Any?>? = null

    private val assetList = ArrayList<NativeAsset>()
    private val trackerList = ArrayList<NativeEventTracker>()

    /** Swift: `[NativeAsset]?`, as on iOS. */
    @kotlin.native.ShouldRefineInSwift
    public var assets: List<NativeAsset>
        get() = assetList.toList()
        set(value) {
            assetList.clear()
            assetList += value
        }

    /** Swift: also `eventtrackers: [NativeEventTracker]?`, as on iOS. */
    public var eventTrackers: List<NativeEventTracker>
        get() = trackerList.toList()
        set(value) {
            trackerList.clear()
            trackerList += value
        }

    public fun addAsset(asset: NativeAsset) {
        assetList += asset
    }

    public fun addEventTracker(tracker: NativeEventTracker) {
        trackerList += tracker
    }

    /** The `imp.native` object: [toRequestJson] as a string in `request`, and `ver`. */
    internal fun toImpNativeJson(assignAssetIds: Boolean): JsonObject = json {
        this["request"] = toRequestJson(assignAssetIds).toString()
        this["ver"] = PrebidMobile.NATIVE_VERSION
    }

    /** The `imp.native.request` object, before it is serialized to a string. */
    internal fun toRequestJson(assignAssetIds: Boolean): JsonObject = json {
        this["ver"] = PrebidMobile.NATIVE_VERSION
        this["context"] = contextType?.id
        this["contextsubtype"] = contextSubtype?.id
        this["plcmttype"] = placementType?.id
        this["plcmtcnt"] = placementCount
        this["seq"] = seq
        if (aUrlSupport) this["aurlsupport"] = 1
        if (dUrlSupport) this["durlsupport"] = 1
        this["assets"] = assetList.mapIndexed { i, asset -> asset.toJson(if (assignAssetIds) i + 1 else null) }
        if (trackerList.isNotEmpty()) {
            this["eventtrackers"] = trackerList.map { t ->
                json {
                    this["event"] = t.event.id
                    this["methods"] = t.methods.map { it.id }
                    this["ext"] = t.ext
                }
            }
        }
        if (privacy) this["privacy"] = 1
        this["ext"] = ext
    }
}

/** The result of `AdViewUtils.findNative`: exactly one method is called. */
public interface PrebidNativeAdListener {
    public fun onPrebidNativeLoaded(ad: PrebidNativeAd)
    public fun onPrebidNativeNotFound()
    public fun onPrebidNativeNotValid()
}
