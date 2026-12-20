package org.prebid.mobile.internal

import kotlinx.serialization.json.JsonObject
import org.prebid.mobile.internal.rendering.MraidEnvironment
import org.prebid.mobile.AdPosition
import org.prebid.mobile.AdSize
import org.prebid.mobile.BannerParameters
import org.prebid.mobile.ExternalUserId
import org.prebid.mobile.GeoCountryFormat
import org.prebid.mobile.NativeParameters
import org.prebid.mobile.PrebidMobile
import org.prebid.mobile.PrebidMobilePluginRegister
import org.prebid.mobile.internal.measurement.OmPartner
import org.prebid.mobile.Signals
import org.prebid.mobile.TargetingParams
import org.prebid.mobile.VideoParameters
import org.prebid.mobile.internal.video.SUPPORTED_VIDEO_MIME_TYPES
import org.prebid.mobile.internal.video.SUPPORTED_VIDEO_PROTOCOLS
import org.prebid.mobile.api.eid.eidJson
import org.prebid.mobile.collectExtendedIds
import kotlin.math.pow
import kotlin.math.round
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

internal enum class AdFormat { BANNER, INTERSTITIAL, VAST, NATIVE }

internal class AdUnitConfig(var configId: String, val adFormats: MutableSet<AdFormat>) {
    /** Names this ad unit to plugin renderers' event listeners (Android `AdUnitConfiguration.getFingerprint`). */
    val fingerprint: String = "$configId-${nextFingerprint()}"

    /** Random id of this ad unit in ad events; a mediation snapshot keeps it. */
    var eventUnitId: String = randomEventId()

    /** Random id of the latest auction, for ad events. */
    var auctionId: String? = null

    /** A mediation ad unit's, for ad events. */
    var isMediation: Boolean = false

    /** This ad unit's ad events. */
    val events: AdEventEmitter by lazy { AdEventEmitter(this) }
    val sizes: MutableSet<AdSize> = LinkedHashSet()
    var minSizePercentage: AdSize? = null

    /**
     * Display sizes an interstitial accepts (iOS `MediationInterstitialAdUnit.additionalSizes`), sent in
     * `imp.banner.format`. With them, [minSizePercentage] isn't sent, as on iOS.
     */
    val interstitialSizes: MutableList<AdSize> = mutableListOf()
    var isRewarded: Boolean = false
    var adPosition: AdPosition = AdPosition.UNDEFINED
    var videoPlacement: Signals.Placement? = null
    var bannerParameters: BannerParameters? = null
    var videoParameters: VideoParameters? = null
    var nativeParameters: NativeParameters? = null
    var gpid: String? = null
    var pbAdSlot: String? = null

    /** Longest video the ad unit accepts, in seconds (Android `maxVideoDuration`); longer VAST ads fail to load. */
    var maxVideoDurationSeconds: Int? = null
    var impOrtbConfig: String? = null
    var globalOrtbConfig: String? = null

    /** Set after each successful native fetch. */
    var lastNativeCacheId: String? = null

    /** iOS `supportSKOverlay`: asks for bids that can show the App Store overlay (`imp.ext.skadn.skoverlay`). */
    var supportSKOverlay: Boolean = false

    /** False for ad units the SDK renders itself (`BannerView`, `InterstitialRenderingAdUnit`). */
    var isOriginalAdUnit: Boolean = true

    fun isAdType(format: AdFormat): Boolean = format in adFormats
}

