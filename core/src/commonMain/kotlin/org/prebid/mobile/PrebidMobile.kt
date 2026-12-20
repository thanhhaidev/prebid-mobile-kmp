@file:OptIn(ExperimentalObjCRefinement::class)

package org.prebid.mobile

import org.prebid.mobile.internal.rendering.CreativeTimeouts

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.prebid.mobile.internal.HttpRequest
import org.prebid.mobile.internal.PlatformServices
import org.prebid.mobile.internal.platformIsIos
import org.prebid.mobile.internal.PrebidLog
import org.prebid.mobile.internal.UserConsent
import org.prebid.mobile.internal.createPlatformServices
import kotlin.concurrent.Volatile
import kotlin.experimental.ExperimentalObjCRefinement
import kotlin.jvm.JvmStatic
import kotlin.native.HiddenFromObjC

/** Android: `android.content.Context`. iOS: never instantiated, pass `nil`. */
public expect abstract class PlatformContext

public fun interface PrebidEventDelegate {
    /** [request] and [response] are the JSON of an auction that got an answer from Prebid Server. */
    public fun onBidResponse(request: String, response: String)
}

public fun interface SdkInitializationListener {
    public fun onInitializationComplete(status: InitializationStatus)
}

/**
 * SDK-wide configuration. Kotlin/Java: `PrebidMobile.prebidServerAccountId = ...`.
 * Swift: `PrebidMobile.shared.prebidServerAccountId = ...`.
 */
@kotlin.native.ObjCName("Prebid", "PrebidMobile", exact = true)
public object PrebidMobile {
    public const val NATIVE_VERSION: String = "1.2"
    public const val AUTO_REFRESH_DELAY_MIN_SECONDS: Int = 30
    public const val AUTO_REFRESH_DELAY_MAX_SECONDS: Int = 120
    public const val DEFAULT_TIMEOUT_MILLIS: Int = 2_000
    public const val DEFAULT_CREATIVE_FACTORY_TIMEOUT_MILLIS: Int = 6_000
    public const val DEFAULT_CREATIVE_FACTORY_TIMEOUT_PRE_RENDER_MILLIS: Int = 30_000

    /** Prebid Mobile KMP's version, e.g. `1.0.0`. Semantic versioning, independent of the native SDKs'. */
    @JvmStatic
    public val sdkVersion: String get() = BuildInfo.SDK_VERSION

    /**
     * The native Prebid Mobile release this SDK matches feature for feature, e.g. `3.5.0`. Bid requests report it
     * (`displaymanagerver`, `app.ext.prebid.version`, the `PrebidRenderer` version): Prebid Server reads them as a
     * Prebid Mobile version.
     */
    @JvmStatic
    public val prebidMobileVersion: String get() = BuildInfo.PREBID_MOBILE_VERSION

    @JvmStatic
    public var prebidServerAccountId: String = ""

    /** Stored request used for `ext.prebid.storedrequest.id` instead of the account id, when set. */
    @JvmStatic
    public var auctionSettingsId: String? = null

    /** Full auction URL, e.g. `https://prebid-server.example.com/openrtb2/auction`. */
    @JvmStatic
    public var prebidServerHost: String = ""

    /** Android `setPrebidServerHost(Host)`: the URL of [host]. */
    @HiddenFromObjC
    @JvmStatic
    public fun setPrebidServerHost(host: Host) { prebidServerHost = host.hostUrl }

    /** Registers [plugin] for [capability] (renderers, extended ID providers), as prebid-mobile-android 3.5. */
    @JvmStatic
    public fun <P : Any> registerPlugin(plugin: P, capability: org.prebid.mobile.api.plugin.PluginCapability<P>) {
        capability.getRegistry().add(plugin)
    }

    @JvmStatic
    public fun <P : Any> unregisterPlugin(plugin: P, capability: org.prebid.mobile.api.plugin.PluginCapability<P>) {
        capability.getRegistry().remove(plugin)
    }

    @JvmStatic
    public fun <P : Any> containsPlugin(plugin: P, capability: org.prebid.mobile.api.plugin.PluginCapability<P>): Boolean =
        capability.getRegistry().contains(plugin)

    /** Status URL used by [initializeSdk]. By default derived from [prebidServerHost]. */
    @JvmStatic
    public var customStatusEndpoint: String? = null

