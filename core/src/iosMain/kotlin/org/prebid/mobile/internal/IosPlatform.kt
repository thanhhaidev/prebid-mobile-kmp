@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package org.prebid.mobile.internal

import org.prebid.mobile.internal.measurement.IosOpenMeasurement
import org.prebid.mobile.internal.measurement.OpenMeasurement
import org.prebid.mobile.internal.skadn.IosStoreKit
import org.prebid.mobile.internal.skadn.StoreKitBridge

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.useContents
import kotlinx.coroutines.suspendCancellableCoroutine
import org.prebid.mobile.LogLevel
import org.prebid.mobile.TargetingApplier
import platform.AdSupport.ASIdentifierManager
import platform.AppTrackingTransparency.ATTrackingManager
import platform.CoreLocation.CLLocationManager
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedAlways
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedWhenInUse
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSLocale
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.countryCode
import platform.Foundation.currentLocale
import platform.Foundation.NSLog
import platform.Foundation.NSMutableDictionary
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSNumber
import platform.Foundation.NSRecursiveLock
import platform.Foundation.NSSelectorFromString
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLErrorDomain
import platform.Foundation.NSURLErrorTimedOut
import platform.Foundation.NSURLSession
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDefaults
import platform.Foundation.create
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.dataUsingEncoding
import platform.Foundation.preferredLanguages
import platform.Foundation.setHTTPBody
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue
import platform.Foundation.valueForKey
import platform.UIKit.UIDevice
import platform.UIKit.UIScreen
import platform.UIKit.UIUserInterfaceIdiomPad
import platform.darwin.NSObject
import platform.posix.uname
import platform.posix.utsname
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal actual fun createPlatformServices(context: Any?): PlatformServices? = IosPlatformServices.create()

internal actual fun defaultHttpTransport(): HttpTransport = UrlSessionTransport

internal actual fun platformLog(level: LogLevel, tag: String, message: String) {
    // Formatted here: Kotlin strings passed as NSLog varargs are not bridged to NSString for %@.
    val line = "[${level.name}] $tag: $message"
    NSLog(line.replace("%", "%%"))
    org.prebid.mobile.PrebidLogFile.write(line)
}

internal actual class SimpleLock actual constructor() {
    private val lock = NSRecursiveLock()
    actual fun lock() = lock.lock()
    actual fun unlock() = lock.unlock()
}

