package org.prebid.mobile.internal

import com.google.android.libraries.ads.mobile.sdk.common.FakeBannerAdRequestBuilder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Original API's ad object can be a GMA Next-Gen request builder, as with Android's `Util.apply`. */
class NextGenTargetingTest {
    @Test
    fun keywordsArePutOnTheBuilder() {
        val builder = FakeBannerAdRequestBuilder("/1234/banner")
        assertTrue(TargetingApplication.supports(builder))

        TargetingApplication.apply(builder, mapOf("hb_pb" to "0.50", "hb_bidder" to "appnexus"))

        assertEquals(mapOf("hb_pb" to "0.50", "hb_bidder" to "appnexus"), builder.customTargeting)
    }

    @Test
    fun aNativeBidsCacheIdIsPutOnTheBuilder() {
        val builder = FakeBannerAdRequestBuilder("/1234/native")

        saveNativeCacheId(builder, "cache-1")

        assertEquals("cache-1", builder.customTargeting[BidFetcher.KEY_LOCAL_CACHE_ID])
    }
}