    @JvmStatic
    public var shouldDisableStatusCheck: Boolean = false

    private var userTimeoutMillis: Int? = null

    /** Adjusted once from the server's `ext.tmaxrequest` unless [timeoutMillis] was set. */
    internal var dynamicTimeoutMillis: Int? = null

    /** Timeout of a whole bid request. Default 2000 ms, then what Prebid Server's `tmaxrequest` suggests. */
    @JvmStatic
    public var timeoutMillis: Int
        get() = userTimeoutMillis ?: dynamicTimeoutMillis ?: DEFAULT_TIMEOUT_MILLIS
        set(value) { userTimeoutMillis = value }

    internal val timeoutWasSetByPublisher: Boolean get() = userTimeoutMillis != null

    /** iOS `timeoutMillisDynamic`: the timeout taken from Prebid Server's `tmaxrequest`, once it is known. */
    @kotlin.native.HiddenFromObjC
    @JvmStatic
    public val timeoutMillisDynamic: Int? get() = dynamicTimeoutMillis

    /** iOS `timeoutUpdated`: true once the timeout was taken from Prebid Server's response. */
    @JvmStatic
    public val timeoutUpdated: Boolean get() = dynamicTimeoutMillis != null

    /** Sends the device's last known location in `device.geo` when the app has location permission. */
    @JvmStatic
    public var shareGeoLocation: Boolean = false

    /**
     * Sees every bid request and response, for logging or analytics. Called off the main thread. Swift: the
     * `PrebidMobile` module gives iOS's `PrebidEventDelegate` (`prebidBidRequestDidFinish(requestData:responseData:)`)
     * here; this one is `__kmpEventDelegate`.
     */
    @JvmStatic
    @OptIn(kotlin.experimental.ExperimentalObjCRefinement::class)
    @kotlin.native.ObjCName("kmpEventDelegate", swiftName = "eventDelegate")
    @kotlin.native.ShouldRefineInSwift
    public var eventDelegate: PrebidEventDelegate? = null

    /** Sends `test: 1` so Prebid Server returns debug info. */
    @JvmStatic
    public var pbsDebug: Boolean = false

    @JvmStatic
    public var storedAuctionResponse: String? = null

    @JvmStatic
    public var includeWinners: Boolean = false
    @JvmStatic
    public var includeBidderKeys: Boolean = false

    /** Drops bids without a successful Prebid Cache entry (original API only). */
    @JvmStatic
    public var filterOutUncachedBids: Boolean = false

    @JvmStatic
    public var eidsPlacement: EidsPlacement = EidsPlacement.COMPATIBLE

    /** Adds `id` to native request assets. */
    @JvmStatic
    public var shouldAssignNativeAssetID: Boolean = false

    @JvmStatic
    public var logLevel: LogLevel = LogLevel.INFO

    /** `device.geo.country`: alpha-2 (the default, as in prebid-mobile-android 3.5) or alpha-3, as OpenRTB asks. */
    @JvmStatic
    public var geoCountryFormat: GeoCountryFormat = GeoCountryFormat.ALPHA2

    /** Receives the SDK's log lines instead of Logcat / the console (Android `setCustomLogger`). */
    @JvmStatic
    public var customLogger: PrebidLogger? = null

    /**
     * Milliseconds a banner creative has to be fetched and prepared before its load fails. Default 6000. Prebid
     * Server's `sdkconfiguration.cftbanner` (see [creativeFactoryTimeoutPreRenderContent]) takes precedence. Swift:
     * a `TimeInterval` in seconds, as natively (the `PrebidMobile` module).
     */
    @JvmStatic
    // Its own selector: the `PrebidMobile` module's `creativeFactoryTimeout` takes the native one.
    @kotlin.native.ObjCName("kmpCreativeFactoryTimeout")
    @kotlin.native.ShouldRefineInSwift
    public var creativeFactoryTimeout: Int
        get() = serverCreativeTimeouts?.bannerMillis?.takeIf { it > 0 } ?: userCreativeFactoryTimeout
        set(value) { userCreativeFactoryTimeout = value }

