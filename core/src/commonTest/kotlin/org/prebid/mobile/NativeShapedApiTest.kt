package org.prebid.mobile

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.prebid.mobile.api.eid.ExtendedId
import org.prebid.mobile.api.eid.ExtendedIdProvider
import org.prebid.mobile.internal.BidRequestBuilder
import org.prebid.mobile.internal.RequestEnvironment
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** APIs shaped as the native SDKs have them: Signals values, the GMA version checks, extended IDs. */
class NativeShapedApiTest {
    private lateinit var platform: FakePlatform

    @BeforeTest
    fun setUp() {
        platform = setUpSdk()
    }

    @AfterTest
    fun tearDown() {
        TargetingParams.extendedIdProviders.forEach(TargetingParams::unregisterExtendedIdProvider)
    }

    @Test
    fun signalsTakeAnyOpenRtbValue() = runTest {
        assertEquals(Signals.Api.OMID_1, Signals.Api(7))
        assertEquals(Signals.Api(7).hashCode(), Signals.Api.OMID_1.hashCode())
        assertNotEquals(Signals.Api(7), Signals.Api(8))
        assertEquals(Signals.Plcmt.NoContent, Signals.Plcmt.Standalone)
        assertEquals("Protocols(11)", Signals.Protocols(11).toString())

        val adUnit = InStreamVideoAdUnit("video-1", 640, 480).apply {
            videoParameters = VideoParameters(listOf("video/mp4")).apply {
                protocols = listOf(Signals.Protocols.VAST_2_0, Signals.Protocols(11))
                api = listOf(Signals.Api(9))
            }
        }
        val video = build(adUnit)["imp"]!!.jsonArray[0].jsonObject["video"]!!.jsonObject
        assertEquals("[2,11]", video["protocols"].toString())
        assertEquals("[9]", video["api"].toString())
    }

    @Test
    fun gmaVersionIsComparedByMajorMinorAndPatch() {
        val tested = PrebidMobile.TESTED_GOOGLE_SDK_VERSION
        assertNull(PrebidMobile.checkCompatibility(tested, tested, "GMA SDK"))
        assertNull(PrebidMobile.checkCompatibility("$tested.4", tested, "GMA SDK"), "parts after the patch are ignored")
        assertEquals(
            "You should update GMA SDK version to 25.5.0 version that was tested with Prebid SDK (current version 25.4.9)",
            PrebidMobile.checkCompatibility("25.4.9", "25.5.0", "GMA SDK"),
        )
        assertEquals(
            "The current version of Prebid SDK is not validated with your version of GMA Next-Gen SDK 1.3.0 " +
                "(Prebid SDK tested on 1.2.1). Please update the Prebid SDK or post a ticket on the github.",
            PrebidMobile.checkCompatibility("1.3.0", "1.2.1", "GMA Next-Gen SDK"),
        )
        assertTrue(
            PrebidMobile.checkCompatibility("25", "25.5.0", "GMA SDK")!!.startsWith("You should update"),
            "a version without three parts reads as 0.0.0",
        )
    }

    private class IdProvider(private val ids: List<ExtendedId>) : ExtendedIdProvider {
        override val providerInfo = ExtendedIdProvider.Info("ids", "1.0")
        override fun getExtendedIds(): List<ExtendedId> = ids
    }

    /** An ID that only has a source: neither `getJson()` nor `toJSONDictionary()` is overridden. */
    private class SourceOnlyId(override val source: String) : ExtendedId

    @Test
    fun providersReturnAnyExtendedIdAndIdsWithoutJsonAreLeftOut() = runTest {
        TargetingParams.registerExtendedIdProvider(
            IdProvider(
                listOf(
                    ExternalUserId("liveramp.com", listOf(ExternalUserId.UniqueId("lr", 3))),
                    SourceOnlyId("empty.example"),
                    ExternalUserId("no-uid.example", emptyList()),
                )
            )
        )
        assertEquals(listOf("liveramp.com"), TargetingParams.getExtendedIds().map { it.source })
        val entry = org.prebid.mobile.api.plugin.PluginCapability.EXTENDED_IDS.getRegistry().getActiveEntries().single()
        assertEquals(org.prebid.mobile.api.plugin.PrebidPluginInfo("ids", "1.0"), entry.info, "providerInfo identifies it")

        val eids = build(BannerAdUnit("c", 320, 50)).let { it["user"]!!.jsonObject["eids"] as JsonArray }
        assertEquals(listOf("liveramp.com"), eids.map { it.jsonObject["source"]!!.jsonPrimitive.content })
    }

    private suspend fun build(adUnit: AdUnit): JsonObject =
        BidRequestBuilder.build(adUnit.config, RequestEnvironment.collect(platform), requestId = "req-1")
}
