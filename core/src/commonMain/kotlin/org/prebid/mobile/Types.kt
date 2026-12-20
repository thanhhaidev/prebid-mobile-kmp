@file:OptIn(kotlin.experimental.ExperimentalObjCRefinement::class)

package org.prebid.mobile

import kotlin.jvm.JvmOverloads
import org.prebid.mobile.internal.ImpressionPayload
import org.prebid.mobile.internal.toJsonOrNull

/** Outcome of a bid request. Same values as `ResultCode` in prebid-mobile-android and `ResultCode` in prebid-mobile-ios. */
public enum class ResultCode {
    SUCCESS,
    INVALID_ACCOUNT_ID,
    INVALID_CONFIG_ID,
    INVALID_HOST_URL,
    INVALID_SIZE,
    INVALID_CONTEXT,
    INVALID_AD_OBJECT,
    NETWORK_ERROR,
    TIMEOUT,
    NO_BIDS,
    PREBID_SERVER_ERROR,
    INVALID_NATIVE_REQUEST,
    INVALID_PREBID_REQUEST_OBJECT,
    NO_CACHED_BIDS,
    SDK_NOT_INITIALIZED,

    /** The primary ad server's SDK (GAM, AdMob, MAX) failed: Android `AdException.THIRD_PARTY`. */
    THIRD_PARTY,

    /**
     * iOS only, as in the native SDK: a full-screen or native mediation ad unit was asked to fetch while its previous
     * fetch was still running. That fetch goes on. iOS `prebidSDKMisusePreviousFetchNotCompletedYet`.
     */
    PREVIOUS_FETCH_NOT_COMPLETED,
}

public data class AdSize(val width: Int, val height: Int) {
    override fun toString(): String = "${width}x$height"
}

/** Ad position on screen (OpenRTB 2.6, 5.4). */
public enum class AdPosition(public val value: Int) {
    UNDEFINED(-1), UNKNOWN(0), ABOVE_THE_FOLD(1), BELOW_THE_FOLD(3), HEADER(4), FOOTER(5), SIDEBAR(6), FULLSCREEN(7)
}

public enum class EidsPlacement {
    /** `user.eids` only. */
    OPEN_RTB_2_6,

    /** `user.ext.eids` only. */
    OPEN_RTB_2_5,

    /** Both `user.eids` and `user.ext.eids`. */
    COMPATIBLE,
}

public enum class LogLevel(public val priority: Int) {
    VERBOSE(2), DEBUG(3), INFO(4), WARN(5), ERROR(6), NONE(100);

    /** prebid-mobile-android's `LogLevel.getValue()`: the priority, -1 for [NONE]. */
    @kotlin.native.HiddenFromObjC
    public val value: Int get() = if (this == NONE) -1 else priority
}

/** Receives the SDK's log lines when set as [PrebidMobile.customLogger]. Called on the thread that logs. */
@kotlin.native.ObjCName("PrebidLogger", exact = true)
public fun interface PrebidLogger {
    /** [tag] starts with `PrebidMobile/`. Only lines at or above [PrebidMobile.logLevel] arrive. */
    public fun log(level: LogLevel, tag: String, message: String)
}

/**
 * OpenRTB values used by [BannerParameters] and [VideoParameters]. As in both native SDKs, each type wraps an `Int`:
 * the constants are the values the SDK knows, and the constructor takes any other value the OpenRTB list gains
 * (`Signals.Protocols(11)` for VAST 4.1). Two instances with the same value are equal.
 */
@kotlin.native.ObjCName("Signals", exact = true)
public object Signals {
    @kotlin.native.ObjCName("PBApi", "SignalsApi", exact = true)
    public class Api(public val value: Int) {
        override fun equals(other: Any?): Boolean = other is Api && other.value == value
        override fun hashCode(): Int = value
        override fun toString(): String = "Api($value)"

        public companion object {
            @kotlin.jvm.JvmField public val VPAID_1: Api = Api(1)
            @kotlin.jvm.JvmField public val VPAID_2: Api = Api(2)
            @kotlin.jvm.JvmField public val MRAID_1: Api = Api(3)
            @kotlin.jvm.JvmField public val ORMMA: Api = Api(4)
            @kotlin.jvm.JvmField public val MRAID_2: Api = Api(5)
            @kotlin.jvm.JvmField public val MRAID_3: Api = Api(6)
            @kotlin.jvm.JvmField public val OMID_1: Api = Api(7)
            @kotlin.jvm.JvmField public val SIMID_1: Api = Api(8)
            @kotlin.jvm.JvmField public val SIMID_1_1: Api = Api(9)
        }
    }

