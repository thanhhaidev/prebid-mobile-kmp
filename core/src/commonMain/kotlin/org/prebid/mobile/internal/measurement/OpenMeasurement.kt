package org.prebid.mobile.internal.measurement

import org.prebid.mobile.PrebidMobile
import org.prebid.mobile.TargetingParams

/** A VAST `<Verification>`: the vendor's measurement script and its parameters. */
internal class VerificationScript(val vendor: String?, val url: String, val parameters: String?)

/** Why a view over the ad is not an obstruction (OM SDK `FriendlyObstructionPurpose`). */
internal enum class ObstructionPurpose { CLOSE_AD, MEDIA_CONTROLS, OTHER }

/** A view the SDK draws over the ad: its close and sound buttons. */
internal class FriendlyObstruction(val view: Any, val purpose: ObstructionPurpose, val reason: String)

/** OM SDK media events of a video ad session. */
internal enum class MediaEvent { FIRST_QUARTILE, MIDPOINT, THIRD_QUARTILE, COMPLETE, PAUSE, RESUME, SKIPPED, CLICK }

/**
 * The platform's IAB Open Measurement SDK (the `Prebidorg` partner build the native SDKs ship), like Android
 * `OmAdSessionManager` and iOS `OpenMeasurementWrapper`. Main thread only. Errors of the OM SDK are logged, never
 * thrown: measurement must not break an ad.
 */
internal interface OpenMeasurement {
    /** [html] with the OM SDK JS service injected, for an HTML creative; unchanged when it can't be. */
    fun injectScript(html: String): String

    /** A session measuring the creative in [webView]; its own scripts talk to the OM SDK JS service. */
    fun createHtmlSession(webView: Any): MeasurementSession?

    /**
     * A session for a video played natively in [videoView], loading the [verifications] scripts. Null when none can
     * be loaded: as in the native SDKs, a video without verification scripts isn't measured.
     */
    fun createVideoSession(videoView: Any, verifications: List<VerificationScript>): MeasurementSession?
}

/** One OM SDK ad session. Created started by the session code, finished when the creative goes away. */
internal interface MeasurementSession {
    fun start()
    fun addFriendlyObstruction(obstruction: FriendlyObstruction)

    /** HTML: the creative loaded. */
    fun loaded()

    /** Video: ready to play, without a skip offset and in a standalone position, as on Android. */
    fun videoLoaded(autoPlay: Boolean)
    fun impression()

    /** [durationSeconds] must be positive. [volume]: 0 muted, 1 otherwise. */
    fun videoStarted(durationSeconds: Double, volume: Float)
    fun mediaEvent(event: MediaEvent)
    fun volumeChanged(volume: Float)
    fun playerStateChanged(fullScreen: Boolean)
    fun finish()
}

/** The OM partner of sessions and of the request's `source.ext.omidpn` / `omidpv`. */
internal object OmPartner {
    /** Android `OmAdSessionManager.PARTNER_NAME`. */
    const val DEFAULT_NAME = "Prebid"

    val name: String get() = TargetingParams.omidPartnerName?.takeIf { it.isNotEmpty() } ?: DEFAULT_NAME
    /** As natively, the Prebid Mobile version (Android `OmAdSessionManager.PARTNER_VERSION`), the default `omidpv`. */
    val version: String get() = TargetingParams.omidPartnerVersion?.takeIf { it.isNotEmpty() } ?: PrebidMobile.prebidMobileVersion
}

/**
 * The OM SDK keeps measuring for a moment after a session finishes: the native SDKs keep the ad's view alive for a
 * second before releasing it.
 */
internal const val MEASUREMENT_FINISH_DELAY_MILLIS = 1_000L
