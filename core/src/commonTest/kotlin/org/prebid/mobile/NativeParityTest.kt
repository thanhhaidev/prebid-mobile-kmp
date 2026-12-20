package org.prebid.mobile

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.prebid.mobile.addendum.AdViewUtils
import org.prebid.mobile.addendum.PbFindSizeError
import org.prebid.mobile.api.data.FetchDemandResult
import org.prebid.mobile.api.data.VideoPlacementType
import org.prebid.mobile.api.eid.ExtendedIdProvider
import org.prebid.mobile.api.mediation.MediationNativeAdUnit
import org.prebid.mobile.api.plugin.PluginCapability
import org.prebid.mobile.internal.BidRequestBuilder
import org.prebid.mobile.internal.CountryCodes
import org.prebid.mobile.internal.GeoSnapshot
import org.prebid.mobile.internal.PrebidJson
import org.prebid.mobile.internal.RequestEnvironment
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The prebid-mobile-android 3.5 features ported with the native listeners. */
class NativeParityTest {
    private lateinit var platform: FakePlatform
    private lateinit var savedDispatcher: CoroutineDispatcher
    private val http get() = platform.http

    @BeforeTest
    fun setUp() {
        platform = setUpSdk()
        savedDispatcher = PrebidMobile.callbackDispatcher
        PrebidMobile.callbackDispatcher = Dispatchers.Default
    }

    @AfterTest
    fun tearDown() {
        PrebidMobile.callbackDispatcher = savedDispatcher
    }

    private suspend fun eventually(condition: () -> Boolean) = withContext(Dispatchers.Default) {
        withTimeout(20_000) { while (!condition()) delay(10) }
    }

    private fun JsonObject.path(vararg keys: String): Any? {
        var current: Any? = this
        for (key in keys) {
            current = when (current) {
                is JsonObject -> current[key]
                is JsonArray -> current[key.toInt()]
                else -> return null
            }
        }
        return (current as? JsonPrimitive)?.content ?: current
    }

    private suspend fun request(): JsonObject =
        BidRequestBuilder.build(BannerAdUnit("c", 320, 50).config, RequestEnvironment.collect(platform))

    // region Data types

    @Test
    fun fetchDemandResultMapsLikeAndroid() {
        assertEquals(FetchDemandResult.SERVER_ERROR, FetchDemandResult.fromResultCode(ResultCode.PREBID_SERVER_ERROR))
        assertEquals(FetchDemandResult.NETWORK_ERROR, FetchDemandResult.fromResultCode(ResultCode.INVALID_NATIVE_REQUEST))
        assertEquals(ResultCode.PREBID_SERVER_ERROR, FetchDemandResult.SERVER_ERROR.toResultCode())
        FetchDemandResult.entries.forEach { assertEquals(it, FetchDemandResult.fromResultCode(it.toResultCode())) }

        assertEquals(FetchDemandResult.INVALID_ACCOUNT_ID, FetchDemandResult.parseErrorMessage("Invalid request: Stored Request with ID=\"x\" not found."))
        assertEquals(FetchDemandResult.INVALID_CONFIG_ID, FetchDemandResult.parseErrorMessage("Invalid request: Stored Imp with ID=\"y\" not found."))
        assertEquals(FetchDemandResult.INVALID_SIZE, FetchDemandResult.parseErrorMessage("Invalid request: Request imp[0].banner.format[0] must define non-zero \"h\" and \"w\" properties."))
        assertEquals(FetchDemandResult.NO_CACHED_BIDS, FetchDemandResult.parseErrorMessage(FetchDemandResult.NO_CACHED_BIDS_MESSAGE))
        assertEquals(FetchDemandResult.TIMEOUT, FetchDemandResult.parseErrorMessage("Timeout"))
        assertEquals(FetchDemandResult.SERVER_ERROR, FetchDemandResult.parseErrorMessage("Something else"))
    }

    @Test
    fun videoPlacementTypeHasTheOpenRtbValues() {
        assertEquals(VideoPlacementType.IN_FEED, VideoPlacementType.mapToVideoPlacementType(4))
        assertNull(VideoPlacementType.mapToVideoPlacementType(1))
        assertEquals(2, VideoPlacementType.IN_BANNER.value)
    }

