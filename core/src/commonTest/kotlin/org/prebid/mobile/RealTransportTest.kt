package org.prebid.mobile

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.prebid.mobile.internal.HttpRequest
import org.prebid.mobile.internal.defaultHttpTransport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

/**
 * The real network stack (HttpURLConnection on Android, NSURLSession on iOS) against a local mock
 * Prebid Server. Start it first, or these tests are skipped:
 *
 *     python3 scripts/mock_pbs.py 18765
 */
class RealTransportTest {
    private val base = "http://127.0.0.1:18765"

    private suspend fun serverRunning(): Boolean = try {
        defaultHttpTransport().execute(HttpRequest("$base/status", "GET", emptyMap(), null, 1_000)).statusCode == 200
    } catch (e: Exception) {
        println("RealTransportTest skipped: no mock server at $base (${e.message})")
        false
    }

    private fun platformWithRealHttp(): FakePlatform {
        val platform = setUpSdk()
        PrebidMobile.prebidServerHost = "$base/openrtb2/auction"
        PrebidMobile.services = object : org.prebid.mobile.internal.PlatformServices by platform {
            override val http = defaultHttpTransport()
        }
        return platform
    }

    @Test
    fun endToEndThroughRealTransport() = runTest(timeout = 30.seconds) {
        withContext(Dispatchers.Default) {
            if (!serverRunning()) return@withContext
            platformWithRealHttp()
            PrebidMobile.addCustomHeader("X-Test", "yes")

            val info = BannerAdUnit("banner-1", 320, 50).fetchDemand()
            assertEquals(ResultCode.SUCCESS, info.resultCode)
            assertEquals("1.20", info.targetingKeywords!!["hb_pb"])
            assertEquals("cache-1", info.targetingKeywords["hb_cache_id"])

            assertEquals(ResultCode.NO_BIDS, BannerAdUnit("nobid", 320, 50).fetchDemand().resultCode)
            assertEquals(ResultCode.INVALID_CONFIG_ID, BannerAdUnit("bad", 320, 50).fetchDemand().resultCode)

            PrebidMobile.timeoutMillis = 1_000
            assertEquals(ResultCode.TIMEOUT, BannerAdUnit("slow", 320, 50).fetchDemand().resultCode)

            PrebidMobile.prebidServerHost = "http://127.0.0.1:1/openrtb2/auction"
            assertEquals(ResultCode.NETWORK_ERROR, BannerAdUnit("banner-1", 320, 50).fetchDemand().resultCode)
        }
    }

    @Test
    fun requestHeadersAndBodyReachTheServer() = runTest(timeout = 30.seconds) {
        withContext(Dispatchers.Default) {
            if (!serverRunning()) return@withContext
            platformWithRealHttp()
            PrebidMobile.addCustomHeader("X-Test", "yes")
            val transport = defaultHttpTransport()
            val response = transport.execute(
                HttpRequest(
                    "$base/openrtb2/auction", "POST",
                    mapOf("Content-Type" to "application/json", "User-Agent" to "UA/9", "X-Test" to "yes"),
                    """{"imp":[{"ext":{"prebid":{"storedrequest":{"id":"x"}}}}],"app":{"publisher":{"id":"acc-é"}}}""",
                    2_000,
                ),
            )
            assertEquals(200, response.statusCode)
            val echo = org.prebid.mobile.internal.PrebidJson.parseToJsonElement(response.body)
                .let { it as kotlinx.serialization.json.JsonObject }["ext"].toString()
            assertEquals("""{"echo":{"ua":"UA/9","x":"yes","acct":"acc-é"}}""", echo)
        }
    }
}
