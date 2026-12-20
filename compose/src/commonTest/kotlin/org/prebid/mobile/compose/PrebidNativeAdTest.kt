package org.prebid.mobile.compose

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.prebid.mobile.CacheManager
import org.prebid.mobile.NativeAdUnit
import org.prebid.mobile.ResultCode
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class PrebidNativeAdTest {
    // The SDK calls back on the main thread; unit tests on the JVM have none.
    @BeforeTest fun mainThread() = Dispatchers.setMain(Dispatchers.Unconfined)
    @AfterTest fun noMainThread() = Dispatchers.resetMain()

    private var fetches = 0
    private val state = PrebidNativeAdState(NativeAdUnit("native-config")) { fetches++ }

    // A native bid as Prebid Server caches it: `adm` holds the native response.
    private val nativeBid = """
        {"id": "b", "impid": "i", "price": 1.0,
         "adm": "{\"native\": {\"assets\": [{\"id\": 1, \"title\": {\"text\": \"Title\"}}], \"link\": {\"url\": \"https://click\"}}}"}
    """.trimIndent()

    @Test
    fun aNativeBidInTheCacheLoadsTheAd() {
        assertEquals(PrebidNativeAdStatus.IDLE, state.status)
        state.load()
        assertEquals(PrebidNativeAdStatus.LOADING, state.status)
        assertEquals(1, fetches)

        state.onFetched(ResultCode.SUCCESS, CacheManager.save(nativeBid))
        assertEquals(PrebidNativeAdStatus.LOADED, state.status)
        assertEquals(ResultCode.SUCCESS, state.resultCode)
        val ad = assertNotNull(state.ad)
        assertEquals("Title", ad.title)

        // Another ad's expiry changes nothing; this one's empties the state.
        state.onExpired(assertNotNull(org.prebid.mobile.PrebidNativeAd.create(CacheManager.save(nativeBid))))
        assertEquals(PrebidNativeAdStatus.LOADED, state.status)
        state.onExpired(ad)
        assertEquals(PrebidNativeAdStatus.EXPIRED, state.status)
        assertNull(state.ad)
    }

    @Test
    fun noBidOrNoCachedAdFails() {
        state.load()
        state.onFetched(ResultCode.NO_BIDS, null)
        assertEquals(PrebidNativeAdStatus.FAILED, state.status)
        assertEquals(ResultCode.NO_BIDS, state.resultCode)

        // The auction won, but nothing native is in the cache under the id.
        state.load()
        assertNull(state.resultCode)
        state.onFetched(ResultCode.SUCCESS, null)
        assertEquals(ResultCode.NO_CACHED_BIDS, state.resultCode)
        state.onFetched(ResultCode.SUCCESS, "missing")
        assertEquals(PrebidNativeAdStatus.FAILED, state.status)
        assertEquals(ResultCode.NO_CACHED_BIDS, state.resultCode)
        assertNull(state.ad)
    }

    @Test
    fun visibleShareIsTheBoxAreaInsideItsParentsAndTheWindow() {
        val box = IntSize(300, 200)
        val window = IntSize(400, 800)
        assertEquals(1.0, visibleShare(box, Rect(0f, 100f, 300f, 300f), window))
        // Clipped by a scrolling parent to its top half.
        assertEquals(0.5, visibleShare(box, Rect(0f, 0f, 300f, 100f), window))
        // Half below the bottom of the window.
        assertEquals(0.5, visibleShare(box, Rect(0f, 700f, 300f, 900f), window))
        // Off screen, or not laid out.
        assertEquals(0.0, visibleShare(box, Rect(0f, 900f, 300f, 1100f), window))
        assertEquals(0.0, visibleShare(IntSize.Zero, Rect.Zero, window))
    }
}