/** Everything about the device the request needs, gathered before building it. */
internal class RequestEnvironment(
    val device: DeviceSnapshot,
    val app: AppSnapshot,
    val advertising: AdvertisingSnapshot,
    val consent: UserConsent,
    val extendedIds: List<org.prebid.mobile.api.eid.ExtendedId> = emptyList(),
    val location: GeoSnapshot? = null,
    val skAdNetwork: SkAdNetworkSnapshot? = null,
) {
    companion object {
        suspend fun collect(services: PlatformServices): RequestEnvironment {
            val consent = UserConsent(services.storage)
            services.prepareDevice()
            return RequestEnvironment(
                device = services.device(),
                app = services.app(),
                advertising = runCatching { services.advertising() }.getOrElse { AdvertisingSnapshot(null, false) },
                consent = consent,
                extendedIds = collectExtendedIds(consent),
                location = if (PrebidMobile.shareGeoLocation) runCatching { services.location() }.getOrNull() else null,
                skAdNetwork = runCatching { services.skAdNetwork() }.getOrNull(),
            )
        }
    }
}

/**
 * Builds the OpenRTB 2.6 request sent to `/openrtb2/auction`, field for field like `BasicParameterBuilder`,
 * `AppInfoParameterBuilder`, `DeviceInfoParameterBuilder` and `UserConsentParameterBuilder` on Android
 * (the original API path).
 */
internal object BidRequestBuilder {
    const val DISPLAY_MANAGER = "prebid-mobile"

    /**
     * MRAID 1 (3), MRAID 2 (5), MRAID 3 (6) and OM SDK (7): what the SDK's web view supports, as both native SDKs.
     */
    val RENDERING_API_FRAMEWORKS = listOf(3, 5, 6, 7)
    private const val VIDEO_DELIVERY_DOWNLOAD = 3
    private const val VIDEO_LINEARITY_LINEAR = 1

    @OptIn(ExperimentalUuidApi::class)
    fun build(config: AdUnitConfig, env: RequestEnvironment, requestId: String = Uuid.random().toString()): JsonObject {
        val root = JsonBuilder()
        root["id"] = requestId
        root["imp"] = listOf(buildImp(config, requestId, env))
        buildApp(root.obj("app"), env)
        buildDevice(root.obj("device"), config, env)
        buildUser(root.obj("user"), env)
        buildRegs(root, env.consent)
        buildSource(root.obj("source"), requestId, config)
        root.obj("ext")["prebid"] = buildRequestExtPrebid(config)
        if (PrebidMobile.pbsDebug) root["test"] = 1

        var request = root.toJsonObject()
        request = OrtbMerger.merge(request, TargetingParams.globalOrtbConfig)
        request = OrtbMerger.merge(request, config.globalOrtbConfig)
        return placeEids(request, PrebidMobile.eidsPlacement)
    }

    private fun buildImp(config: AdUnitConfig, id: String, env: RequestEnvironment): JsonObject {
        val imp = JsonBuilder()
        imp["id"] = id
        imp["instl"] = if (config.isAdType(AdFormat.INTERSTITIAL)) 1 else 0
        // As the native SDKs: Android opens clicks in its own web view browser (0), iOS in Safari's view (1).
        imp["clickbrowser"] = if (platformIsIos) 1 else 0
        if (!config.isOriginalAdUnit) {
            imp["displaymanager"] = DISPLAY_MANAGER
            imp["displaymanagerver"] = PrebidMobile.prebidMobileVersion
        }
        // https creatives only: on iOS always, as App Transport Security wants and the iOS SDK asks; on Android not
        // for video, as the Android SDK.
        if (platformIsIos || !config.isAdType(AdFormat.VAST)) imp["secure"] = 1
        if (config.isRewarded) imp["rwdd"] = 1

        val ext = imp.obj("ext")
        ext["prebid"] = storedRequestObject(config.configId).toJsonObject().let { prebid ->
            if (config.isRewarded) JsonObject(prebid + ("is_rewarded_inventory" to 1.toJsonElement())) else prebid
        }
        ext["gpid"] = config.gpid
        config.pbAdSlot?.let { ext.obj("data")["pbadslot"] = it }
        skAdNetworkExt(env.skAdNetwork, config)?.let { ext["skadn"] = it }

        config.nativeParameters?.takeIf { config.isAdType(AdFormat.NATIVE) }?.let { native ->
            imp["native"] = native.toImpNativeJson(PrebidMobile.shouldAssignNativeAssetID)
        }
        if (config.isAdType(AdFormat.BANNER) || config.isAdType(AdFormat.INTERSTITIAL)) {
            imp["banner"] = buildBanner(config)
        }
        if (config.isAdType(AdFormat.VAST)) {
            imp["video"] = buildVideo(config)
        }
        return OrtbMerger.merge(imp.toJsonObject(), config.impOrtbConfig)
    }