    /** As [creativeFactoryTimeout], for interstitial, rewarded and video creatives. Default 30000; `cftprerender`. */
    @JvmStatic
    // Its own selector: the `PrebidMobile` module's `creativeFactoryTimeoutPreRenderContent` takes the native one.
    @kotlin.native.ObjCName("kmpCreativeFactoryTimeoutPreRenderContent")
    @kotlin.native.ShouldRefineInSwift
    public var creativeFactoryTimeoutPreRenderContent: Int
        get() = serverCreativeTimeouts?.preRenderMillis?.takeIf { it > 0 } ?: userCreativeFactoryTimeoutPreRender
        set(value) { userCreativeFactoryTimeoutPreRender = value }

    private var userCreativeFactoryTimeout: Int = DEFAULT_CREATIVE_FACTORY_TIMEOUT_MILLIS
    private var userCreativeFactoryTimeoutPreRender: Int = DEFAULT_CREATIVE_FACTORY_TIMEOUT_PRE_RENDER_MILLIS

    /** The creative timeouts of the last response that carried `sdkconfiguration` (Android `PBSConfig`). */
    internal var serverCreativeTimeouts: CreativeTimeouts? = null

    /**
     * Rendering API ad units also ask Prebid Server to cache their bids, and call the cache URL when the ad is shown,
     * for analytics set up on cache hits (Android `useCacheForReportingWithRenderingApi`).
     */
    @JvmStatic
    public var useCacheForReportingWithRenderingApi: Boolean = false

    private val storedBidResponsesMap = LinkedHashMap<String, String>()
    private val customHeadersMap = LinkedHashMap<String, String>()

    @JvmStatic
    public val storedBidResponses: Map<String, String> get() = storedBidResponsesMap.toMap()
    @JvmStatic
    public val customHeaders: Map<String, String> get() = customHeadersMap.toMap()

    @JvmStatic
    public fun addStoredBidResponse(bidder: String, responseId: String) {
        storedBidResponsesMap[bidder] = responseId
    }

    @JvmStatic
    public fun clearStoredBidResponses() {
        storedBidResponsesMap.clear()
    }

    @JvmStatic
    public fun addCustomHeader(name: String, value: String) {
        customHeadersMap[name] = value
    }

    @JvmStatic
    public fun clearCustomHeaders() {
        customHeadersMap.clear()
    }

    @Volatile
    internal var services: PlatformServices? = null

    /** Where callbacks run. The main thread outside tests. */
    internal var callbackDispatcher: CoroutineDispatcher = Dispatchers.Main

    internal val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @JvmStatic
    public val isSdkInitialized: Boolean get() = services != null

    /**
     * Sets the SDK up and, unless [shouldDisableStatusCheck], checks that Prebid Server is reachable.
     * [context] is the Android `Context`; on iOS pass `nil`.
     */
    @JvmStatic
    public fun initializeSdk(context: PlatformContext?, listener: SdkInitializationListener?) {
        val platform = createPlatformServices(context)
        if (platform == null) {
            PrebidLog.error("PrebidMobile", "Can't initialize the SDK: the platform context is missing")
            InitializationStatus.FAILED.description = "The platform context is missing"
            listener?.let { l -> scope.launch(callbackDispatcher) { l.onInitializationComplete(InitializationStatus.FAILED) } }
            return
        }
        scope.launch {
            val status = initialize(platform)
            listener?.let { withContext(callbackDispatcher) { it.onInitializationComplete(status) } }
        }
    }

    internal suspend fun initialize(platform: PlatformServices): InitializationStatus {
        services = platform
        // Their own coroutines: neither the status check nor the listener waits for them.
        scope.launch { platform.warmUp() }
        if (UserConsent(platform.storage).canAccessDeviceData()) scope.launch { platform.preloadAdvertising() }
        if (shouldDisableStatusCheck) {
            return if (platformIsIos) InitializationStatus.SERVER_STATUS_SKIPPED else InitializationStatus.SUCCEEDED
        }
        val statusUrl = customStatusEndpoint ?: prebidServerHost.takeIf { "/openrtb2/auction" in it }
            ?.replace("/openrtb2/auction", "/status")
        if (statusUrl == null) {
            PrebidLog.info(
                "PrebidMobile",
                "Can't build the /status endpoint from the host. Set PrebidMobile.customStatusEndpoint.",
            )
            return InitializationStatus.SUCCEEDED
        }
        return try {
            val response = platform.http.execute(
                HttpRequest(statusUrl, "GET", customHeadersMap.toMap(), null, timeoutMillis.toLong()),
            )
            if (response.statusCode in 200..299) {
                InitializationStatus.SUCCEEDED
            } else {
                PrebidLog.warn("PrebidMobile", "Server status is not ok! Status code: ${response.statusCode}")
                InitializationStatus.SERVER_STATUS_WARNING.also {
                    it.description = "Server status is not ok! Status code: ${response.statusCode}"
                }
            }
        } catch (e: Exception) {
            PrebidLog.warn("PrebidMobile", "Prebid Server is not responding: ${e.message}")
            InitializationStatus.SERVER_STATUS_WARNING.also { it.description = "Prebid Server is not responding: ${e.message}" }
        }
    }

