package org.prebid.mobile

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.prebid.mobile.internal.AdFormat
import org.prebid.mobile.internal.PrebidJson
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The names of prebid-mobile-android (and the iOS ones shared with it) do what the KMP API they stand for does. */
class NativeApiNamesTest {
    private lateinit var platform: FakePlatform

    @BeforeTest
    fun setUp() {
        platform = setUpSdk()
    }

    @Test
    fun prebidMobileSettersSetTheKmpSettings() {
        PrebidMobile.setDisableStatusCheck(true)
        assertTrue(PrebidMobile.shouldDisableStatusCheck)
        PrebidMobile.assignNativeAssetID(true)
        assertTrue(PrebidMobile.shouldAssignNativeAssetID)
        PrebidMobile.setIncludeWinnersFlag(true)
        assertTrue(PrebidMobile.includeWinners && PrebidMobile.getIncludeWinnersFlag())
        PrebidMobile.setIncludeBidderKeysFlag(true)
        assertTrue(PrebidMobile.includeBidderKeys && PrebidMobile.getIncludeBidderKeysFlag())

        assertFalse(PrebidMobile.getTimeoutModified())
        PrebidMobile.timeoutMillis = 1_500
        assertTrue(PrebidMobile.getTimeoutModified())

        assertEquals(30_000, PrebidMobile.AUTO_REFRESH_DELAY_MIN)
        assertEquals(120_000, PrebidMobile.AUTO_REFRESH_DELAY_MAX)
    }

    @Test
    fun initializeSdkWithAServerUrlSetsTheHost() {
        PrebidMobile.shouldDisableStatusCheck = true
        PrebidMobile.initializeSdk(null, "https://other.example.com/openrtb2/auction", null)
        assertEquals("https://other.example.com/openrtb2/auction", PrebidMobile.prebidServerHost)
    }

    @Test
    fun pluginRendererNamesUseTheRegister() {
        val renderer = object : PrebidMobilePluginRenderer {
            override val name = "Test"
            override val version = "1.0"
            override val dataJson: String? = null
            override val sendsWinNotice = false
            override fun isSupportRenderingFor(adUnit: PluginAdUnit) = false
            override fun createBannerView(container: PlatformView, bid: PluginBid, listener: BannerViewListener): PlatformView? = null
            override fun createInterstitialController(
                context: PlatformContext?,
                bid: PluginBid,
                listener: PluginInterstitialListener,
            ): PluginInterstitialController? = null
        }
        PrebidMobile.registerPluginRenderer(renderer)
        assertTrue(PrebidMobile.containsPluginRenderer(renderer))
        assertTrue(PrebidMobilePluginRegister.containsPlugin("Test"))
        PrebidMobile.unregisterPluginRenderer(renderer)
        assertFalse(PrebidMobile.containsPluginRenderer(renderer))
    }

    @Test
    fun externalUserIdsAreAddedBySourceAndRemoved() {
        val first = ExternalUserId("adserver.org", listOf(ExternalUserId.UniqueId("1", 1)))
        val other = ExternalUserId("netid.de", listOf(ExternalUserId.UniqueId("2", 1)))
        val replacement = ExternalUserId("adserver.org", listOf(ExternalUserId.UniqueId("3", 1)))
        TargetingParams.addExternalUserId(first)
        TargetingParams.addExternalUserId(other)
        TargetingParams.addExternalUserId(replacement)
        assertEquals(listOf(other, replacement), TargetingParams.externalUserIds)
        assertEquals(listOf(other, replacement), TargetingParams.getExtendedIds())

        TargetingParams.removeExternalUserId("netid.de")
        assertEquals(listOf(replacement), TargetingParams.externalUserIds)
        TargetingParams.clearExternalUserIds()
        assertTrue(TargetingParams.externalUserIds.isEmpty())
    }

    @Test
    fun consentReadersUseTheOverrideThenTheCmp() {
        assertNull(TargetingParams.getDeviceAccessConsent())
        platform.storage.values["IABTCF_PurposeConsents"] = "0"
        assertEquals(false, TargetingParams.getDeviceAccessConsent())

        TargetingParams.purposeConsents = "101"
        assertEquals(true, TargetingParams.getPurposeConsent(0))
        assertEquals(false, TargetingParams.getPurposeConsent(1))
        assertEquals(true, TargetingParams.getPurposeConsent(2))
        assertNull(TargetingParams.getPurposeConsent(9))
        assertEquals(true, TargetingParams.getDeviceAccessConsent())
        assertTrue(TargetingParams.isAllowedAccessDeviceData())
    }

    @Test
    fun userKeywordsSetIsTheKeywords() {
        TargetingParams.addUserKeywords(setOf("news", "sports"))
        assertEquals(setOf("news", "sports"), TargetingParams.getUserKeywordsSet())
    }