    @kotlin.native.ObjCName("PBPlaybackMethod", "SignalsPlaybackMethod", exact = true)
    public class PlaybackMethod(public val value: Int) {
        override fun equals(other: Any?): Boolean = other is PlaybackMethod && other.value == value
        override fun hashCode(): Int = value
        override fun toString(): String = "PlaybackMethod($value)"

        public companion object {
            @kotlin.jvm.JvmField public val AutoPlaySoundOn: PlaybackMethod = PlaybackMethod(1)
            @kotlin.jvm.JvmField public val AutoPlaySoundOff: PlaybackMethod = PlaybackMethod(2)
            @kotlin.jvm.JvmField public val ClickToPlay: PlaybackMethod = PlaybackMethod(3)
            @kotlin.jvm.JvmField public val MouseOver: PlaybackMethod = PlaybackMethod(4)
            @kotlin.jvm.JvmField public val EnterSoundOn: PlaybackMethod = PlaybackMethod(5)
            @kotlin.jvm.JvmField public val EnterSoundOff: PlaybackMethod = PlaybackMethod(6)
        }
    }

    @kotlin.native.ObjCName("PBProtocols", "SignalsProtocols", exact = true)
    public class Protocols(public val value: Int) {
        override fun equals(other: Any?): Boolean = other is Protocols && other.value == value
        override fun hashCode(): Int = value
        override fun toString(): String = "Protocols($value)"

        public companion object {
            @kotlin.jvm.JvmField public val VAST_1_0: Protocols = Protocols(1)
            @kotlin.jvm.JvmField public val VAST_2_0: Protocols = Protocols(2)
            @kotlin.jvm.JvmField public val VAST_3_0: Protocols = Protocols(3)
            @kotlin.jvm.JvmField public val VAST_1_0_Wrapper: Protocols = Protocols(4)
            @kotlin.jvm.JvmField public val VAST_2_0_Wrapper: Protocols = Protocols(5)
            @kotlin.jvm.JvmField public val VAST_3_0_Wrapper: Protocols = Protocols(6)
            @kotlin.jvm.JvmField public val VAST_4_0: Protocols = Protocols(7)
            @kotlin.jvm.JvmField public val VAST_4_0_Wrapper: Protocols = Protocols(8)
            @kotlin.jvm.JvmField public val DAAST_1_0: Protocols = Protocols(9)
            @kotlin.jvm.JvmField public val DAAST_1_0_WRAPPER: Protocols = Protocols(10)
        }
    }

    @kotlin.native.ObjCName("PBPlacement", "SignalsPlacement", exact = true)
    public class Placement(public val value: Int) {
        override fun equals(other: Any?): Boolean = other is Placement && other.value == value
        override fun hashCode(): Int = value
        override fun toString(): String = "Placement($value)"

        public companion object {
            @kotlin.jvm.JvmField public val InStream: Placement = Placement(1)
            @kotlin.jvm.JvmField public val InBanner: Placement = Placement(2)
            @kotlin.jvm.JvmField public val InArticle: Placement = Placement(3)
            @kotlin.jvm.JvmField public val InFeed: Placement = Placement(4)
            @kotlin.jvm.JvmField public val Interstitial: Placement = Placement(5)
            @kotlin.jvm.JvmField public val Slider: Placement = Placement(5)
            @kotlin.jvm.JvmField public val Floating: Placement = Placement(5)
        }
    }

    @kotlin.native.ObjCName("PBPlcmnt", "SignalsPlcmt", exact = true)
    public class Plcmt(public val value: Int) {
        override fun equals(other: Any?): Boolean = other is Plcmt && other.value == value
        override fun hashCode(): Int = value
        override fun toString(): String = "Plcmt($value)"

        public companion object {
            @kotlin.jvm.JvmField public val InStream: Plcmt = Plcmt(1)
            @kotlin.jvm.JvmField public val AccompanyingContent: Plcmt = Plcmt(2)
            @kotlin.jvm.JvmField public val Interstitial: Plcmt = Plcmt(3)
            @kotlin.jvm.JvmField public val NoContent: Plcmt = Plcmt(4)
            // prebid-mobile-android's other names of the same values
            @kotlin.native.HiddenFromObjC @kotlin.jvm.JvmField public val Standalone: Plcmt = Plcmt(4)
        }
    }

    @kotlin.native.ObjCName("PBStartDelay", "SignalsStartDelay", exact = true)
    public class StartDelay(public val value: Int) {
        override fun equals(other: Any?): Boolean = other is StartDelay && other.value == value
        override fun hashCode(): Int = value
        override fun toString(): String = "StartDelay($value)"

