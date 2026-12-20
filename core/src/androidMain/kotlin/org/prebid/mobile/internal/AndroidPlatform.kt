package org.prebid.mobile.internal

import org.prebid.mobile.internal.measurement.AndroidOpenMeasurement
import org.prebid.mobile.internal.measurement.OpenMeasurement

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.webkit.WebSettings
import android.webkit.WebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.prebid.mobile.LogLevel
import org.prebid.mobile.TargetingApplier
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.Locale
import java.util.concurrent.locks.ReentrantLock

internal actual fun createPlatformServices(context: Any?): PlatformServices? =
    (context as? Context)?.let { AndroidPlatformServices(it.applicationContext ?: it) }

internal actual fun defaultHttpTransport(): HttpTransport = UrlConnectionTransport

internal actual fun platformLog(level: LogLevel, tag: String, message: String) {
    val priority = when (level) {
        LogLevel.VERBOSE -> Log.VERBOSE
        LogLevel.DEBUG -> Log.DEBUG
        LogLevel.INFO -> Log.INFO
        LogLevel.WARN -> Log.WARN
        LogLevel.ERROR -> Log.ERROR
        LogLevel.NONE -> return
    }
    Log.println(priority, tag, message)
}

internal actual class SimpleLock actual constructor() {
    private val lock = ReentrantLock()
    actual fun lock() = lock.lock()
    actual fun unlock() = lock.unlock()
}

internal class AndroidPlatformServices(private val context: Context) : PlatformServices {
    override val http: HttpTransport = UrlConnectionTransport
    override val storage: KeyValueStore = SharedPreferencesStore(context)
    override val views: ViewInspector = AndroidViewInspector(context.applicationContext ?: context)
    override val measurement: OpenMeasurement = AndroidOpenMeasurement(context.applicationContext ?: context)

    private val userAgent = WebViewUserAgent(
        store = storage,
        engine = ::webViewEngine,
        mayStore = { UserConsent(storage).canAccessDeviceData() },
        load = { runCatching { WebSettings.getDefaultUserAgent(context) }.getOrNull() },
    )

    /** What the user agent depends on; null before Android 8, which can't name the WebView package. */
    private fun webViewEngine(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val webView = runCatching { WebView.getCurrentWebViewPackage() }.getOrNull() ?: return null
        return "${webView.packageName}/${webView.versionName}/${Build.FINGERPRINT}"
    }

    override suspend fun warmUp() = withContext(Dispatchers.IO) { userAgent.loadNow() }

    /** Never waits on the main thread: WebView may need that thread to start. */
    override suspend fun prepareDevice() {
        if (!userAgent.isLoaded) withContext(Dispatchers.IO) { if (!userAgent.isReady) userAgent.loadNow() }
    }

    @Volatile
    private var cachedAdvertising: AdvertisingSnapshot? = null
    private val advertisingMutex = Mutex()

    override suspend fun preloadAdvertising() { advertising() }

    override fun device(): DeviceSnapshot {
        val metrics = context.resources.displayMetrics
        val config = context.resources.configuration
        return DeviceSnapshot(
            os = "Android",
            osVersion = Build.VERSION.RELEASE ?: "",
            make = Build.MANUFACTURER ?: "",
            model = Build.MODEL ?: "",
            screenWidth = metrics.widthPixels,
            screenHeight = metrics.heightPixels,
            pxRatio = metrics.density,
            language = Locale.getDefault().language,
            userAgent = userAgent.value,
            isTablet = (config.screenLayout and Configuration.SCREENLAYOUT_SIZE_MASK) >= Configuration.SCREENLAYOUT_SIZE_LARGE,
        )
    }

    override fun app(): AppSnapshot {
        val pm = context.packageManager
        val info = runCatching { pm.getPackageInfo(context.packageName, 0) }.getOrNull()
        return AppSnapshot(
            bundle = context.packageName,
            name = runCatching { context.applicationInfo.loadLabel(pm).toString() }.getOrNull(),
            version = info?.versionName,
        )
    }

    @SuppressLint("MissingPermission")
    override fun location(): GeoSnapshot? {
        val granted = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            .any { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        if (!granted) return null
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        // The most recent fix of any provider; the SDK never starts location updates itself.
        val best = runCatching { manager.getProviders(true) }.getOrDefault(emptyList())
            .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time } ?: return null
        return GeoSnapshot(
            best.latitude, best.longitude, country(),
            accuracyMeters = best.accuracy.toDouble().takeIf { best.hasAccuracy() },
            fixEpochSeconds = best.time / 1000,
        )
    }