    @Test
    fun nativeTypeEnumsUseTheAndroidNumbers() {
        assertEquals(NativeImage.Type.MAIN_IMAGE, NativeImage.Type.getTypeFromNumber(3))
        assertEquals(0, NativeImage.Type.getNumberFromType(NativeImage.Type.CUSTOM))
        assertEquals(NativeData.Type.CALL_TO_ACTION, NativeData.Type.getFromTypeNumber(12))
        assertEquals(3, NativeData.Type.getNumberFromType(NativeData.Type.RATING))

        val image = NativeImageAsset(300, 250, 100, 80)
        assertEquals(300, image.w)
        image.wMin = 120
        assertEquals(120, image.minWidth)
        assertEquals(NativeAsset.REQUEST_ASSET.IMAGE, image.type)
        assertEquals(25, NativeTitleAsset(25).len)
    }

    // endregion

    // region Request content

    @Test
    fun appContentAndUserDataGoIntoTheRequest() = runTest {
        TargetingParams.appContent = ContentObject().apply {
            id = "episode-1"
            title = "Pilot"
            length = 1800
            addCategory("IAB1")
            producer = ContentObject.ProducerObject().apply { name = "Studio" }
            addData(DataObject().apply { name = "content-provider"; addSegment(DataObject.SegmentObject().apply { id = "s1" }) })
        }
        TargetingParams.addUserData(DataObject().apply {
            id = "dp-1"
            addSegment(DataObject.SegmentObject().apply { id = "seg"; value = "v" })
        })

        val json = request()
        assertEquals("episode-1", json.path("app", "content", "id"))
        assertEquals("1800", json.path("app", "content", "len"))
        assertEquals("IAB1", json.path("app", "content", "cat", "0"))
        assertEquals("Studio", json.path("app", "content", "producer", "name"))
        assertEquals("s1", json.path("app", "content", "data", "0", "segment", "0", "id"))
        assertEquals("dp-1", json.path("user", "data", "0", "id"))
        assertEquals("v", json.path("user", "data", "0", "segment", "0", "value"))

        TargetingParams.clearUserData()
        TargetingParams.appContent = null
        val cleared = request()
        assertNull(cleared.path("user", "data"))
        assertNull(cleared.path("app", "content"))
    }

    @Test
    fun geoCountryIsSentInTheChosenFormat() = runTest {
        PrebidMobile.shareGeoLocation = true
        platform.geo = GeoSnapshot(21.0, 105.8, country = "VN")
        assertEquals("VN", request().path("device", "geo", "country"))

        PrebidMobile.geoCountryFormat = GeoCountryFormat.ALPHA3
        assertEquals("VNM", request().path("device", "geo", "country"))
        assertEquals("USA", CountryCodes.toAlpha3("us"))
        assertEquals("DEU", CountryCodes.toAlpha3("DEU"))
        assertNull(CountryCodes.toAlpha3("419"))
    }

    // endregion

    // region Plugins

    private class Provider(private val name: String, private val version: String = "1") : ExtendedIdProvider {
        var registered = 0
        var unregistered = 0
        override fun getExtendedIds(): List<ExternalUserId> = listOf(ExternalUserId("$name.com", listOf(ExternalUserId.UniqueId("id-$name", 1))))
        override val providerInfo: ExtendedIdProvider.Info get() = ExtendedIdProvider.Info(name, version)
        override fun onRegister() { registered++ }
        override fun onUnregister() { unregistered++ }
    }

    @Test
    fun extendedIdProvidersAreAPluginCapability() {
        val provider = Provider("idp")
        PrebidMobile.registerPlugin(provider, PluginCapability.EXTENDED_IDS)
        PrebidMobile.registerPlugin(Provider("idp"), PluginCapability.EXTENDED_IDS)
        assertEquals(1, provider.registered)
        assertEquals(listOf<ExtendedIdProvider>(provider), TargetingParams.extendedIdProviders)
        assertTrue(PrebidMobile.containsPlugin(provider, PluginCapability.EXTENDED_IDS))

        TargetingParams.unregisterExtendedIdProvider(provider)
        assertEquals(1, provider.unregistered)
        assertFalse(PrebidMobile.containsPlugin(provider, PluginCapability.EXTENDED_IDS))

        val refusing = object : ExtendedIdProvider {
            override val providerInfo = ExtendedIdProvider.Info("refusing", "")
            override fun getExtendedIds(): List<ExternalUserId> = emptyList()
            override fun onRegister() = throw IllegalStateException("no")
        }
        TargetingParams.registerExtendedIdProvider(refusing)
        assertTrue(TargetingParams.extendedIdProviders.isEmpty())
    }

