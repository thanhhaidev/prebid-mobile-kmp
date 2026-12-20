@file:OptIn(kotlin.experimental.ExperimentalObjCName::class, kotlin.experimental.ExperimentalObjCRefinement::class)

package org.prebid.mobile

import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import org.prebid.mobile.internal.ClickRegistration
import org.prebid.mobile.internal.LocalCache
import org.prebid.mobile.internal.PrebidJson
import org.prebid.mobile.internal.PrebidLog
import org.prebid.mobile.internal.WeakRef
import org.prebid.mobile.internal.arr
import org.prebid.mobile.internal.fireAndForget
import org.prebid.mobile.internal.int
import org.prebid.mobile.internal.obj
import org.prebid.mobile.internal.plainMap
import org.prebid.mobile.internal.str
import kotlin.io.encoding.Base64
import kotlin.jvm.JvmStatic

/** One of the `eventtrackers` of a native response (iOS `NativeEventTrackerResponse`). */
@kotlin.native.ObjCName("NativeEventTrackerResponse", exact = true)
public class NativeEventTrackerResponse(
    public val event: Int?,
    public val method: Int?,
    public val url: String?,
    public val customdata: Map<String, Any?>?,
    public val ext: Map<String, Any?>?,
)

@kotlin.native.ObjCName("NativeTitle", exact = true)
public class NativeTitle(public val text: String) {
    /** The title's `len`, if the bid sent it. */
    @kotlin.native.ObjCName("lengthNumber")
    public var length: Int? = null
        internal set

    /** The asset's `ext`. */
    public var ext: Map<String, Any?>? = null
        internal set
}

/** [type]: 1 icon, 3 main image (OpenRTB Native image asset types). */
@kotlin.native.ObjCName("NativeImage", exact = true)
public class NativeImage(public val type: Int, public val url: String) {
    @kotlin.native.ObjCName("widthNumber")
    public var width: Int? = null
        internal set

    @kotlin.native.ObjCName("heightNumber")
    public var height: Int? = null
        internal set

    /** The asset's `ext`. */
    public var ext: Map<String, Any?>? = null
        internal set

    /** Android `getTypeNumber()`: [type]. */
    public val typeNumber: Int get() = type

    /** The kind of image, as Android `NativeImage.Type`. */
    public enum class Type {
        ICON, MAIN_IMAGE, CUSTOM;

        public companion object {
            @JvmStatic
            public fun getTypeFromNumber(typeNumber: Int): Type = when (typeNumber) {
                1 -> ICON
                3 -> MAIN_IMAGE
                else -> CUSTOM
            }

            @JvmStatic
            public fun getNumberFromType(type: Type): Int = when (type) {
                ICON -> 1
                MAIN_IMAGE -> 3
                CUSTOM -> 0
            }
        }
    }

    public companion object {
        public const val TYPE_ICON: Int = 1
        public const val TYPE_MAIN_IMAGE: Int = 3
    }
}

/** [type]: an OpenRTB Native data asset type, see [NativeDataAsset.DataType]. */
@kotlin.native.ObjCName("NativeData", exact = true)
public class NativeData(public val type: Int, public val value: String) {
    /** The data's `len`, if the bid sent it. */
    @kotlin.native.ObjCName("lengthNumber")
    public var length: Int? = null
        internal set

    /** The asset's `ext`. */
    public var ext: Map<String, Any?>? = null
        internal set

    /** Android `getTypeNumber()`: [type]. */
    public val typeNumber: Int get() = type

    /** The kind of data, as Android `NativeData.Type`. */
    public enum class Type {
        SPONSORED_BY, DESCRIPTION, CALL_TO_ACTION, RATING, CUSTOM;

        public companion object {
            @JvmStatic
            public fun getFromTypeNumber(typeNumber: Int): Type = when (typeNumber) {
                1 -> SPONSORED_BY
                2 -> DESCRIPTION
                3 -> RATING
                12 -> CALL_TO_ACTION
                else -> CUSTOM
            }

            @JvmStatic
            public fun getNumberFromType(type: Type): Int = when (type) {
                SPONSORED_BY -> 1
                DESCRIPTION -> 2
                RATING -> 3
                CALL_TO_ACTION -> 12
                CUSTOM -> 0
            }
        }
    }
}