        public companion object {
            @kotlin.jvm.JvmField public val PreRoll: StartDelay = StartDelay(0)
            @kotlin.jvm.JvmField public val GenericMidRoll: StartDelay = StartDelay(-1)
            @kotlin.jvm.JvmField public val GenericPostRoll: StartDelay = StartDelay(-2)
        }
    }

    @kotlin.native.ObjCName("PBCreativeAttribute", "SignalsCreativeAttribute", exact = true)
    public class CreativeAttribute(public val value: Int) {
        override fun equals(other: Any?): Boolean = other is CreativeAttribute && other.value == value
        override fun hashCode(): Int = value
        override fun toString(): String = "CreativeAttribute($value)"

        public companion object {
            @kotlin.jvm.JvmField public val AudioAdAutoPlay: CreativeAttribute = CreativeAttribute(1)
            @kotlin.jvm.JvmField public val AudioAdUserInitiated: CreativeAttribute = CreativeAttribute(2)
            @kotlin.jvm.JvmField public val ExpandableAuto: CreativeAttribute = CreativeAttribute(3)
            @kotlin.jvm.JvmField public val ExpandableClickInitiated: CreativeAttribute = CreativeAttribute(4)
            @kotlin.jvm.JvmField public val ExpandableRollover: CreativeAttribute = CreativeAttribute(5)
            @kotlin.jvm.JvmField public val InBannerVideoAdAutoPlay: CreativeAttribute = CreativeAttribute(6)
            @kotlin.jvm.JvmField public val InBannerVideoAdUserInitiated: CreativeAttribute = CreativeAttribute(7)
            @kotlin.jvm.JvmField public val Pop: CreativeAttribute = CreativeAttribute(8)
            @kotlin.jvm.JvmField public val ProvocativeOrSuggestiveImagery: CreativeAttribute = CreativeAttribute(9)
            @kotlin.jvm.JvmField public val ShakyFlashingFlickeringExtremeAnimationSmileys: CreativeAttribute = CreativeAttribute(10)
            @kotlin.jvm.JvmField public val Surveys: CreativeAttribute = CreativeAttribute(11)
            @kotlin.jvm.JvmField public val TextOnly: CreativeAttribute = CreativeAttribute(12)
            @kotlin.jvm.JvmField public val UserInteractive: CreativeAttribute = CreativeAttribute(13)
            @kotlin.jvm.JvmField public val WindowsDialogOrAlertStyle: CreativeAttribute = CreativeAttribute(14)
            @kotlin.jvm.JvmField public val HasAudioOnOffButton: CreativeAttribute = CreativeAttribute(15)
            @kotlin.jvm.JvmField public val AdProvidesSkipButton: CreativeAttribute = CreativeAttribute(16)
            @kotlin.jvm.JvmField public val AdobeFlash: CreativeAttribute = CreativeAttribute(17)
            // prebid-mobile-android's other names of the same values
            @kotlin.native.HiddenFromObjC @kotlin.jvm.JvmField public val AudioAd_Autoplay: CreativeAttribute = CreativeAttribute(1)
            @kotlin.native.HiddenFromObjC @kotlin.jvm.JvmField public val AudioAd_UserInitiated: CreativeAttribute = CreativeAttribute(2)
            @kotlin.native.HiddenFromObjC @kotlin.jvm.JvmField public val Expandable_Automatic: CreativeAttribute = CreativeAttribute(3)
            @kotlin.native.HiddenFromObjC @kotlin.jvm.JvmField public val Expandable_Click: CreativeAttribute = CreativeAttribute(4)
            @kotlin.native.HiddenFromObjC @kotlin.jvm.JvmField public val Expandable_Rollover: CreativeAttribute = CreativeAttribute(5)
            @kotlin.native.HiddenFromObjC @kotlin.jvm.JvmField public val InBanner_Autoplay: CreativeAttribute = CreativeAttribute(6)
            @kotlin.native.HiddenFromObjC @kotlin.jvm.JvmField public val InBanner_UserInitiated: CreativeAttribute = CreativeAttribute(7)
            @kotlin.native.HiddenFromObjC @kotlin.jvm.JvmField public val Provocative: CreativeAttribute = CreativeAttribute(9)
            @kotlin.native.HiddenFromObjC @kotlin.jvm.JvmField public val SuggestiveImagery: CreativeAttribute = CreativeAttribute(9)
            @kotlin.native.HiddenFromObjC @kotlin.jvm.JvmField public val Shaky: CreativeAttribute = CreativeAttribute(10)
            @kotlin.native.HiddenFromObjC @kotlin.jvm.JvmField public val Flashing: CreativeAttribute = CreativeAttribute(10)
            @kotlin.native.HiddenFromObjC @kotlin.jvm.JvmField public val Flickering: CreativeAttribute = CreativeAttribute(10)
            @kotlin.native.HiddenFromObjC @kotlin.jvm.JvmField public val ExtremeAnimation: CreativeAttribute = CreativeAttribute(10)
            @kotlin.native.HiddenFromObjC @kotlin.jvm.JvmField public val Smileys: CreativeAttribute = CreativeAttribute(10)
            @kotlin.native.HiddenFromObjC @kotlin.jvm.JvmField public val WindowsDialog: CreativeAttribute = CreativeAttribute(14)
            @kotlin.native.HiddenFromObjC @kotlin.jvm.JvmField public val AlertStyle: CreativeAttribute = CreativeAttribute(14)
            @kotlin.native.HiddenFromObjC @kotlin.jvm.JvmField public val AudioButton: CreativeAttribute = CreativeAttribute(15)
            @kotlin.native.HiddenFromObjC @kotlin.jvm.JvmField public val SkipButton: CreativeAttribute = CreativeAttribute(16)
        }
    }
}

