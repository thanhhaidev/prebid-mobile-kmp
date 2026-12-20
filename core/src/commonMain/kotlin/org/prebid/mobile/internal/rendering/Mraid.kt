package org.prebid.mobile.internal.rendering

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import org.prebid.mobile.internal.PrebidJson
import org.prebid.mobile.internal.Box
import org.prebid.mobile.internal.PrebidLog
import org.prebid.mobile.internal.ViewExposure
import org.prebid.mobile.internal.isWebUrl
import org.prebid.mobile.internal.platformIsIos
import org.prebid.mobile.internal.int
import org.prebid.mobile.internal.obj
import org.prebid.mobile.internal.str

internal enum class MraidPlacement(val js: String) { INLINE("inline"), INTERSTITIAL("interstitial") }

internal enum class MraidState(val js: String) { LOADING("loading"), DEFAULT("default"), EXPANDED("expanded"), RESIZED("resized"), HIDDEN("hidden") }

/** A rectangle in dp / points, window coordinates. */
internal data class MraidRect(val x: Int, val y: Int, val width: Int, val height: Int) {
    fun json() = "{x:$x,y:$y,width:$width,height:$height}"
    fun sizeJson() = "{width:$width,height:$height}"
}

internal data class MraidMetrics(val screen: MraidRect, val maxSize: MraidRect, val defaultPosition: MraidRect, val currentPosition: MraidRect)

internal enum class ClosePosition(val js: String) {
    TOP_LEFT("top-left"), TOP_RIGHT("top-right"), CENTER("center"), BOTTOM_LEFT("bottom-left"),
    BOTTOM_RIGHT("bottom-right"), TOP_CENTER("top-center"), BOTTOM_CENTER("bottom-center");

    companion object {
        fun from(js: String?) = entries.firstOrNull { it.js == js } ?: TOP_RIGHT
    }
}

/** The orientation a full-screen ad keeps: [PORTRAIT], [LANDSCAPE], or the one it is in ([CURRENT]). */
internal enum class OrientationLock { PORTRAIT, LANDSCAPE, CURRENT }

/** MRAID `setOrientationProperties`: how an expanded ad or an interstitial may turn. */
internal data class MraidOrientation(val allowOrientationChange: Boolean = true, val forceOrientation: String = "none") {
    /** As Android: [forceOrientation] when set, else the current orientation when it may not change; null: free. */
    fun lock(): OrientationLock? = when (forceOrientation) {
        "portrait" -> OrientationLock.PORTRAIT
        "landscape" -> OrientationLock.LANDSCAPE
        else -> if (allowOrientationChange) null else OrientationLock.CURRENT
    }

    companion object {
        fun parse(args: JsonObject) = MraidOrientation(
            allowOrientationChange = (args["allowOrientationChange"] as? JsonPrimitive)?.booleanOrNull != false,
            forceOrientation = args.str("forceOrientation")?.takeIf { it == "portrait" || it == "landscape" } ?: "none",
        )
    }
}

internal data class ResizeRequest(
    val width: Int,
    val height: Int,
    val offsetX: Int,
    val offsetY: Int,
    val closePosition: ClosePosition,
    val allowOffscreen: Boolean,
)

/** What the MRAID state machine needs from the platform's creative view. */
internal interface MraidHost {
    fun evaluate(script: String)
    fun metrics(): MraidMetrics

    /** Opens a click-through URL; the session reports the click. */
    fun open(url: String)

    /** MRAID `playVideo`: [url] in the SDK's full-screen player, over the ad; the session reports the click. */
    fun playVideo(url: String): Boolean

    /**
     * MRAID `storePicture`: asks the user, then saves the picture at [url] to the device's photos. [onFailed], with
     * why, once it fails after being asked. False when it can't ask now.
     */
    fun storePicture(url: String, onFailed: (String) -> Unit): Boolean = false

    /** MRAID `createCalendarEvent`: the platform's screen to add [event] to a calendar. False when it can't show it. */
    fun createCalendarEvent(event: MraidCalendarEvent): Boolean = false

    /**
     * Keeps the full-screen ad (expanded, or the interstitial) in [lock]'s orientation; null lets it turn again. The
     * lock goes when the ad collapses or closes.
     */
    fun lockOrientation(lock: OrientationLock?) {}

    /**
     * Expand to full screen, with the SDK's close button: the ad itself, or [url] in a second web view (two-part
     * expand). False if it can't be done now.
     */
    fun expand(url: String?): Boolean

    /** Moves the web view to [frame] (window coordinates), with a close region at [closePosition]. */
    fun resize(frame: MraidRect, closePosition: ClosePosition): Boolean

    /** Back to the default position, from expanded or resized. */
    fun collapse()

    /** Closes the ad: dismisses an interstitial, hides an inline ad. */
    fun closeAd()