    /** Like iOS `SKAdNetworksParameterBuilder`: only with both a `sourceapp` and ids in the Info.plist. */
    private fun skAdNetworkExt(skadn: SkAdNetworkSnapshot?, config: AdUnitConfig): Map<String, Any?>? {
        if (skadn == null || skadn.ids.isEmpty()) return null
        val sourceapp = TargetingParams.sourceapp?.takeIf { it.isNotEmpty() }
        if (sourceapp == null) {
            PrebidLog.error("Prebid", "Info.plist contains SKAdNetwork but sourceapp is nil!")
            return null
        }
        return buildMap {
            put("versions", skadn.versions)
            put("sourceapp", sourceapp)
            put("skadnetids", skadn.ids)
            // The interstitial can show the App Store overlay (`supportSKOverlay`).
            if (config.supportSKOverlay) put("skoverlay", 1)
        }
    }

    private fun buildBanner(config: AdUnitConfig): JsonObject = json {
        val params = config.bannerParameters
        val api = params?.api?.takeIf { it.isNotEmpty() }?.map { it.value }
            ?: RENDERING_API_FRAMEWORKS.takeUnless { config.isOriginalAdUnit }
        api?.let { this["api"] = it }
        val sizes = params?.adSizes?.takeIf { it.isNotEmpty() }
            ?: if (config.isAdType(AdFormat.BANNER)) config.sizes else config.interstitialSizes
        if (sizes.isNotEmpty()) this["format"] = sizes.map { mapOf("w" to it.width, "h" to it.height) }
        if (config.adPosition != AdPosition.UNDEFINED) this["pos"] = config.adPosition.value
    }

    private fun buildVideo(config: AdUnitConfig): JsonObject = json {
        if (config.adPosition != AdPosition.UNDEFINED) this["pos"] = config.adPosition.value
        val interstitial = config.isAdType(AdFormat.INTERSTITIAL)
        if (!config.isOriginalAdUnit) {
            // What the SDK's own player handles (Android BasicParameterBuilder); VideoParameters override it below.
            this["mimes"] = SUPPORTED_VIDEO_MIME_TYPES
            this["protocols"] = SUPPORTED_VIDEO_PROTOCOLS
            this["linearity"] = VIDEO_LINEARITY_LINEAR
            // 1: on completion or when closed by the user; 2: when leaving the viewport or closed by the user.
            this["playbackend"] = if (interstitial) 1 else 2
            this["placement"] = (config.videoPlacement ?: Signals.Placement.Interstitial).value
        }
        // Both APIs, as iOS; Android's original API leaves it out.
        if (interstitial) this["plcmt"] = Signals.Plcmt.Interstitial.value
        // Only what the publisher set: a null here must not remove a default.
        config.videoParameters?.let { p ->
            p.minDuration?.let { this["minduration"] = it }
            p.maxDuration?.let { this["maxduration"] = it }
            p.minBitrate?.let { this["minbitrate"] = it }
            p.maxBitrate?.let { this["maxbitrate"] = it }
            p.linearity?.let { this["linearity"] = it }
            p.placement?.let { this["placement"] = it.value }
            p.plcmt?.let { this["plcmt"] = it.value }
            p.startDelay?.let { this["startdelay"] = it.value }
            p.playbackMethod?.let { this["playbackmethod"] = it.map { m -> m.value } }
            p.api?.takeIf { it.isNotEmpty() }?.let { this["api"] = it.map { a -> a.value } }
            p.mimes?.takeIf { it.isNotEmpty() }?.let { this["mimes"] = it }
            p.protocols?.takeIf { it.isNotEmpty() }?.let { this["protocols"] = it.map { pr -> pr.value } }
            p.battr?.takeIf { it.isNotEmpty() }?.let { this["battr"] = it.map { b -> b.value } }
            p.skippable?.let { this["skip"] = if (it) 1 else 0 }
        }
        if (config.isOriginalAdUnit && config.videoParameters?.placement == null) {
            config.videoPlacement?.let { this["placement"] = it.value }
        }
        val size = config.videoParameters?.adSize ?: config.sizes.firstOrNull()
        if (size != null) {
            this["w"] = size.width
            this["h"] = size.height
        }
        this["delivery"] = listOf(VIDEO_DELIVERY_DOWNLOAD)
    }

