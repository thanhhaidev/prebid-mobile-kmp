package org.prebid.mobile.internal.rendering

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import org.prebid.mobile.Position
import org.prebid.mobile.PrebidMobile

/** Creative timeouts in milliseconds sent by Prebid Server; 0 means not set (Android `PBSConfig`). */
internal data class CreativeTimeouts(val bannerMillis: Int, val preRenderMillis: Int)

/**
 * The ad settings Prebid Server can send in the `ext.prebid.passthrough` entry of type `prebidmobilesdk`, in the
 * bid's `ext` or the response's (Android `MobileSdkPassThrough`, iOS `PBMORTBSDKConfiguration`): `adconfiguration`
 * overrides the ad unit's video and button settings for this ad, `sdkconfiguration` sets the creative timeouts.
 * The bid's values win over the response's.
 */
internal data class ServerAdConfig(
    val isMuted: Boolean? = null,
    val maxVideoDurationSeconds: Int? = null,
    val skipDelaySeconds: Int? = null,
    val closeButtonArea: Double? = null,
    val skipButtonArea: Double? = null,
    val closeButtonPosition: Position? = null,
    val skipButtonPosition: Position? = null,
    val timeouts: CreativeTimeouts? = null,
    /** iOS `isautocloseoncompletionenabled`. */
    val autoCloseOnCompletion: Boolean? = null,
    /** iOS `isvideoprogressindicatorvisible`. */
    val progressIndicatorVisible: Boolean? = null,
) {
    /** This, with what it lacks taken from [other]. */
    fun orElse(other: ServerAdConfig?): ServerAdConfig = if (other == null) this else ServerAdConfig(
        isMuted ?: other.isMuted,
        maxVideoDurationSeconds ?: other.maxVideoDurationSeconds,
        skipDelaySeconds ?: other.skipDelaySeconds,
        closeButtonArea ?: other.closeButtonArea,
        skipButtonArea ?: other.skipButtonArea,
        closeButtonPosition ?: other.closeButtonPosition,
        skipButtonPosition ?: other.skipButtonPosition,
        timeouts ?: other.timeouts,
        autoCloseOnCompletion ?: other.autoCloseOnCompletion,
        progressIndicatorVisible ?: other.progressIndicatorVisible,
    )

    /** [options] with this ad's overrides. */
    fun applyTo(options: VideoOptions): VideoOptions = VideoOptions(
        skipDelaySeconds = skipDelaySeconds ?: options.skipDelaySeconds,
        muted = isMuted ?: options.muted,
        soundButtonVisible = options.soundButtonVisible,
        closeButton = ButtonLayout(closeButtonArea ?: options.closeButton.area, closeButtonPosition ?: options.closeButton.position),
        skipButton = ButtonLayout(skipButtonArea ?: options.skipButton.area, skipButtonPosition ?: options.skipButton.position),
        videoEnd = autoCloseOnCompletion?.let(VideoEnd::of) ?: options.videoEnd,
        progressIndicator = progressIndicatorVisible ?: options.progressIndicator,
    )

    companion object {
        val NONE = ServerAdConfig()

        /** The settings of the bid's `ext`, completed by the response's `ext`; [NONE] when neither has any. */
        fun parse(bidExt: JsonObject?, responseExt: JsonObject?): ServerAdConfig {
            val fromBid = fromExt(bidExt)
            val fromResponse = fromExt(responseExt)
            return fromBid?.orElse(fromResponse) ?: fromResponse ?: NONE
        }

        /**
         * Parses [responseExt] and [bidExt], and keeps the creative timeouts they carry for later ads, as the native
         * SDKs do.
         */
        fun parseAndStore(bidExt: JsonObject?, responseExt: JsonObject?): ServerAdConfig =
            parse(bidExt, responseExt).also { config -> config.timeouts?.let { PrebidMobile.serverCreativeTimeouts = it } }

        private fun fromExt(ext: JsonObject?): ServerAdConfig? {
            val entries = (ext?.get("prebid") as? JsonObject)?.get("passthrough") as? JsonArray ?: return null
            val entry = entries.firstOrNull {
                it is JsonObject && (it["type"] as? JsonPrimitive)?.content == "prebidmobilesdk" &&
                    ("adconfiguration" in it || "sdkconfiguration" in it)
            } as? JsonObject ?: return null
            val ad = entry["adconfiguration"] as? JsonObject
            val sdk = entry["sdkconfiguration"] as? JsonObject
            return ServerAdConfig(
                isMuted = ad.prim("ismuted")?.booleanOrNull,
                maxVideoDurationSeconds = ad.prim("maxvideoduration")?.intOrNull,
                skipDelaySeconds = ad.prim("skipdelay")?.intOrNull,
                closeButtonArea = ad.prim("closebuttonarea")?.doubleOrNull,
                skipButtonArea = ad.prim("skipbuttonarea")?.doubleOrNull,
                closeButtonPosition = Position.fromString(ad.prim("closebuttonposition")?.content),
                skipButtonPosition = Position.fromString(ad.prim("skipbuttonposition")?.content),
                timeouts = sdk?.let { CreativeTimeouts(it.prim("cftbanner")?.intOrNull ?: 0, it.prim("cftprerender")?.intOrNull ?: 0) },
                autoCloseOnCompletion = ad.flag("isautocloseoncompletionenabled"),
                progressIndicatorVisible = ad.flag("isvideoprogressindicatorvisible"),
            )
        }

        private fun JsonObject?.prim(key: String): JsonPrimitive? = this?.get(key) as? JsonPrimitive

        /** A boolean sent as `true` / `false` or as 1 / 0, as iOS reads it (an NSNumber). */
        private fun JsonObject?.flag(key: String): Boolean? {
            val value = prim(key) ?: return null
            return value.booleanOrNull ?: value.intOrNull?.let { it != 0 }
        }
    }
}