    @Test
    fun renderersRegisteredEitherWayAreTheSameSet() {
        val renderer = object : PrebidMobilePluginRenderer {
            override val name = "Mine"
            override val version = "1.0"
            override val dataJson: String? = null
            override val sendsWinNotice = false
            override fun isSupportRenderingFor(adUnit: PluginAdUnit) = true
            override fun createBannerView(container: PlatformView, bid: PluginBid, listener: BannerViewListener): PlatformView? = null
            override fun createInterstitialController(context: PlatformContext?, bid: PluginBid, listener: PluginInterstitialListener): PluginInterstitialController? = null
        }
        PrebidMobile.registerPlugin(renderer, PluginCapability.RENDERER)
        assertTrue(PrebidMobilePluginRegister.containsPlugin("Mine"))
        PrebidMobilePluginRegister.unregisterPlugin(renderer)
        assertFalse(PrebidMobile.containsPlugin(renderer, PluginCapability.RENDERER))
        assertFalse(PrebidMobilePluginRegister.containsPlugin("Mine"))
    }

    // endregion

    // region Cache, log, host

    @Test
    fun cacheManagerSavesAndExpires() {
        val id = CacheManager.save("{\"a\":1}", 60)
        assertTrue(CacheManager.isValid(id))
        CacheManager.setExpiry(id, 0)
        assertFalse(CacheManager.isValid(id))
        val other = CacheManager.save("x")
        CacheManager.clear()
        assertNull(CacheManager.get(other))
    }

    @Test
    fun logUtilUsesTheSdkLogLevelAndLogger() {
        val lines = mutableListOf<Pair<Int, String>>()
        LogUtil.setLogger(object : LogUtil.PrebidLogger {
            override fun println(messagePriority: Int, tag: String, message: String) { lines += messagePriority to message }
            override fun e(tag: String, message: String, throwable: Throwable?) {}
        })
        LogUtil.setLogLevel(LogUtil.WARN)
        assertEquals(LogLevel.WARN, PrebidMobile.logLevel)
        LogUtil.info("hidden")
        LogUtil.warning("shown")
        LogUtil.error("tag", "failed", null)
        assertEquals(listOf(LogUtil.WARN to "shown", LogUtil.ERROR to "failed"), lines)
        LogUtil.setLogLevel(LogUtil.NONE)
        assertEquals(LogUtil.NONE, LogUtil.getLogLevel())
    }

    @Test
    fun customHostSetsTheServerUrl() {
        PrebidMobile.setPrebidServerHost(Host.createCustomHost("https://other.example.com/openrtb2/auction"))
        assertEquals("https://other.example.com/openrtb2/auction", PrebidMobile.prebidServerHost)
    }

    // endregion

    // region AdViewUtils

    @Test
    fun findPrebidCreativeSizeReadsHbSize() = runTest {
        val ad = FakeView(children = mutableListOf(FakeView().apply { html = "<script>var hb_size = \"300x250\";</script>" }))
        var size: Pair<Int, Int>? = null
        AdViewUtils.findPrebidCreativeSize(ad, object : AdViewUtils.PbFindSizeListener {
            override fun success(width: Int, height: Int) { size = width to height }
            override fun failure(error: PbFindSizeError) {}
        })
        eventually { size != null }
        assertEquals(300 to 250, size)

        val listener = object : AdViewUtils.PbFindSizeListener {
            override fun success(width: Int, height: Int) {}
            override fun failure(error: PbFindSizeError) { lastError = error }
        }
        AdViewUtils.findPrebidCreativeSize(FakeView(), listener)
        assertEquals(PbFindSizeError.NO_WEBVIEW_CODE, lastError?.code)

        lastError = null
        AdViewUtils.findPrebidCreativeSize(FakeView(children = mutableListOf(FakeView().apply { html = "<div/>" })), listener)
        eventually { lastError != null }
        assertEquals(PbFindSizeError.NO_SIZE_OBJECT_CODE, lastError?.code)
    }