    /**
     * MRAID 3 `unload` of an inline ad: removed without a close event, as the native SDKs; [loaded] false when the
     * page called it before it loaded, which fails the ad.
     */
    fun unloadAd(loaded: Boolean)

    /** The device's MRAID 3 environment, published when the page loads. */
    fun device(): MraidDevice
}

/**
 * What MRAID `supports` answers on this platform ([supports]), whether the app keeps one orientation, and the
 * device location for `getLocation`: null without permission, or when the app doesn't share it.
 */
internal data class MraidDevice(
    val supports: Map<String, Boolean>,
    val orientationLocked: Boolean,
    val location: MraidLocation?,
)

/** `getLocation`: [fixEpochSeconds] is when the fix was taken; [accuracy] in meters, -1 when unknown. */
internal data class MraidLocation(val latitude: Double, val longitude: Double, val accuracy: Double, val fixEpochSeconds: Long)

/**
 * The native side of MRAID 3.0: state machine, command handling and the environment events (exposure, volume),
 * shared by Android and iOS. Every call is made on the main thread.
 */
internal class MraidController(
    private val placement: MraidPlacement,
    private val host: MraidHost,
    /** The state once the page loaded: expanded for the page of a two-part expand. */
    private val startState: MraidState = MraidState.DEFAULT,
) {
    var state: MraidState = MraidState.LOADING
        private set
    private var viewable: Boolean? = null
    private var exposure: ViewExposure? = null
    private var volume: Double? = null
    private var volumeSent = false

    /** The page is loaded: publishes the environment and fires `ready`. */
    fun onPageLoaded() {
        val m = host.metrics()
        val device = host.device()
        val supports = device.supports.entries.joinToString(",", "{", "}") { (k, v) -> "$k:$v" }
        val location = device.location?.let {
            // type 1: GPS / location services, as the native SDKs.
            "{lat:${it.latitude},lon:${it.longitude},type:1,accuracy:${it.accuracy},lastfix:${it.fixEpochSeconds},ipservice:''}"
        } ?: "null"
        host.evaluate(
            "window.__prebidMraid&&(function(b){" +
                "b.setPlacementType('${placement.js}');" +
                "b.setSupports($supports);" +
                "b.setLocation($location);" +
                "b.setScreenSize(${m.screen.sizeJson()});b.setMaxSize(${m.maxSize.sizeJson()});" +
                "b.setDefaultPosition(${m.defaultPosition.json()});b.setCurrentPosition(${m.currentPosition.json()},false);" +
                "b.setAppOrientation(${appOrientation(m, device.orientationLocked)});" +
                "b.setState('${startState.js}');b.ready();})(window.__prebidMraid);",
        )
        state = startState
        orientationLocked = device.orientationLocked
        // Properties the page set while it loaded: an interstitial, or the page of a two-part expand, is full screen now.
        if (fullScreen) orientation.lock()?.let(host::lockOrientation)
    }

    private var orientation = MraidOrientation()

    /** Where MRAID orientation properties apply: an expanded ad and an interstitial. */
    private val fullScreen: Boolean
        get() = state == MraidState.EXPANDED || (placement == MraidPlacement.INTERSTITIAL && state == MraidState.DEFAULT)

    private var orientationLocked = false

    private fun appOrientation(m: MraidMetrics, locked: Boolean): String {
        val orientation = if (m.screen.width > m.screen.height) "landscape" else "portrait"
        return "{orientation:'$orientation',locked:$locked}"
    }

    /** MRAID 3 `exposureChange`: sent when the share on screen or the visible or hidden parts change. */
    fun onExposureChanged(newExposure: ViewExposure) {
        if (state == MraidState.LOADING || newExposure == exposure) return
        exposure = newExposure
        val percentage = round1(newExposure.fraction * 100)
        val visible = newExposure.visible?.js() ?: "null"
        // As iOS: null when nothing hides the ad.
        val occlusions = newExposure.occlusions.takeIf { it.isNotEmpty() }?.joinToString(",", "[", "]") { it.js() } ?: "null"
        host.evaluate(
            "window.__prebidMraid&&window.__prebidMraid.setExposure(" +
                "{exposedPercentage:$percentage,visibleRectangle:$visible,occlusionRectangles:$occlusions});",
        )
    }

    /** MRAID 3 `audioVolumeChange`: the device's media volume in percent, or null when unknown. */
    fun onVolumeChanged(percentage: Double?) {
        if (state == MraidState.LOADING || (volumeSent && percentage == volume)) return
        volumeSent = true
        volume = percentage
        host.evaluate("window.__prebidMraid&&window.__prebidMraid.setVolume(${percentage?.let(::round1) ?: "null"});")
    }

    private fun Box.js() = "{x:${round1(left)},y:${round1(top)},width:${round1(right - left)},height:${round1(bottom - top)}}"

    private fun round1(value: Double): Double = kotlin.math.round(value * 10) / 10

    fun onViewableChanged(isViewable: Boolean) {
        if (viewable == isViewable || state == MraidState.LOADING) return
        viewable = isViewable
        host.evaluate("window.__prebidMraid&&window.__prebidMraid.setViewable($isViewable);")
    }

    /** A message from mraid.js. */
    fun onMessage(message: String) {
        val json = runCatching { PrebidJson.parseToJsonElement(message).jsonObject }.getOrNull() ?: return
        val command = json.str("command") ?: return
        val args = json.obj("args") ?: JsonObject(emptyMap())
        PrebidLog.debug("MRAID", "Command $command")
        when (command) {
            "open" -> args.str("url")?.takeIf { it.isNotEmpty() }?.let(host::open)
            "close" -> close()
            "expand" -> expand(args)
            "resize" -> resize(args)
            "playVideo" -> playVideo(args)
            "storePicture" -> storePicture(args)
            "createCalendarEvent" -> createCalendarEvent(args)
            "unload" -> unload()
            "setOrientationProperties" -> setOrientationProperties(args)
            else -> error("Unknown command $command", command)
        }
    }

    private fun expand(args: JsonObject) {
        if (placement == MraidPlacement.INTERSTITIAL || (state != MraidState.DEFAULT && state != MraidState.RESIZED)) {
            return error("Can not expand in state ${state.js}", "expand")
        }
        val url = args.str("url")?.trim()?.takeIf { it.isNotEmpty() }
        if (url != null && !isWebUrl(url)) return error("Can not expand to $url", "expand")
        if (!host.expand(url)) return error("Can not expand now", "expand")
        setState(MraidState.EXPANDED)
        orientation.lock()?.let(host::lockOrientation)
    }

    /** As Android: kept until the ad is full screen, then applied, and again on each change while it is. */
    private fun setOrientationProperties(args: JsonObject) {
        orientation = MraidOrientation.parse(args)
        if (fullScreen) host.lockOrientation(orientation.lock())
    }

    /** The video plays over the ad, whose state doesn't change. */
    private fun playVideo(args: JsonObject) {
        if (state == MraidState.LOADING || state == MraidState.HIDDEN) return error("Can not play a video in state ${state.js}", "playVideo")
        val url = args.str("url")?.trim()?.takeIf { it.isNotEmpty() } ?: return error("No video URL", "playVideo")
        if (!isWebUrl(url)) return error("Can not play $url", "playVideo")
        if (!host.playVideo(url)) error("Can not play a video now", "playVideo")
    }

    /** As Android: the user is asked, then the picture saved; only when `supports('storePicture')`. */
    private fun storePicture(args: JsonObject) {
        if (state == MraidState.LOADING || state == MraidState.HIDDEN) return error("Can not store a picture in state ${state.js}", "storePicture")
        if (host.device().supports["storePicture"] != true) return error("storePicture is not supported", "storePicture")
        val url = args.str("url")?.trim()?.takeIf { it.isNotEmpty() } ?: return error("No picture URL", "storePicture")
        if (!isWebUrl(url)) return error("Can not store $url", "storePicture")
        if (!host.storePicture(url) { error(it, "storePicture") }) error("Can not store a picture now", "storePicture")
    }

    /** As Android: the platform's screen to add the event, which the user saves; only when `supports('calendar')`. */
    private fun createCalendarEvent(args: JsonObject) {
        val action = "createCalendarEvent"
        if (state == MraidState.LOADING || state == MraidState.HIDDEN) return error("Can not create a calendar event in state ${state.js}", action)
        if (host.device().supports["calendar"] != true) return error("createCalendarEvent is not supported", action)
        val event = args.obj("event")?.let(MraidCalendarEvent::parse) ?: return error("No calendar event", action)
        if (!host.createCalendarEvent(event)) error("Can not create a calendar event now", action)
    }

    private fun resize(args: JsonObject) {
        if (placement == MraidPlacement.INTERSTITIAL || (state != MraidState.DEFAULT && state != MraidState.RESIZED)) {
            return error(resizeStateError(state), "resize")
        }
        val request = ResizeRequest(
            width = args.int("width") ?: return error("Missing width", "resize"),
            height = args.int("height") ?: return error("Missing height", "resize"),
            offsetX = args.int("offsetX") ?: 0,
            offsetY = args.int("offsetY") ?: 0,
            closePosition = ClosePosition.from(args.str("customClosePosition")),
            allowOffscreen = (args["allowOffscreen"] as? JsonPrimitive)?.booleanOrNull != false,
        )
        val frame = resizeFrame(request, host.metrics()) ?: return error("Resize properties don't fit on screen", "resize")
        if (!host.resize(frame, request.closePosition)) return error("Can not resize now", "resize")
        setState(MraidState.RESIZED)
    }

    /** The native SDKs' messages, which creatives and UI tests written against them look for. */
    private fun resizeStateError(state: MraidState): String = when {
        platformIsIos -> "MRAID cannot resize from state: ${state.js}"
        state == MraidState.EXPANDED -> "resize_when_expanded_error"
        else -> "Can not resize in state ${state.js}"
    }

    private fun close() {
        when (state) {
            MraidState.EXPANDED, MraidState.RESIZED -> {
                host.collapse()
                setState(MraidState.DEFAULT)
            }
            MraidState.DEFAULT -> {
                setState(MraidState.HIDDEN)
                host.closeAd()
            }
            MraidState.LOADING, MraidState.HIDDEN -> Unit
        }
    }

    /**
     * MRAID 3 `unload`, as the native SDKs: an interstitial closes; an inline ad goes back from expanded or resized,
     * then is removed without a close event.
     */
    private fun unload() {
        when {
            state == MraidState.LOADING -> host.unloadAd(loaded = false)
            placement == MraidPlacement.INTERSTITIAL -> close()
            else -> {
                if (state == MraidState.EXPANDED || state == MraidState.RESIZED) {
                    host.collapse()
                    setState(MraidState.DEFAULT)
                }
                host.unloadAd(loaded = true)
            }
        }
    }

    /** The user closed the expanded / resized ad or the interstitial with the SDK's close button. */
    fun closeFromUser() = close()

    /** The platform moved or resized the web view (rotation, layout). */
    fun onLayoutChanged() {
        if (state == MraidState.LOADING) return
        val m = host.metrics()
        host.evaluate(
            "window.__prebidMraid&&(function(b){b.setScreenSize(${m.screen.sizeJson()});b.setMaxSize(${m.maxSize.sizeJson()});" +
                "b.setDefaultPosition(${m.defaultPosition.json()});b.setCurrentPosition(${m.currentPosition.json()},true);" +
                "b.setAppOrientation(${appOrientation(m, orientationLocked)});})(window.__prebidMraid);",
        )
    }

    private fun setState(newState: MraidState) {
        state = newState
        host.evaluate("window.__prebidMraid&&window.__prebidMraid.setState('${newState.js}');")
        onLayoutChanged()
    }

    private fun error(message: String, action: String) {
        PrebidLog.debug("MRAID", "$action: $message")
        val escaped = message.replace("\\", "\\\\").replace("'", "\\'")
        host.evaluate("window.__prebidMraid&&window.__prebidMraid.error('$escaped','$action');")
    }

    companion object {
        private const val CLOSE_REGION = 50

        /**
         * The resized frame in window coordinates: offsets from the default position. Without `allowOffscreen` it is
         * moved back inside the max size area; in any case the close region must stay on screen (MRAID 2.0, resize).
         */
        fun resizeFrame(request: ResizeRequest, metrics: MraidMetrics): MraidRect? {
            val max = metrics.maxSize
            var x = metrics.defaultPosition.x + request.offsetX
            var y = metrics.defaultPosition.y + request.offsetY
            if (!request.allowOffscreen) {
                if (request.width > max.width || request.height > max.height) return null
                x = x.coerceIn(max.x, max.x + max.width - request.width)
                y = y.coerceIn(max.y, max.y + max.height - request.height)
            }
            val frame = MraidRect(x, y, request.width, request.height)
            val close = closeRegion(frame, request.closePosition)
            val onScreen = close.x >= max.x && close.y >= max.y &&
                close.x + close.width <= max.x + max.width && close.y + close.height <= max.y + max.height
            return frame.takeIf { onScreen }
        }

        fun closeRegion(frame: MraidRect, position: ClosePosition): MraidRect {
            val left = frame.x
            val right = frame.x + frame.width - CLOSE_REGION
            val centerX = frame.x + (frame.width - CLOSE_REGION) / 2
            val top = frame.y
            val bottom = frame.y + frame.height - CLOSE_REGION
            val centerY = frame.y + (frame.height - CLOSE_REGION) / 2
            val (x, y) = when (position) {
                ClosePosition.TOP_LEFT -> left to top
                ClosePosition.TOP_RIGHT -> right to top
                ClosePosition.CENTER -> centerX to centerY
                ClosePosition.BOTTOM_LEFT -> left to bottom
                ClosePosition.BOTTOM_RIGHT -> right to bottom
                ClosePosition.TOP_CENTER -> centerX to top
                ClosePosition.BOTTOM_CENTER -> centerX to bottom
            }
            return MraidRect(x, y, CLOSE_REGION, CLOSE_REGION)
        }
    }
}