    private fun buildApp(app: JsonBuilder, env: RequestEnvironment) {
        app.obj("publisher")["id"] = PrebidMobile.prebidServerAccountId
        env.app.name?.takeIf { it.isNotBlank() }?.let { app["name"] = it }
        env.app.version?.takeIf { it.isNotBlank() }?.let { app["ver"] = it }
        (TargetingParams.bundleName?.takeIf { it.isNotBlank() } ?: env.app.bundle?.takeIf { it.isNotBlank() })
            ?.let { app["bundle"] = it }
        TargetingParams.storeUrl?.takeIf { it.isNotBlank() }?.let { app["storeurl"] = it }
        TargetingParams.publisherName?.takeIf { it.isNotBlank() }?.let { app.obj("publisher")["name"] = it }
        TargetingParams.domain?.takeIf { it.isNotBlank() }?.let { app["domain"] = it }
        TargetingParams.appKeywords?.let { app["keywords"] = it }
        TargetingParams.appContent?.toMap()?.takeIf { it.isNotEmpty() }?.let { app["content"] = it }
        val ext = app.obj("ext")
        // `source` and `version` as the native SDKs send them, which Prebid Server reads; `kmp` tells this SDK apart.
        ext["prebid"] = mapOf(
            "source" to DISPLAY_MANAGER,
            "version" to PrebidMobile.prebidMobileVersion,
            "kmp" to mapOf("version" to PrebidMobile.sdkVersion),
        )
        TargetingParams.extDataDictionary.takeIf { it.isNotEmpty() }?.let { data ->
            ext["data"] = data.mapValues { it.value.toList() }
        }
    }

    private fun buildDevice(device: JsonBuilder, config: AdUnitConfig, env: RequestEnvironment) {
        val d = env.device
        device["pxratio"] = d.pxRatio
        if (d.screenWidth > 0 && d.screenHeight > 0) {
            device["w"] = d.screenWidth
            device["h"] = d.screenHeight
        }
        val ifa = env.advertising.ifa?.takeIf { env.consent.canAccessDeviceData() && it.isNotBlank() && it != ZERO_IFA }
        if (env.consent.canAccessDeviceData()) {
            ifa?.let {
                device["ifa"] = it
                device.obj("ext")["ifa_type"] = "dpid"
            }
            env.advertising.ifv?.let { device.obj("ext")["ifv"] = it }
        }
        MraidEnvironment.update(env.app.bundle, ifa, env.advertising.limitAdTracking)
        env.advertising.attStatus?.let { device.obj("ext")["atts"] = it }
        // OpenRTB 2.6 5.21: 4 = phone, 5 = tablet.
        device["devicetype"] = if (d.isTablet) 5 else 4
        device["make"] = d.make
        device["model"] = d.model
        device["os"] = d.os
        device["osv"] = d.osVersion
        device["language"] = d.language
        device["ua"] = d.userAgent
        device["lmt"] = if (env.advertising.limitAdTracking) 1 else 0
        env.location?.let { geo ->
            val precision = TargetingParams.locationDecimalPrecision
            device.obj("geo").apply {
                this["lat"] = geo.latitude.withPrecision(precision)
                this["lon"] = geo.longitude.withPrecision(precision)
                // 1: GPS/location services.
                this["type"] = 1
                geo.country?.takeIf { it.isNotBlank() }?.let { country ->
                    this["country"] = if (PrebidMobile.geoCountryFormat == GeoCountryFormat.ALPHA3) {
                        CountryCodes.toAlpha3(country)
                    } else {
                        country
                    }
                }
            }
        }
        config.minSizePercentage?.takeIf { config.interstitialSizes.isEmpty() }?.let {
            device.obj("ext")["prebid"] = mapOf("interstitial" to mapOf("minwidthperc" to it.width, "minheightperc" to it.height))
        }
    }