internal class IosPlatformServices private constructor(
    private val screenWidth: Int,
    private val screenHeight: Int,
    private val scale: Float,
    private val isPad: Boolean,
    private val osVersion: String,
    private val locationManager: CLLocationManager,
) : PlatformServices {
    override val http: HttpTransport = UrlSessionTransport
    override val storage: KeyValueStore = UserDefaultsStore
    override val views: ViewInspector = IosViewInspector
    override val measurement: OpenMeasurement = IosOpenMeasurement
    override val storeKit: StoreKitBridge = IosStoreKit

    companion object {
        /** UIKit values are read here, on the caller's thread (the main thread in apps), not during fetches. */
        fun create(): IosPlatformServices {
            val screen = UIScreen.mainScreen
            val (w, h) = screen.nativeBounds.useContents { size.width.toInt() to size.height.toInt() }
            val device = UIDevice.currentDevice
            return IosPlatformServices(
                screenWidth = w,
                screenHeight = h,
                scale = screen.scale.toFloat(),
                isPad = device.userInterfaceIdiom == UIUserInterfaceIdiomPad,
                osVersion = device.systemVersion,
                // Made here, on the main thread, as CoreLocation requires. Only read, never started.
                locationManager = CLLocationManager(),
            )
        }
    }

    private val hardwareModel: String by lazy {
        memScoped {
            val info = alloc<utsname>()
            uname(info.ptr)
            info.machine.toKString()
        }
    }

    /** What a WKWebView reports, without creating one (it must be made on the main thread). */
    private val userAgent: String by lazy {
        val device = if (isPad) "iPad; CPU OS" else "iPhone; CPU iPhone OS"
        "Mozilla/5.0 ($device ${osVersion.replace('.', '_')} like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148"
    }

    override fun device(): DeviceSnapshot = DeviceSnapshot(
        os = "iOS",
        osVersion = osVersion,
        make = "Apple",
        model = hardwareModel,
        screenWidth = screenWidth,
        screenHeight = screenHeight,
        pxRatio = scale,
        language = (NSLocale.preferredLanguages.firstOrNull() as? String)?.substringBefore('-'),
        userAgent = userAgent,
        isTablet = isPad,
    )

    override fun app(): AppSnapshot {
        val bundle = NSBundle.mainBundle
        val info = bundle.infoDictionary
        return AppSnapshot(
            bundle = bundle.bundleIdentifier,
            name = (info?.get("CFBundleDisplayName") ?: info?.get("CFBundleName")) as? String,
            version = info?.get("CFBundleShortVersionString") as? String,
        )
    }

    override fun skAdNetwork(): SkAdNetworkSnapshot? {
        val items = NSBundle.mainBundle.infoDictionary?.get("SKAdNetworkItems") as? List<*> ?: return null
        val ids = items.mapNotNull { (it as? Map<*, *>)?.get("SKAdNetworkIdentifier") as? String }
        return SkAdNetworkSnapshot(ids, skAdNetworkVersions(osVersion))
    }

    override fun location(): GeoSnapshot? {
        val status = locationManager.authorizationStatus
        if (status != kCLAuthorizationStatusAuthorizedAlways && status != kCLAuthorizationStatusAuthorizedWhenInUse) return null
        val location = locationManager.location ?: return null
        val country = NSLocale.currentLocale.countryCode
        // A negative horizontal accuracy marks an invalid one.
        val accuracy = location.horizontalAccuracy.takeIf { it >= 0 }
        val fix = location.timestamp.timeIntervalSince1970.toLong()
        return location.coordinate.useContents { GeoSnapshot(latitude, longitude, country, accuracy, fix) }
    }

    override suspend fun advertising(): AdvertisingSnapshot {
        // ATTrackingManagerAuthorizationStatus: 0 not determined, 1 restricted, 2 denied, 3 authorized.
        val status = ATTrackingManager.trackingAuthorizationStatus.toInt()
        val authorized = status == 3
        return AdvertisingSnapshot(
            ifa = if (authorized) ASIdentifierManager.sharedManager().advertisingIdentifier.UUIDString else null,
            limitAdTracking = !authorized,
            attStatus = status,
            ifv = UIDevice.currentDevice.identifierForVendor?.UUIDString,
        )
    }
}

private object UserDefaultsStore : KeyValueStore {
    private val defaults get() = NSUserDefaults.standardUserDefaults

    override fun getString(key: String): String? = when (val value = defaults.objectForKey(key)) {
        null -> null
        is String -> value
        is NSNumber -> value.stringValue
        else -> value.toString()
    }

    override fun putString(key: String, value: String?) {
        if (value == null) defaults.removeObjectForKey(key) else defaults.setObject(value, forKey = key)
    }

    override fun getInt(key: String): Int? = when (val value = defaults.objectForKey(key)) {
        is NSNumber -> value.intValue
        is String -> value.toIntOrNull()
        else -> null
    }
}