    /** SIM, then network, then locale country, as prebid-mobile-android: an alpha-2 code, or null. */
    private fun country(): String? {
        val telephony = runCatching { context.getSystemService(Context.TELEPHONY_SERVICE) as? android.telephony.TelephonyManager }.getOrNull()
        return listOf(
            { telephony?.simCountryIso },
            { telephony?.networkCountryIso },
            { java.util.Locale.getDefault().country },
        ).firstNotNullOfOrNull { source -> runCatching(source).getOrNull()?.takeIf { it.isNotBlank() }?.uppercase() }
    }

    /** Google Play Services is optional: it is called by reflection, as prebid-mobile-android does. */
    override suspend fun advertising(): AdvertisingSnapshot =
        cachedAdvertising ?: advertisingMutex.withLock { cachedAdvertising ?: readAdvertising().also { cachedAdvertising = it } }

    private suspend fun readAdvertising(): AdvertisingSnapshot =
        withContext(Dispatchers.IO) {
            try {
                val client = Class.forName("com.google.android.gms.ads.identifier.AdvertisingIdClient")
                val info = client.getMethod("getAdvertisingIdInfo", Context::class.java).invoke(null, context)
                val id = info?.javaClass?.getMethod("getId")?.invoke(info) as? String
                val lat = info?.javaClass?.getMethod("isLimitAdTrackingEnabled")?.invoke(info) as? Boolean ?: false
                AdvertisingSnapshot(ifa = id, limitAdTracking = lat)
            } catch (e: ClassNotFoundException) {
                PrebidLog.debug("Platform", "play-services-ads-identifier is not in the app: no advertising id")
                AdvertisingSnapshot(null, false)
            } catch (e: Throwable) {
                PrebidLog.warn("Platform", "Failed to get the advertising id: ${e.javaClass.simpleName}")
                AdvertisingSnapshot(null, false)
            }
        }
}

/** The default SharedPreferences, where IAB TCF/USP/GPP CMPs write. */
private class SharedPreferencesStore(context: Context) : KeyValueStore {
    private val prefs = context.getSharedPreferences("${context.packageName}_preferences", Context.MODE_PRIVATE)

    override fun getString(key: String): String? = when (val value = prefs.all[key]) {
        null -> null
        is String -> value
        else -> value.toString()
    }

    override fun putString(key: String, value: String?) {
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    }

    override fun getInt(key: String): Int? = when (val value = prefs.all[key]) {
        is Int -> value
        is Long -> value.toInt()
        is String -> value.toIntOrNull()
        else -> null
    }
}

private object UrlConnectionTransport : HttpTransport {
    override suspend fun execute(request: HttpRequest): HttpResponse = withContext(Dispatchers.IO) {
        val connection = try {
            URL(request.url).openConnection() as HttpURLConnection
        } catch (e: Exception) {
            throw HttpNetworkException("Invalid URL: ${request.url}", e)
        }
        try {
            connection.requestMethod = request.method
            connection.connectTimeout = request.timeoutMillis.toInt()
            connection.readTimeout = request.timeoutMillis.toInt()
            connection.instanceFollowRedirects = true
            request.headers.forEach { (k, v) -> connection.setRequestProperty(k, v) }
            request.body?.let { body ->
                connection.doOutput = true
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code >= 400) connection.errorStream else connection.inputStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            HttpResponse(code, body)
        } catch (e: SocketTimeoutException) {
            throw HttpTimeoutException(e.message ?: "Socket timeout")
        } catch (e: IOException) {
            throw HttpNetworkException(e.message ?: e.javaClass.simpleName, e)
        } finally {
            connection.disconnect()
        }
    }
}

internal actual fun platformTargetingAppliers(): List<TargetingApplier> =
    listOf(AdManagerRequestApplier, AdManagerBuilderApplier, NextGenBuilderApplier, BundleApplier, MaxNativeAdLoaderApplier)

private const val MAX_NATIVE_AD_LOADER = "com.applovin.mediation.nativeAds.MaxNativeAdLoader"

/** The local extras the MAX Prebid adapter reads (Android `Util.APPLOVIN_MAX_*_KEY`). */
internal const val MAX_EXTRA_RESPONSE_ID = "PrebidMaxMediationAdapterExtraResponseId"
internal const val MAX_EXTRA_KEYWORDS = "PrebidMaxMediationAdapterExtraKeywordsId"

private fun Any.setMaxLocalExtra(key: String, value: Any?) {
    runCatching {
        javaClass.getMethod("setLocalExtraParameter", String::class.java, Any::class.java).invoke(this, key, value)
    }.onFailure { PrebidLog.error("TargetingApplier", "Can't call setLocalExtraParameter on ${javaClass.name}") }
}

/** AppLovin's `MaxNativeAdLoader`: the keywords go into a local extra, as a HashMap. */
private object MaxNativeAdLoaderApplier : TargetingApplier {
    override fun supports(adObject: Any) = adObject.isInstanceOf(MAX_NATIVE_AD_LOADER)