public interface PrebidNativeAdEventListener {
    public fun onAdClicked()
    public fun onAdImpression()
    public fun onAdExpired()
}

/**
 * A winning native bid kept on the device, read back from its `hb_cache_id_local`, for apps that render
 * native ads themselves. Ported from Android `PrebidNativeAd` / iOS `NativeAd`.
 */
@kotlin.native.ObjCName("NativeAd", "PrebidNativeAd", exact = true)
public class PrebidNativeAd private constructor(
    titles: List<NativeTitle>,
    images: List<NativeImage>,
    dataList: List<NativeData>,
    public val clickUrl: String?,
    public val privacyUrl: String?,
    /** `ext.prebid.events.win` of the bid. */
    public val winEvent: String?,
    /** `ext.prebid.events.imp` of the bid. */
    public val impEvent: String?,
    /** The bid's win notice, sent with [winEvent] when the ad is created. */
    internal val nurl: String?,
    /** The bid's billing notice, sent with [impEvent] on the impression. */
    internal val burl: String?,
    internal val impressionTrackers: List<String>,
    internal val clickTrackers: List<String>,
) {
    private val titleList = titles.toMutableList()
    private val imageList = images.toMutableList()
    private val dataItems = dataList.toMutableList()

    public val titles: List<NativeTitle> get() = titleList
    public val images: List<NativeImage> get() = imageList
    public val dataList: List<NativeData> get() = dataItems

    /** Android `addTitle`: adds a title to [titles], after the response's own. */
    @kotlin.native.HiddenFromObjC public fun addTitle(title: NativeTitle) { titleList += title }

    /** Android `addImage`: adds an image to [images], after the response's own. */
    @kotlin.native.HiddenFromObjC public fun addImage(image: NativeImage) { imageList += image }

    /** Android `addData`: adds a data asset to [dataList], after the response's own. */
    @kotlin.native.HiddenFromObjC public fun addData(data: NativeData) { dataItems += data }

    /** The `eventtrackers` of the native response. */
    public var eventTrackers: List<NativeEventTrackerResponse>? = null
        internal set

    /** The native response as the bid sent it, every field (iOS `nativeAdMarkup`). */
    public var nativeAdMarkup: NativeAdMarkup? = null
        internal set

    // Swift: `String?`, nil when the ad has no such asset, as on iOS.
    @kotlin.native.ShouldRefineInSwift
    public val title: String get() = titles.firstOrNull()?.text.orEmpty()
    public val description: String get() = data(NativeDataAsset.DataType.DESCRIPTION)
    @kotlin.native.ShouldRefineInSwift
    public val callToAction: String get() = data(NativeDataAsset.DataType.CTA_TEXT)
    @kotlin.native.ShouldRefineInSwift
    public val sponsoredBy: String get() = data(NativeDataAsset.DataType.SPONSORED)
    @kotlin.native.ShouldRefineInSwift
    public val iconUrl: String get() = images.firstOrNull { it.type == NativeImage.TYPE_ICON }?.url.orEmpty()
    @kotlin.native.ShouldRefineInSwift
    public val imageUrl: String get() = images.firstOrNull { it.type == NativeImage.TYPE_MAIN_IMAGE }?.url.orEmpty()

    private fun data(type: NativeDataAsset.DataType) = dataList.firstOrNull { it.type == type.id }?.value.orEmpty()

    /** The cached bid ran out ([CacheManager]): it must not be shown any more. */
    public var isExpired: Boolean = false
        private set

    private var listener: PrebidNativeAdEventListener? = null
    private var impressionJob: Job? = null
    private var expiryJob: Job? = null
    private var impressionFired = false
    private val clickRegistrations = mutableListOf<ClickRegistration>()

    /**
     * Starts tracking [container]: impression trackers, `burl` and `impEvent` fire once at least half of it has been on
     * screen for a second, and a tap on [container] or any of [clickableViews] opens [clickUrl] and fires the
     * click trackers. Returns false if the ad expired or there is nothing to click. Call on the main thread.
     */
    public fun registerView(
        container: PlatformView,
        clickableViews: List<PlatformView>,
        listener: PrebidNativeAdEventListener?,
    ): Boolean = register(container, clickableViews, listener)

    /**
     * KMP addition, for an ad drawn without platform views of its own (Compose): the tracking of [registerView], with
     * the share of the ad on screen (0 to 1) read from [exposure] four times a second, on the main thread, instead of
     * measured on a view. Impression trackers fire once it has been at least half for a second. Taps don't reach the
     * SDK here: call [performClick] for them. Returns false if the ad expired. [unregisterView] stops it.
     */
    public fun registerExposure(exposure: () -> Double, listener: PrebidNativeAdEventListener?): Boolean {
        if (isExpired) return false
        track(listener, exposure)
        return true
    }

    /**
     * KMP addition: what a tap on a view given to [registerView] does. Opens [clickUrl] and fires the click trackers;
     * false, doing nothing, if the ad expired, has no click URL or the URL didn't open.
     */
    public fun performClick(): Boolean = !isExpired && handleClick()

    // Views as Any, so that common tests can pass fakes.
    internal fun register(container: Any, clickableViews: List<Any>, listener: PrebidNativeAdEventListener?): Boolean {
        if (isExpired || clickableViews.isEmpty()) return false
        val inspector = PrebidMobile.services?.views ?: return false
        val ref = WeakRef(container)
        // A container gone from memory ends the tracking.
        track(listener) { ref.get()?.let { inspector.exposure(it, focused = false) } }
        (listOf(container) + clickableViews).distinct().forEach { view ->
            clickRegistrations += inspector.onClick(view) { handleClick() }
        }
        return true
    }

    private fun track(listener: PrebidNativeAdEventListener?, exposure: () -> Double?) {
        this.listener = listener
        unregisterView()
        if (impressionFired) return
        impressionJob = PrebidMobile.scope.launch(PrebidMobile.callbackDispatcher) {
            var visibleFor = 0L
            while (isActive) {
                val shown = exposure() ?: break
                visibleFor = if (shown >= MIN_EXPOSURE) visibleFor + POLL_MILLIS else 0
                if (visibleFor >= VISIBLE_MILLIS) {
                    fireImpression()
                    break
                }
                delay(POLL_MILLIS)
            }
        }
    }

    /** Stops impression tracking and removes the tap handling [registerView] added. */
    public fun unregisterView() {
        impressionJob?.cancel()
        impressionJob = null
        clickRegistrations.forEach { it.remove() }
        clickRegistrations.clear()
    }

    internal fun fireImpression() {
        if (impressionFired) return
        impressionFired = true
        (impressionTrackers + listOfNotNull(burl, impEvent)).forEach(::fireAndForget)
        listener?.onAdImpression()
    }

    internal fun handleClick(): Boolean {
        val url = clickUrl?.takeIf { it.isNotEmpty() } ?: return false
        val opened = PrebidMobile.services?.views?.openUrl(url) == true
        if (opened) {
            listener?.onAdClicked()
            clickTrackers.forEach(::fireAndForget)
        }
        return opened
    }

    private fun watchExpiry(cacheId: String) {
        val timeLeft = LocalCache.timeLeft(cacheId) ?: return
        expiryJob = PrebidMobile.scope.launch(PrebidMobile.callbackDispatcher) {
            delay(timeLeft)
            isExpired = true
            unregisterView()
            listener?.onAdExpired()
        }
    }

    public companion object {
        private const val EVENT_IMPRESSION = 1
        private const val EVENT_VIEWABLE_MRC50 = 2
        private const val METHOD_IMAGE = 1
        private const val MIN_EXPOSURE = 0.5
        private const val POLL_MILLIS = 250L
        private const val VISIBLE_MILLIS = 1000L

        /**
         * Reads the native bid saved under [cacheId] (`hb_cache_id_local`), or null if it expired or isn't native.
         * The ad is about to be shown, so Prebid won: its win notice (`nurl`) and win event go out now, as iOS
         * `NativeAd.create` does, on both platforms. Android sends `nurl` when `fetchDemand` ends instead.
         */
        @JvmStatic
        public fun create(cacheId: String): PrebidNativeAd? {
            val content = LocalCache.get(cacheId) ?: return null
            val ad = try {
                parse(PrebidJson.parseToJsonElement(content).jsonObject)
            } catch (e: Exception) {
                PrebidLog.warn(TAG, "Can't read the native bid: ${e::class.simpleName}")
                null
            } ?: return null
            ad.watchExpiry(cacheId)
            listOfNotNull(ad.nurl, ad.winEvent).forEach(::fireAndForget)
            return ad
        }

        private const val TAG = "PrebidNativeAd"

        internal fun parse(bid: JsonObject): PrebidNativeAd? {
            val admJson = bid.str("adm") ?: return null
            val adm = PrebidJson.parseToJsonElement(admJson).jsonObject
            val native = adm.obj("native") ?: adm
            val assets = native.arr("assets") ?: return null
            val price = (bid["price"] as? JsonPrimitive)?.contentOrNull
            val resolve = { url: String -> resolvePriceMacros(url, price) }

            val titles = mutableListOf<NativeTitle>()
            val images = mutableListOf<NativeImage>()
            val data = mutableListOf<NativeData>()
            for (asset in assets.filterIsInstance<JsonObject>()) {
                asset.obj("title")?.let { t ->
                    t.str("text")?.takeIf { it.isNotEmpty() }?.let {
                        titles += NativeTitle(it).apply { length = t.int("len"); ext = t.plainMap("ext") }
                    }
                }
                asset.obj("data")?.let { d ->
                    d.str("value")?.let {
                        data += NativeData(d.int("type") ?: 0, it).apply { length = d.int("len"); ext = d.plainMap("ext") }
                    }
                }
                asset.obj("img")?.let { i ->
                    i.str("url")?.let {
                        images += NativeImage(i.int("type") ?: 0, it).apply { width = i.int("w"); height = i.int("h"); ext = i.plainMap("ext") }
                    }
                }
            }
            val link = native.obj("link")
            val events = bid.obj("ext")?.obj("prebid")?.obj("events")
            return PrebidNativeAd(
                titles = titles,
                images = images,
                dataList = data,
                clickUrl = link?.str("url")?.let(resolve),
                privacyUrl = native.str("privacy"),
                winEvent = events?.str("win"),
                impEvent = events?.str("imp"),
                nurl = bid.str("nurl")?.takeIf { it.isNotEmpty() }?.let(resolve),
                burl = bid.str("burl")?.takeIf { it.isNotEmpty() }?.let(resolve),
                impressionTrackers = impressionTrackers(native, resolve),
                clickTrackers = link?.arr("clicktrackers").strings().map(resolve),
            ).apply {
                eventTrackers = native.arr("eventtrackers")?.filterIsInstance<JsonObject>()?.map(NativeAdMarkup::eventTracker)
                nativeAdMarkup = NativeAdMarkup.from(native)
            }
        }

        /**
         * `eventtrackers` with an image pixel for impression / viewable impression, then legacy `imptrackers`,
         * without duplicates once the price macros are resolved.
         */
        private fun impressionTrackers(native: JsonObject, resolve: (String) -> String): List<String> {
            val urls = LinkedHashSet<String>()
            native.arr("eventtrackers")?.filterIsInstance<JsonObject>()?.forEach { tracker ->
                val url = tracker.str("url").orEmpty()
                val event = tracker.int("event") ?: EVENT_IMPRESSION
                val method = tracker.int("method") ?: METHOD_IMAGE
                if (url.isNotEmpty() && method == METHOD_IMAGE && (event == EVENT_IMPRESSION || event == EVENT_VIEWABLE_MRC50)) {
                    urls += resolve(url)
                }
            }
            urls += native.arr("imptrackers").strings().map(resolve)
            return urls.toList()
        }

        private fun JsonArray?.strings(): List<String> =
            this.orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotEmpty) }

        internal fun resolvePriceMacros(url: String, price: String?): String {
            if (price == null) return url
            return url
                .replace("\${AUCTION_PRICE:B64}", Base64.encode(price.encodeToByteArray()))
                .replace("\${AUCTION_PRICE}", price)
                .replace("{AUCTION_PRICE}", price)
        }
    }
}
