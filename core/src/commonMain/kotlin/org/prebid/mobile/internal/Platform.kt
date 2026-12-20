package org.prebid.mobile.internal

import org.prebid.mobile.LogLevel
import org.prebid.mobile.PrebidMobile
import org.prebid.mobile.internal.measurement.OpenMeasurement
import org.prebid.mobile.internal.skadn.StoreKitBridge

/**
 * Everything the shared code needs from the OS. One implementation per platform
 * ([createPlatformServices]); tests pass a fake to [PrebidMobile].
 */
internal interface PlatformServices {
    val http: HttpTransport
    val storage: KeyValueStore
    fun device(): DeviceSnapshot
    fun app(): AppSnapshot

    /**
     * Loads in the background, when the SDK is initialized, what is slow the first time it is needed (Android: the web
     * view, for the user agent). Reads no identifier: consent may not be known yet.
     */
    suspend fun warmUp() {}

    /** Waits, off the calling thread, until [device] returns at once. Every request calls it before [device]. */
    suspend fun prepareDevice() {}

    /**
     * Reads the advertising id ahead of the first bid request, where that is slow (Play Services on Android). Started
     * when the SDK is initialized, and only if the consent stored by then allows device identifiers.
     */
    suspend fun preloadAdvertising() {}

    /** May block on Android (Play Services), so it is a suspend call made off the main thread. */
    suspend fun advertising(): AdvertisingSnapshot

    /** Last known location, only when the app already has location permission. */
    fun location(): GeoSnapshot?

    /** View hierarchy access for impression tracking and native ads; null where there is no UI. */
    val views: ViewInspector?

    /** `SKAdNetworkItems` of the app's Info.plist (iOS 14+); null elsewhere. */
    fun skAdNetwork(): SkAdNetworkSnapshot? = null

    /** The OM SDK, for ads the SDK renders; null where it isn't available (tests). */
    val measurement: OpenMeasurement? get() = null

    /** StoreKit (iOS): SKAdNetwork impressions, product pages and overlays; null elsewhere. */
    val storeKit: StoreKitBridge? get() = null
}

/** [ids]: SKAdNetwork identifiers the app declares. [versions]: SKAdNetwork versions the OS supports. */
internal data class SkAdNetworkSnapshot(val ids: List<String>, val versions: List<String>)

/**
 * [country]: the ISO 3166-1 code of the country the device is in, as the OS gives it (alpha-2), or null.
 * [accuracyMeters] and [fixEpochSeconds] (when the fix was taken), when the OS gives them, for MRAID `getLocation`.
 */
internal data class GeoSnapshot(
    val latitude: Double,
    val longitude: Double,
    val country: String? = null,
    val accuracyMeters: Double? = null,
    val fixEpochSeconds: Long? = null,
)

internal data class DeviceSnapshot(
    val os: String,
    val osVersion: String,
    val make: String,
    val model: String,
    val screenWidth: Int,
    val screenHeight: Int,
    val pxRatio: Float,
    val language: String?,
    val userAgent: String?,
    val isTablet: Boolean,
)

internal data class AppSnapshot(
    val bundle: String?,
    val name: String?,
    val version: String?,
)

internal data class AdvertisingSnapshot(
    val ifa: String?,
    val limitAdTracking: Boolean,
    /** iOS only: `ATTrackingManager.trackingAuthorizationStatus`, sent as `device.ext.atts`. */
    val attStatus: Int? = null,
    /** iOS only: `identifierForVendor`, sent as `device.ext.ifv`. */
    val ifv: String? = null,
)

/** Reads the IAB keys a CMP writes (SharedPreferences on Android, NSUserDefaults on iOS). */
internal interface KeyValueStore {
    fun getString(key: String): String?
    fun getInt(key: String): Int?

    /** Null removes the key. Only the SDK's own keys are written. */
    fun putString(key: String, value: String?)
}

internal class HttpRequest(
    val url: String,
    val method: String,
    val headers: Map<String, String>,
    val body: String?,
    val timeoutMillis: Long,
)

internal class HttpResponse(val statusCode: Int, val body: String)

internal interface HttpTransport {
    /** Throws [HttpTimeoutException] or [HttpNetworkException]; any status code is a normal response. */
    suspend fun execute(request: HttpRequest): HttpResponse
}

internal class HttpTimeoutException(message: String) : Exception(message)
internal class HttpNetworkException(message: String, cause: Throwable? = null) : Exception(message, cause)

internal expect fun createPlatformServices(context: Any?): PlatformServices?

/** The real network stack of the platform (HttpURLConnection / NSURLSession). */
internal expect fun defaultHttpTransport(): HttpTransport

internal expect fun platformLog(level: LogLevel, tag: String, message: String)

internal object PrebidLog {
    fun log(level: LogLevel, tag: String, message: String) {
        if (level.priority >= PrebidMobile.logLevel.priority && PrebidMobile.logLevel != LogLevel.NONE) {
            val logger = PrebidMobile.customLogger
            if (logger != null) logger.log(level, "PrebidMobile/$tag", message) else platformLog(level, "PrebidMobile/$tag", message)
        }
    }

    fun debug(tag: String, message: String) = log(LogLevel.DEBUG, tag, message)
    fun info(tag: String, message: String) = log(LogLevel.INFO, tag, message)
    fun warn(tag: String, message: String) = log(LogLevel.WARN, tag, message)
    fun error(tag: String, message: String) = log(LogLevel.ERROR, tag, message)
}

/**
 * True for an object made outside Kotlin (a Swift or Objective-C class implementing a Kotlin interface). Such an
 * object has only the interface's exported members: calling a default method hidden from Objective-C on it would crash.
 */
internal expect fun Any.isForeignObject(): Boolean

/**
 * Calls the method without arguments [selector] names on a foreign object, when its class has one: how an optional
 * Objective-C protocol method (iOS `ExtendedIdProvider.onRegister`) is reached. Nothing on Android.
 */
internal expect fun Any.callForeignMethod(selector: String)

/** True on iOS: for the few defaults where the two native SDKs differ and each platform keeps its own. */
internal expect val platformIsIos: Boolean