    private fun buildUser(user: JsonBuilder, env: RequestEnvironment) {
        user["keywords"] = TargetingParams.userKeywords
        TargetingParams.userData.takeIf { it.isNotEmpty() }?.let { data -> user["data"] = data.map { it.toMap() } }
        val ext = user.obj("ext")
        TargetingParams.userExt?.forEach { (k, v) -> ext[k] = v }
        val ids = env.extendedIds.mapNotNull { it.eidJson() }
        if (ids.isNotEmpty()) {
            val publisherEids = (TargetingParams.userExt?.get("eids") as? Iterable<*>)?.map { it.toJsonElement() } ?: emptyList()
            ext["eids"] = publisherEids + ids
        }
        val lat = TargetingParams.userLatitude
        val lon = TargetingParams.userLongitude
        if (lat != null && lon != null) {
            val precision = TargetingParams.locationDecimalPrecision
            user.obj("geo")["lat"] = lat.withPrecision(precision)
            user.obj("geo")["lon"] = lon.withPrecision(precision)
        }
    }

    private fun buildRegs(root: JsonBuilder, consent: UserConsent) {
        val regs = root.obj("regs")
        consent.subjectToGdpr?.let { applies ->
            regs.obj("ext")["gdpr"] = if (applies) 1 else 0
            consent.gdprConsent?.takeIf { it.isNotBlank() }?.let { root.obj("user").obj("ext")["consent"] = it }
        }
        consent.usPrivacy?.takeIf { it.isNotBlank() }?.let { regs.obj("ext")["us_privacy"] = it }
        consent.subjectToCoppa?.let { regs["coppa"] = if (it) 1 else 0 }
        consent.gppString?.let { regs["gpp"] = it }
        consent.gppSid?.let { sid ->
            val ids = sid.split('_', ',').mapNotNull { it.trim().toIntOrNull() }
            if (ids.isNotEmpty()) regs["gpp_sid"] = ids
        }
    }

    private fun buildSource(source: JsonBuilder, tid: String, config: AdUnitConfig) {
        source["tid"] = tid
        // The SDK measures what it renders with the OM partner "Prebid"; the original API sends OM partner info
        // only when the publisher set it.
        if (!config.isOriginalAdUnit) {
            source.obj("ext")["omidpn"] = OmPartner.name
            source.obj("ext")["omidpv"] = OmPartner.version
        } else {
            TargetingParams.omidPartnerName?.takeIf { it.isNotEmpty() }?.let { source.obj("ext")["omidpn"] = it }
            TargetingParams.omidPartnerVersion?.takeIf { it.isNotEmpty() }?.let { source.obj("ext")["omidpv"] = it }
        }
    }