    @Test
    fun nativeAdUnitShortcutsSetItsParameters() {
        val unit = NativeAdUnit("native")
        unit.addAsset(NativeTitleAsset(90))
        unit.addEventTracker(NativeEventTracker(NativeEventTracker.EventType.IMPRESSION, listOf(NativeEventTracker.TrackingMethod.IMAGE)))
        unit.setContextType(NativeParameters.ContextType.SOCIAL_CENTRIC)
        unit.setContextSubType(NativeParameters.ContextSubtype.GENERAL_SOCIAL)
        unit.setPlacementType(NativeParameters.PlacementType.CONTENT_FEED)
        unit.setPlacementCount(2)
        unit.setSeq(1)
        unit.setAUrlSupport(true)
        unit.setDUrlSupport(true)
        unit.setPrivacy(true)
        unit.setExt(mapOf("k" to "v"))

        val params = unit.nativeParameters
        assertEquals(1, params.assets.size)
        assertEquals(1, params.eventTrackers.size)
        assertEquals(NativeParameters.ContextType.SOCIAL_CENTRIC, params.contextType)
        assertEquals(NativeParameters.ContextSubtype.GENERAL_SOCIAL, params.contextSubtype)
        assertEquals(NativeParameters.PlacementType.CONTENT_FEED, params.placementType)
        assertEquals(2, params.placementCount)
        assertEquals(1, params.seq)
        assertTrue(params.aUrlSupport && params.dUrlSupport && params.privacy)
        assertEquals(mapOf<String, Any?>("k" to "v"), params.ext)
    }

    @Test
    fun nativeAssetsCanBeBuiltTheAndroidWay() {
        val title = NativeTitleAsset()
        assertFalse(title.isRequired)
        title.length = 90
        title.isRequired = true
        assertEquals(90, title.length)
        assertTrue(title.isRequired)

        val data = NativeDataAsset()
        data.dataType = NativeDataAsset.DataType.CTA_TEXT
        assertEquals(NativeDataAsset.DataType.CTA_TEXT, data.dataType)

        val image = NativeImageAsset(20, 20)
        image.addMime("image/png")
        image.addMime("image/jpeg")
        assertEquals(listOf("image/png", "image/jpeg"), image.mimes)
    }

    @Test
    fun originalApiUnitsTakeTheNativeSetters() {
        val interstitial = InterstitialAdUnit("interstitial")
        interstitial.setMinSizePercentage(50, 70)
        assertEquals(AdSize(50, 70), interstitial.config.minSizePercentage)

        interstitial.adFormats = setOf(AdUnitFormat.BANNER, AdUnitFormat.VIDEO)
        assertEquals(setOf(AdFormat.INTERSTITIAL, AdFormat.VAST), interstitial.config.adFormats)
        assertEquals(Signals.Placement.Interstitial, interstitial.config.videoPlacement)
    }

    @Test
    fun bannerAdFormatsDecideTheImpression() = runTest {
        platform.http.reply(200, auctionResponse("appnexus" to listOf(bidJson(1.0, "appnexus", winner = true))))
        val unit = BannerAdUnit("video-banner", 300, 250)
        unit.adFormats = setOf(AdUnitFormat.VIDEO)
        unit.fetchDemand()

        val body = PrebidJson.parseToJsonElement(platform.http.requests.single().body!!).jsonObject
        val imp = body["imp"]!!.jsonArray[0].jsonObject
        assertTrue("video" in imp)
        assertFalse("banner" in imp)
    }

    @Test
    fun mediationUnitsTakeTheNativeSetters() {
        val delegate = object : PrebidMediationDelegate {
            override fun setResponseToLocalExtras(responseId: String, keywords: Map<String, String>) {}
            override fun handleKeywordsUpdate(keywords: Map<String, String>) {}
            override fun canPerformRefresh(): Boolean = true
        }
        val interstitial = MediationInterstitialAdUnit("m", setOf(AdUnitFormat.VIDEO), delegate)
        interstitial.setIsMuted(true)
        interstitial.setIsSoundButtonVisible(true)
        interstitial.setSkipDelay(5)
        interstitial.maxVideoDuration = 20 // Java: setMaxVideoDuration(20)
        interstitial.setMinSizePercentage(30, 40)
        assertTrue(interstitial.isMuted && interstitial.isSoundButtonVisible)
        assertEquals(5, interstitial.skipDelaySeconds)
        assertEquals(20, interstitial.config.maxVideoDurationSeconds)
        assertEquals(AdSize(30, 40), interstitial.minSizePercentage)

        val rewarded = MediationRewardedAdUnit("r", delegate)
        rewarded.setSkipDelay(7)
        assertEquals(7, rewarded.skipDelaySeconds)

        val banner = MediationBannerAdUnit("b", AdSize(320, 50), delegate)
        banner.setRefreshInterval(60)
        assertEquals(60, banner.refreshIntervalSeconds)
        banner.adPosition = AdPosition.HEADER
        assertEquals(AdPosition.HEADER, banner.config.adPosition)
    }
}