@kotlin.native.ObjCName("BannerParameters", exact = true)
public class BannerParameters {
    public var api: List<Signals.Api>? = null
    /** Overrides the ad unit's sizes in `imp.banner.format` when set. Swift: `[CGSize]?`, as on iOS. */
    @kotlin.native.ObjCName("kmpAdSizes", swiftName = "adSizes")
    @kotlin.native.ShouldRefineInSwift public var adSizes: Set<AdSize>? = null

    /** Interstitials made with [PrebidRequest]: smallest creative size, in percent of the screen. */
    public var interstitialMinWidthPercentage: Int? = null
    public var interstitialMinHeightPercentage: Int? = null
}

@kotlin.native.ObjCName("VideoParameters", exact = true)
public class VideoParameters @JvmOverloads constructor(public var mimes: List<String>? = null) {
    public var protocols: List<Signals.Protocols>? = null
    public var playbackMethod: List<Signals.PlaybackMethod>? = null
    public var api: List<Signals.Api>? = null
    public var battr: List<Signals.CreativeAttribute>? = null
    public var placement: Signals.Placement? = null
    public var plcmt: Signals.Plcmt? = null
    public var startDelay: Signals.StartDelay? = null
    // Swift and Objective-C: `SingleContainerInt`, as on iOS (PrebidMobile module). The Kotlin `Int?`s are `kmp…`.
    @kotlin.native.ObjCName("kmpMinDuration", swiftName = "minDuration") @kotlin.native.ShouldRefineInSwift
    public var minDuration: Int? = null
    @kotlin.native.ObjCName("kmpMaxDuration", swiftName = "maxDuration") @kotlin.native.ShouldRefineInSwift
    public var maxDuration: Int? = null
    @kotlin.native.ObjCName("kmpMinBitrate", swiftName = "minBitrate") @kotlin.native.ShouldRefineInSwift
    public var minBitrate: Int? = null
    @kotlin.native.ObjCName("kmpMaxBitrate", swiftName = "maxBitrate") @kotlin.native.ShouldRefineInSwift
    public var maxBitrate: Int? = null
    @kotlin.native.ObjCName("kmpLinearity", swiftName = "linearity") @kotlin.native.ShouldRefineInSwift
    public var linearity: Int? = null
    public var skippable: Boolean? = null
    /** Swift: `CGSize?`, as on iOS. */
    @kotlin.native.ShouldRefineInSwift public var adSize: AdSize? = null
}

/** A user ID from an identity provider, sent in `user.eids` (OpenRTB 2.6, 3.2.27). */
@kotlin.native.ObjCName("ExternalUserId", exact = true)
public class ExternalUserId(
    override val source: String,
    public val uniqueIds: List<UniqueId>,
) : org.prebid.mobile.api.eid.ExtendedId {
    public var inserter: String? = null
    public var matcher: String? = null
    public var mm: Int? = null
    public var ext: Map<String, Any?>? = null

    @kotlin.native.ObjCName("UserUniqueID", "ExternalUserIdUniqueId", exact = true)
    public class UniqueId(public val id: String, public val atype: Int) {
        public var ext: Map<String, Any?>? = null

        /** Android `getJson()`: the uid's OpenRTB JSON; null without an `id`. */
        @kotlin.native.HiddenFromObjC
        public fun getJson(): PlatformJsonObject? = toJsonOrNull()?.let(::platformJsonObject)
    }
}


/** The format of `device.geo.country` (Android `GeoCountryFormat`): ISO 3166-1 alpha-2 (the default) or alpha-3. */
public enum class GeoCountryFormat { ALPHA2, ALPHA3 }