    // region prebid-mobile-android names
    // The names and Java static calls of `org.prebid.mobile.PrebidMobile`, so code written for the Android SDK
    // compiles unchanged. Hidden from Swift: the `PrebidMobile` Swift module has the iOS names.

    /** Android `AUTO_REFRESH_DELAY_MIN`, in milliseconds. */
    @HiddenFromObjC public const val AUTO_REFRESH_DELAY_MIN: Int = AUTO_REFRESH_DELAY_MIN_SECONDS * 1_000

    /** Android `AUTO_REFRESH_DELAY_MAX`, in milliseconds. */
    @HiddenFromObjC public const val AUTO_REFRESH_DELAY_MAX: Int = AUTO_REFRESH_DELAY_MAX_SECONDS * 1_000
    @HiddenFromObjC public const val SCHEME_HTTPS: String = "https"
    @HiddenFromObjC public const val SCHEME_HTTP: String = "http"
    @HiddenFromObjC public const val SDK_NAME: String = "prebid-mobile-sdk-rendering"
    @HiddenFromObjC public const val MRAID_VERSION: String = "3.0"
    @HiddenFromObjC public const val OMSDK_VERSION: String = "1.4.1"

    /**
     * Android `SDK_VERSION`: the version bid requests and `MRAID_ENV` report, [prebidMobileVersion]. Prebid Mobile
     * KMP's own version is [sdkVersion].
     */
    @HiddenFromObjC public const val SDK_VERSION: String = BuildInfo.PREBID_MOBILE_VERSION

    /** The Google Mobile Ads version `prebid-mobile-kmp-gam-event-handlers` and `prebid-mobile-kmp-admob-adapters` are built and tested with. */
    @HiddenFromObjC public const val TESTED_GOOGLE_SDK_VERSION: String = "25.5.0"

    /** The GMA Next-Gen SDK version prebid-mobile-android 3.5.0 is tested with, for [checkGoogleMobileAdsNextGenCompatibility]. */
    @HiddenFromObjC public const val TESTED_GOOGLE_NEXT_GEN_SDK_VERSION: String = "1.2.1"

    /** Android `initializeSdk(context, serverURL, listener)`: sets [prebidServerHost] to [serverURL], then initializes. */
    @JvmStatic
    @HiddenFromObjC
    public fun initializeSdk(context: PlatformContext?, serverURL: String, listener: SdkInitializationListener?) {
        prebidServerHost = serverURL
        initializeSdk(context, listener)
    }

    @JvmStatic @HiddenFromObjC
    public fun setDisableStatusCheck(disableStatusCheck: Boolean) { shouldDisableStatusCheck = disableStatusCheck }

    @JvmStatic @HiddenFromObjC
    public fun assignNativeAssetID(assignNativeAssetID: Boolean) { shouldAssignNativeAssetID = assignNativeAssetID }

    @JvmStatic @HiddenFromObjC
    public fun setIncludeWinnersFlag(includeWinners: Boolean) { this.includeWinners = includeWinners }

    @JvmStatic @HiddenFromObjC
    public fun getIncludeWinnersFlag(): Boolean = includeWinners

    @JvmStatic @HiddenFromObjC
    public fun setIncludeBidderKeysFlag(includeBidderKeys: Boolean) { this.includeBidderKeys = includeBidderKeys }

    @JvmStatic @HiddenFromObjC
    public fun getIncludeBidderKeysFlag(): Boolean = includeBidderKeys