    private var lastError: PbFindSizeError? = null

    private val nativeAuction get() = auctionResponse("appnexus" to listOf(bidJson(1.0, "appnexus", winner = true, exp = 60, type = "native")
        .replace("\"adm\": \"<div/>\"", "\"adm\": \"{\\\"assets\\\": [{\\\"id\\\": 1, \\\"title\\\": {\\\"text\\\": \\\"Hello\\\"}}], \\\"link\\\": {\\\"url\\\": \\\"https://click\\\"}}\"")))

    private suspend fun cachedNative(): String {
        http.reply(200, nativeAuction)
        val info = NativeAdUnit("n").apply { addAsset(NativeTitleAsset(25)) }.fetchDemand()
        return info.targetingKeywords!!.getValue("hb_cache_id_local")
    }

    @Test
    fun findNativeInCustomFormatAdsAndCreatives() = runTest {
        val cacheId = cachedNative()
        val results = mutableListOf<String>()
        val listener = object : PrebidNativeAdListener {
            override fun onPrebidNativeLoaded(ad: PrebidNativeAd) { results += "loaded:${ad.title}" }
            override fun onPrebidNativeNotFound() { results += "not found" }
            override fun onPrebidNativeNotValid() { results += "not valid" }
        }
        val custom = Any()
        platform.views.customNativeTexts[custom] = mapOf("isPrebid" to "1", "hb_cache_id_local" to cacheId)
        AdViewUtils.findNative(custom, listener)
        val notPrebid = Any()
        platform.views.customNativeTexts[notPrebid] = mapOf("isPrebid" to "0")
        AdViewUtils.findNative(notPrebid, listener)
        assertEquals(listOf("loaded:Hello", "not found"), results)

        results.clear()
        val view = FakeView(children = mutableListOf(FakeView().apply { html = "<div>%%Prebid%%$cacheId%%Prebid%%</div>" }))
        AdViewUtils.findNative(view, listener)
        eventually { results.isNotEmpty() }
        val stale = FakeView(children = mutableListOf(FakeView().apply { html = "<div>%%Prebid%%gone%%Prebid%%</div>" }))
        AdViewUtils.findNative(stale, listener)
        eventually { results.size == 2 }
        assertEquals(listOf("loaded:Hello", "not valid"), results)
    }

    // endregion

    // region MediationNativeAdUnit

    @Test
    fun mediationNativeAdUnitLeavesKeywordsAndCacheId() = runTest {
        http.reply(200, nativeAuction)
        val adObject = mutableMapOf<String, String>()
        val unit = MediationNativeAdUnit("n", adObject).apply { addAsset(NativeTitleAsset(25)) }
        var result: FetchDemandResult? = null
        unit.fetchDemand { result = it }
        eventually { result != null }
        assertEquals(FetchDemandResult.SUCCESS, result)
        val cacheId = adObject.getValue("hb_cache_id_local")
        assertEquals("Hello", PrebidMediation.nativeAd(cacheId)?.title)
        eventually { http.requests.any { it.url == "https://win/appnexus" } }

        val extras = mutableListOf<Pair<String, Map<String, String>>>()
        val delegate = object : PrebidMediationDelegate {
            override fun setResponseToLocalExtras(responseId: String, keywords: Map<String, String>) { extras += responseId to keywords }
            override fun handleKeywordsUpdate(keywords: Map<String, String>) {}
            override fun canPerformRefresh() = false
        }
        result = null
        MediationNativeAdUnit("n", delegate).apply { addAsset(NativeTitleAsset(25)) }.fetchDemand { result = it }
        eventually { result != null }
        val (responseId, keywords) = extras.single()
        assertEquals(keywords["hb_cache_id_local"], responseId)

        result = null
        MediationNativeAdUnit("n", Any()).fetchDemand { result = it }
        eventually { result != null }
        assertEquals(FetchDemandResult.INVALID_AD_OBJECT, result)
    }

    // endregion
}
