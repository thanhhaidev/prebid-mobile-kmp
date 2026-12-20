package org.prebid.mobile.internal.skadn

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.prebid.mobile.PrebidMobile
import org.prebid.mobile.internal.PrebidLog
import org.prebid.mobile.internal.arr
import org.prebid.mobile.internal.obj

/**
 * The signed SKAdNetwork data of one fidelity of a bid (iOS `SkadnParametersManager`): fidelity 0 makes an
 * `SKAdImpression` (view-through), fidelity 1 the `SKStoreProductViewController` parameters (click-through).
 * Identifiers are numbers, as StoreKit wants them.
 */
internal class SkadnSignature(
    val fidelity: Int,
    val version: String,
    val network: String,
    val sourceApp: Long,
    val itunesItem: Long,
    val nonce: String,
    val timestamp: Long,
    val signature: String,
    val campaign: Long?,
    val sourceIdentifier: Long?,
)

/** `bid.ext.skadn.skoverlay`: when an interstitial shows the App Store overlay of the advertised app. */
internal class SkOverlayInfo(
    /** Seconds after the creative appears; null: no overlay on it. */
    val delaySeconds: Int?,
    /** The same for a video's end card. */
    val endCardDelaySeconds: Int?,
    val dismissible: Boolean,
    /** `pos` 1: `bottomRaised`, above a tab bar; 0: `bottom`. */
    val bottomRaised: Boolean,
)

/** `bid.ext.skadn` of a winning bid (iOS `ORTBBidExtSkadn`). */
internal class SkadnInfo(
    val itunesItem: String?,
    val overlay: SkOverlayInfo?,
    /** The view-through attribution, when the bid has a complete fidelity 0. */
    val impression: SkadnSignature?,
    /** The click-through attribution, when the bid has a complete fidelity 1 with a UUID nonce. */
    val product: SkadnSignature?,
) {
    companion object {
        fun parse(bid: JsonObject): SkadnInfo? {
            val skadn = bid.obj("ext")?.obj("skadn") ?: return null
            val overlay = skadn.obj("skoverlay")?.let { o ->
                SkOverlayInfo(
                    delaySeconds = o.number("delay")?.toInt(),
                    endCardDelaySeconds = o.number("endcarddelay")?.toInt(),
                    dismissible = o.number("dismissible") != 0L,
                    bottomRaised = o.number("pos") != 0L,
                )
            }
            val fidelities = skadn.arr("fidelities").orEmpty().mapNotNull { it as? JsonObject }
            fun signature(type: Int): SkadnSignature? {
                val f = fidelities.firstOrNull { it.number("fidelity") == type.toLong() } ?: return null
                return SkadnSignature(
                    fidelity = type,
                    version = skadn.string("version") ?: return null,
                    network = skadn.string("network") ?: return null,
                    sourceApp = skadn.number("sourceapp") ?: return null,
                    itunesItem = skadn.number("itunesitem") ?: return null,
                    nonce = f.string("nonce") ?: return null,
                    timestamp = f.number("timestamp") ?: return null,
                    signature = f.string("signature") ?: return null,
                    campaign = skadn.number("campaign"),
                    sourceIdentifier = skadn.number("sourceidentifier"),
                )
            }
            return SkadnInfo(
                itunesItem = skadn.string("itunesitem"),
                overlay = overlay,
                impression = signature(0),
                // StoreKit takes the nonce of a product page as an NSUUID.
                product = signature(1)?.takeIf { UUID_PATTERN.matches(it.nonce) },
            )
        }

        private val UUID_PATTERN = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

        private fun JsonObject.string(key: String): String? =
            (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }

        /** A JSON number or a string holding only a number, like `strictNumberValue` on iOS. */
        private fun JsonObject.number(key: String): Long? = string(key)?.trim()?.toLongOrNull()
    }
}

/** StoreKit on iOS; there is no SKAdNetwork on Android. Main thread only. */
internal interface StoreKitBridge {
    /** `SKAdNetwork.startImpression`; returns the impression to end, or null when it couldn't start. */
    fun startImpression(signature: SkadnSignature): Any?
    fun endImpression(impression: Any)

    /** Presents the App Store product page with the attribution parameters; false when it can't. */
    fun openProductPage(signature: SkadnSignature): Boolean

    /** Presents the `SKOverlay` of [itunesItem] in the window of [anchorView]; returns what [dismissOverlay] takes. */
    fun presentOverlay(itunesItem: String, overlay: SkOverlayInfo, anchorView: Any): Any?
    fun dismissOverlay(handle: Any)
}

/** What the SDK does with a bid's SKAdNetwork data when it renders the ad itself (iOS `AbstractCreative`). */
internal object Skadn {
    /** iOS `SkadnEventTracker`: an impression lasts at least 3 s for StoreKit; the SDK ends it after 5. Tests shorten it. */
    var impressionMillis = 5_000L

    /** The creative's impression: starts the view-through `SKAdImpression` and ends it 5 s later. */
    fun trackImpression(info: SkadnInfo?) {
        val signature = info?.impression ?: return
        val storeKit = PrebidMobile.services?.storeKit ?: return
        val impression = storeKit.startImpression(signature) ?: return
        PrebidMobile.scope.launch(PrebidMobile.callbackDispatcher) {
            delay(impressionMillis)
            storeKit.endImpression(impression)
        }
    }

    /** A click-through: the App Store product page when the bid has the click attribution. True when it opened. */
    fun openProductPage(info: SkadnInfo?): Boolean {
        val signature = info?.product ?: return false
        val storeKit = PrebidMobile.services?.storeKit ?: return false
        return storeKit.openProductPage(signature).also { opened ->
            if (!opened) PrebidLog.warn("SKAdNetwork", "Can't open the App Store product page; opening the click URL.")
        }
    }
}