private object UrlSessionTransport : HttpTransport {
    override suspend fun execute(request: HttpRequest): HttpResponse = suspendCancellableCoroutine { cont ->
        val url = NSURL.URLWithString(request.url)
        if (url == null) {
            cont.resumeWithException(HttpNetworkException("Invalid URL: ${request.url}"))
            return@suspendCancellableCoroutine
        }
        val urlRequest = NSMutableURLRequest.requestWithURL(url).apply {
            setHTTPMethod(request.method)
            setTimeoutInterval(request.timeoutMillis / 1000.0)
            request.headers.forEach { (k, v) -> setValue(v, forHTTPHeaderField = k) }
            request.body?.let { setHTTPBody(it.toNSData()) }
        }
        val task = NSURLSession.sharedSession.dataTaskWithRequest(urlRequest) { data, response, error ->
            when {
                error != null -> {
                    val timedOut = error.domain == NSURLErrorDomain && error.code == NSURLErrorTimedOut
                    cont.resumeWithException(
                        if (timedOut) HttpTimeoutException(error.localizedDescription) else HttpNetworkException(error.localizedDescription),
                    )
                }
                else -> {
                    val status = (response as? NSHTTPURLResponse)?.statusCode?.toInt() ?: 0
                    val body = data?.let { NSString.create(data = it, encoding = NSUTF8StringEncoding)?.toString() } ?: ""
                    cont.resume(HttpResponse(status, body))
                }
            }
        }
        cont.invokeOnCancellation { task.cancel() }
        task.resume()
    }
}

private fun String.ns(): NSString = NSString.create(string = this)

private fun String.toNSData(): NSData = ns().dataUsingEncoding(NSUTF8StringEncoding)!!

internal actual fun platformTargetingAppliers(): List<TargetingApplier> = listOf(DictionaryApplier, GamRequestApplier)

private object DictionaryApplier : TargetingApplier {
    override fun supports(adObject: Any): Boolean = adObject is NSMutableDictionary

    override fun apply(adObject: Any, keywords: Map<String, String>?, previousKeys: Set<String>) {
        val dict = adObject as NSMutableDictionary
        previousKeys.forEach { dict.removeObjectForKey(it) }
        keywords?.forEach { (k, v) -> dict.setObject(v, forKey = k.ns()) }
    }
}

/**
 * `GAMRequest` (GoogleMobileAds) through key-value coding, so the SDK does not link GoogleMobileAds:
 * any object with a `customTargeting` dictionary property works.
 */
private object GamRequestApplier : TargetingApplier {
    override fun supports(adObject: Any): Boolean =
        adObject is NSObject && adObject.respondsToSelector(NSSelectorFromString("setCustomTargeting:"))

    override fun apply(adObject: Any, keywords: Map<String, String>?, previousKeys: Set<String>) {
        val obj = adObject as NSObject
        val current = obj.valueForKey("customTargeting") as? Map<*, *>
        val merged = NSMutableDictionary()
        current?.forEach { (k, v) ->
            if (k is String && k !in previousKeys && v != null) merged.setObject(v, forKey = k.ns())
        }
        keywords?.forEach { (k, v) -> merged.setObject(v, forKey = k.ns()) }
        obj.setValue(merged, forKey = "customTargeting")
    }
}

/** SKAdNetwork versions available on [osVersion], as iOS `ORTBImpExtSkadn` lists them. */
internal fun skAdNetworkVersions(osVersion: String): List<String> {
    val parts = osVersion.split('.').map { it.toIntOrNull() ?: 0 }
    fun atLeast(major: Int, minor: Int): Boolean {
        val m = parts.getOrElse(0) { 0 }
        return m > major || (m == major && parts.getOrElse(1) { 0 } >= minor)
    }
    return buildList {
        if (atLeast(14, 5)) add("2.2")
        if (atLeast(14, 6)) add("3.0")
        if (atLeast(16, 2)) add("4.0")
    }
}

// iOS mediation SDKs get the cache id through the PrebidMediationDelegate.
internal actual fun saveNativeCacheId(adObject: Any, cacheId: String) {}

// Every Kotlin object is an NSObject here, so the class tells them apart: an Objective-C or Swift class has a name but
// no Kotlin qualified name; an anonymous or local Kotlin class has no name, or a `$` in its runtime name.
internal actual fun Any.isForeignObject(): Boolean {
    val type = this::class
    return type.qualifiedName == null && type.simpleName != null && '$' !in type.toString()
}

internal actual fun Any.callForeignMethod(selector: String) {
    val target = this as? platform.darwin.NSObject ?: return
    val sel = platform.Foundation.NSSelectorFromString(selector)
    if (target.respondsToSelector(sel)) target.performSelector(sel)
}

internal actual val platformIsIos: Boolean = true