    override fun apply(adObject: Any, keywords: Map<String, String>?, previousKeys: Set<String>) {
        adObject.setMaxLocalExtra(MAX_EXTRA_KEYWORDS, keywords?.let { HashMap(it) })
    }
}

internal actual fun saveNativeCacheId(adObject: Any, cacheId: String) {
    when {
        adObject is Bundle -> adObject.putString(org.prebid.mobile.NativeAdUnit.BUNDLE_KEY_CACHE_ID, cacheId)
        adObject.isInstanceOf(MAX_NATIVE_AD_LOADER) -> adObject.setMaxLocalExtra(MAX_EXTRA_RESPONSE_ID, cacheId)
        adObject.isInstanceOf(NEXT_GEN_REQUEST_BUILDER) -> adObject.putNextGenTargeting(BidFetcher.KEY_LOCAL_CACHE_ID, cacheId)
    }
}

private const val AD_MANAGER_REQUEST = "com.google.android.gms.ads.admanager.AdManagerAdRequest"
private const val AD_MANAGER_REQUEST_BUILDER = "com.google.android.gms.ads.admanager.AdManagerAdRequest\$Builder"

private fun Any.isInstanceOf(className: String): Boolean =
    runCatching { Class.forName(className).isInstance(this) }.getOrDefault(false)

private fun Bundle.replace(keywords: Map<String, String>?, previousKeys: Set<String>) {
    previousKeys.forEach { remove(it) }
    keywords?.forEach { (k, v) -> putString(k, v) }
}

/** `AdManagerAdRequest.getCustomTargeting()` returns the request's own Bundle, so it is changed in place. */
private object AdManagerRequestApplier : TargetingApplier {
    override fun supports(adObject: Any) = adObject.isInstanceOf(AD_MANAGER_REQUEST)

    override fun apply(adObject: Any, keywords: Map<String, String>?, previousKeys: Set<String>) {
        val bundle = adObject.javaClass.getMethod("getCustomTargeting").invoke(adObject) as? Bundle ?: return
        bundle.replace(keywords, previousKeys)
    }
}

/** The builder has no getter: stale keys are removed through a built request, which shares its Bundle. */
private object AdManagerBuilderApplier : TargetingApplier {
    override fun supports(adObject: Any) = adObject.isInstanceOf(AD_MANAGER_REQUEST_BUILDER)

    override fun apply(adObject: Any, keywords: Map<String, String>?, previousKeys: Set<String>) {
        val built = runCatching { adObject.javaClass.getMethod("build").invoke(adObject) }.getOrNull()
        (built?.javaClass?.getMethod("getCustomTargeting")?.invoke(built) as? Bundle)?.let { bundle ->
            previousKeys.forEach { bundle.remove(it) }
        }
        val add = adObject.javaClass.getMethod("addCustomTargeting", String::class.java, String::class.java)
        keywords?.forEach { (k, v) -> add.invoke(adObject, k, v) }
    }
}

/** Every request builder of the GMA Next-Gen SDK (`BannerAdRequest.Builder`, `AdRequest.Builder`, `NativeAdRequest.Builder`…). */
private const val NEXT_GEN_REQUEST_BUILDER = "com.google.android.libraries.ads.mobile.sdk.common.BaseAdRequestBuilder"

private fun Any.putNextGenTargeting(key: String, value: String) {
    runCatching {
        javaClass.getMethod("putCustomTargeting", String::class.java, String::class.java).invoke(this, key, value)
    }.onFailure { PrebidLog.error("TargetingApplier", "Can't call putCustomTargeting on ${javaClass.name}") }
}

/**
 * The GMA Next-Gen SDK's request builders, as Android's `Util.handleNextGenSdkTargeting`: the keywords are put on
 * the builder. It has no way to read or remove targeting, so a key of an earlier auction stays until the app makes a
 * new builder, as natively.
 */
private object NextGenBuilderApplier : TargetingApplier {
    override fun supports(adObject: Any) = adObject.isInstanceOf(NEXT_GEN_REQUEST_BUILDER)

    override fun apply(adObject: Any, keywords: Map<String, String>?, previousKeys: Set<String>) {
        keywords?.forEach { (k, v) -> adObject.putNextGenTargeting(k, v) }
    }
}

private object BundleApplier : TargetingApplier {
    override fun supports(adObject: Any) = adObject is Bundle

    override fun apply(adObject: Any, keywords: Map<String, String>?, previousKeys: Set<String>) {
        (adObject as Bundle).replace(keywords, previousKeys)
    }
}

internal actual fun Any.isForeignObject(): Boolean = false

internal actual fun Any.callForeignMethod(selector: String) {}

internal actual val platformIsIos: Boolean = false