    /** Whether the app set [timeoutMillis] itself (then Prebid Server's `tmaxrequest` doesn't change it). */
    @JvmStatic @HiddenFromObjC
    public fun getTimeoutModified(): Boolean = timeoutWasSetByPublisher

    @JvmStatic @HiddenFromObjC
    public fun registerPluginRenderer(renderer: PrebidMobilePluginRenderer): Unit = PrebidMobilePluginRegister.registerPlugin(renderer)

    @JvmStatic @HiddenFromObjC
    public fun unregisterPluginRenderer(renderer: PrebidMobilePluginRenderer): Unit = PrebidMobilePluginRegister.unregisterPlugin(renderer)

    @JvmStatic @HiddenFromObjC
    public fun containsPluginRenderer(renderer: PrebidMobilePluginRenderer): Boolean = PrebidMobilePluginRegister.containsPlugin(renderer)

    /**
     * Logs an error when [googleAdsVersion] (`MobileAds.getVersion().toString()`) is older or newer than
     * [TESTED_GOOGLE_SDK_VERSION], as Android's `checkGoogleMobileAdsCompatibility` does.
     */
    @JvmStatic @HiddenFromObjC
    public fun checkGoogleMobileAdsCompatibility(googleAdsVersion: String) {
        checkCompatibility(googleAdsVersion, TESTED_GOOGLE_SDK_VERSION, "GMA SDK")
    }

    /** The same check for the GMA Next-Gen SDK's version, against [TESTED_GOOGLE_NEXT_GEN_SDK_VERSION]. */
    @JvmStatic @HiddenFromObjC
    public fun checkGoogleMobileAdsNextGenCompatibility(googleAdsNextGenVersion: String) {
        checkCompatibility(googleAdsNextGenVersion, TESTED_GOOGLE_NEXT_GEN_SDK_VERSION, "GMA Next-Gen SDK")
    }

    /** Compares major, minor and patch; a version without three parts counts as 0.0.0, as natively. */
    internal fun checkCompatibility(publisherVersion: String, testedVersion: String, sdkName: String): String? {
        fun parse(version: String): List<Int> =
            version.split('.').takeIf { it.size >= 3 }?.take(3)?.map { it.trim().toIntOrNull() ?: 0 } ?: listOf(0, 0, 0)
        val tested = parse(testedVersion)
        val publisher = parse(publisherVersion)
        val difference = tested.zip(publisher).map { (t, p) -> t.compareTo(p) }.firstOrNull { it != 0 } ?: 0
        val message = when {
            difference > 0 -> "You should update $sdkName version to $testedVersion version that was tested with " +
                "Prebid SDK (current version $publisherVersion)"
            difference < 0 -> "The current version of Prebid SDK is not validated with your version of $sdkName " +
                "$publisherVersion (Prebid SDK tested on $testedVersion). Please update the Prebid SDK or post a " +
                "ticket on the github."
            else -> return null
        }
        PrebidLog.error("PrebidMobile", message)
        return message
    }

    // endregion

    /** Restores every setting to its default. Mainly for tests. */
    internal fun resetForTesting() {
        prebidServerAccountId = ""
        auctionSettingsId = null
        prebidServerHost = ""
        customStatusEndpoint = null
        shouldDisableStatusCheck = false
        userTimeoutMillis = null
        dynamicTimeoutMillis = null
        shareGeoLocation = false
        eventDelegate = null
        pbsDebug = false
        storedAuctionResponse = null
        includeWinners = false
        includeBidderKeys = false
        filterOutUncachedBids = false
        eidsPlacement = EidsPlacement.COMPATIBLE
        shouldAssignNativeAssetID = false
        customLogger = null
        logLevel = LogLevel.INFO
        geoCountryFormat = GeoCountryFormat.ALPHA2
        userCreativeFactoryTimeout = DEFAULT_CREATIVE_FACTORY_TIMEOUT_MILLIS
        userCreativeFactoryTimeoutPreRender = DEFAULT_CREATIVE_FACTORY_TIMEOUT_PRE_RENDER_MILLIS
        serverCreativeTimeouts = null
        useCacheForReportingWithRenderingApi = false
        storedBidResponsesMap.clear()
        customHeadersMap.clear()
        services = null
    }
}