    private fun buildRequestExtPrebid(config: AdUnitConfig): JsonObject {
        val settingsId = PrebidMobile.auctionSettingsId
        val storedRequestId = if (settingsId != null && settingsId.isNotEmpty()) {
            settingsId
        } else {
            if (settingsId != null) PrebidLog.warn("BidRequestBuilder", "Auction settings Id is invalid. Account Id is used.")
            PrebidMobile.prebidServerAccountId
        }
        val prebid = storedRequestObject(storedRequestId)
        // Original API ad units always ask Prebid Cache for the bids: GAM line items render from it.
        // The SDK renders the rendering API's bids from the response itself, unless asked to cache them for reporting.
        if (config.isOriginalAdUnit || PrebidMobile.useCacheForReportingWithRenderingApi) {
            prebid.obj("cache").apply {
                this["bids"] = JsonObject(emptyMap())
                if (config.isAdType(AdFormat.VAST)) this["vastxml"] = JsonObject(emptyMap())
            }
        }
        val targeting = JsonObject(
            buildMap {
                if (config.isOriginalAdUnit && config.adFormats.size > 1) {
                    put("includeformat", true.toJsonElement())
                }
                if (PrebidMobile.includeWinners) put("includewinners", true.toJsonElement())
                if (PrebidMobile.includeBidderKeys) put("includebidderkeys", true.toJsonElement())
            },
        )
        // `targeting: {}` is required: without it Prebid Server returns no hb_ keywords.
        prebid["targeting"] = targeting
        TargetingParams.accessControlList.takeIf { it.isNotEmpty() }?.let { prebid.obj("data")["bidders"] = it.toList() }
        if (!config.isOriginalAdUnit) pluginRenderers(config)?.let { prebid.obj("sdk")["renderers"] = it }
        return prebid.toJsonObject()
    }

    /**
     * The renderers that can draw the ad unit's bids: the SDK's own, then the plugins that support it. Not sent when
     * there is no plugin, as on Android.
     */
    private fun pluginRenderers(config: AdUnitConfig): List<JsonObject>? {
        val plugins = PrebidMobilePluginRegister.renderersFor(config).takeIf { it.isNotEmpty() } ?: return null
        val own = json {
            this["name"] = PrebidMobilePluginRegister.PREBID_MOBILE_RENDERER_NAME
            this["version"] = PrebidMobile.prebidMobileVersion
        }
        return listOf(own) + plugins.map { renderer ->
            json {
                this["name"] = renderer.name
                this["version"] = renderer.version
                renderer.dataJson?.let { data ->
                    val parsed = runCatching { PrebidJson.parseToJsonElement(data) as? JsonObject }.getOrNull()
                    if (parsed != null) this["data"] = parsed
                    else PrebidLog.warn("BidRequestBuilder", "The data of the renderer ${renderer.name} isn't a JSON object.")
                }
            }
        }
    }

    private fun storedRequestObject(id: String): JsonBuilder = JsonBuilder().apply {
        obj("storedrequest")["id"] = id
        PrebidMobile.storedAuctionResponse?.takeIf { it.isNotEmpty() }?.let { obj("storedauctionresponse")["id"] = it }
        val stored = PrebidMobile.storedBidResponses.filter { (k, v) -> k.isNotEmpty() && v.isNotEmpty() }
        if (stored.isNotEmpty()) {
            this["storedbidresponse"] = stored.map { (bidder, id) -> mapOf("bidder" to bidder, "id" to id) }
        }
    }

    private const val ZERO_IFA = "00000000-0000-0000-0000-000000000000"
}

internal fun ExternalUserId.toJsonOrNull(): JsonObject? = toJsonOrNull(uniqueIds.mapNotNull { it.toJsonOrNull() })

/** A uid with its `id`; null without one. */
internal fun ExternalUserId.UniqueId.toJsonOrNull(): JsonObject? = if (id.isEmpty()) null else json {
    this["id"] = id
    this["atype"] = atype
    this["ext"] = ext
}

private fun ExternalUserId.toJsonOrNull(uids: List<JsonObject>): JsonObject? {
    if (source.isEmpty() || uids.isEmpty()) return null
    return json {
        this["source"] = source
        this["uids"] = uids
        this["inserter"] = inserter
        this["matcher"] = matcher
        this["mm"] = mm
        this["ext"] = ext
    }
}

internal fun Double.withPrecision(decimals: Int?): Double {
    if (decimals == null || decimals < 0) return this
    val factor = 10.0.pow(decimals)
    return round(this * factor) / factor
}

private var fingerprints = 0

private fun nextFingerprint(): Int = ++fingerprints
