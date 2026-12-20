package org.prebid.mobile.compose

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import org.prebid.mobile.AdSize
import org.prebid.mobile.BannerViewListener
import org.prebid.mobile.CacheManager
import org.prebid.mobile.NativeAdUnit
import org.prebid.mobile.PrebidAdError
import org.prebid.mobile.PrebidNativeAdEventListener
import org.prebid.mobile.ResultCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * The composables in a real composition: on the iOS simulator with the other tests, on Android on a device
 * (connectedAndroidTest). The SDK is not initialized and nothing goes to the network: a native ad comes from the
 * SDK's cache, and banners and full-screen ads fail to load (no account id, SDK not initialized).
 */
@OptIn(ExperimentalTestApi::class)
class PrebidComposeUiTest {
    private val nativeBid = """
        {"id": "b", "impid": "i", "price": 1.0,
         "adm": "{\"native\": {\"assets\": [{\"id\": 1, \"title\": {\"text\": \"Native title\"}}], \"link\": {\"url\": \"https://click\"}}}"}
    """.trimIndent()

    private fun nativeState() = PrebidNativeAdState(NativeAdUnit("native-config")) {}

    private class Recorder : PrebidNativeAdEventListener {
        val events = mutableListOf<String>()
        override fun onAdClicked() { events += "click" }
        override fun onAdImpression() { events += "impression" }
        override fun onAdExpired() { events += "expired" }
    }

    @Test
    fun nativeBoxDrawsTheAppsLayoutOnceLoaded() = runComposeUiTest {
        val state = nativeState()
        setContent {
            PrebidNativeAdBox(state, Modifier.testTag("ad")) { ad -> BasicText(ad.title) }
        }
        onNodeWithTag("ad").assertDoesNotExist()

        runOnUiThread { state.onFetched(ResultCode.SUCCESS, CacheManager.save(nativeBid)) }
        onNodeWithText("Native title").assertIsDisplayed()
        onNodeWithTag("ad").assertHasClickAction()
    }

    @Test
    fun nativeImpressionWaitsUntilTheBoxIsOnScreen() = runComposeUiTest {
        val state = nativeState()
        val recorder = Recorder()
        runOnUiThread { state.onFetched(ResultCode.SUCCESS, CacheManager.save(nativeBid)) }
        setContent {
            // A 400 dp tall list with the ad 2000 dp down: off screen until scrolled to.
            Column(Modifier.size(300.dp, 400.dp).verticalScroll(rememberScrollState())) {
                Spacer(Modifier.height(2000.dp))
                PrebidNativeAdBox(state, Modifier.testTag("ad").height(100.dp), recorder) { ad -> BasicText(ad.title) }
            }
        }
        assertFailsWith<ComposeTimeoutException>("an ad off screen has no impression") {
            waitUntil(timeoutMillis = 1_500) { recorder.events.isNotEmpty() }
        }

        onNodeWithTag("ad").performScrollTo()
        waitUntil(timeoutMillis = 5_000) { "impression" in recorder.events }
        assertEquals(listOf("impression"), recorder.events)
    }

    @Test
    fun anExpiredNativeAdLeavesTheBox() = runComposeUiTest {
        val state = nativeState()
        val recorder = Recorder()
        // Off screen, so the impression doesn't come first; the bid lasts a second.
        runOnUiThread { state.onFetched(ResultCode.SUCCESS, CacheManager.save(nativeBid, expSeconds = 1)) }
        setContent {
            Column(Modifier.size(300.dp, 400.dp).verticalScroll(rememberScrollState())) {
                Spacer(Modifier.height(2000.dp))
                PrebidNativeAdBox(state, Modifier.testTag("ad"), recorder) { ad -> BasicText(ad.title) }
            }
        }
        // Whether it runs out before or after the box registers it (a slow device), the box empties.
        waitUntil(timeoutMillis = 5_000) { state.status == PrebidNativeAdStatus.EXPIRED }
        onNodeWithTag("ad").assertDoesNotExist()
        assertEquals(listOf("expired"), recorder.events)
    }

    @Test
    fun aNativeAdThatExpiredBeforeTheBoxIsNotDrawn() = runComposeUiTest {
        val state = nativeState()
        val recorder = Recorder()
        runOnUiThread { state.onFetched(ResultCode.SUCCESS, CacheManager.save(nativeBid, expSeconds = 1)) }
        waitUntil(timeoutMillis = 5_000) { state.ad?.isExpired == true }

        setContent {
            PrebidNativeAdBox(state, Modifier.testTag("ad"), recorder) { ad -> BasicText(ad.title) }
        }
        waitForIdle()
        onNodeWithTag("ad").assertDoesNotExist()
        assertEquals(PrebidNativeAdStatus.EXPIRED, state.status)
        assertEquals(listOf("expired"), recorder.events)
    }

    @Test
    fun bannerHoldsItsSizeAndReportsAFailedLoad() = runComposeUiTest {
        if (!uiTestsHostPlatformViews) return@runComposeUiTest // see uiTestsHostPlatformViews
        val failures = mutableListOf<PrebidAdError>()
        setContent {
            PrebidBanner(
                "banner-config", AdSize(320, 50), Modifier.testTag("banner"),
                listener = object : BannerViewListener {
                    override fun onAdLoaded() {}
                    override fun onAdDisplayed() {}
                    override fun onAdFailed(error: PrebidAdError) { failures += error }
                    override fun onAdClicked() {}
                    override fun onAdClosed() {}
                },
            )
        }
        waitUntil(timeoutMillis = 5_000) { failures.isNotEmpty() }
        // No account id and no initialization: the load stops at the first of the two it checks.
        assertTrue(failures.first().resultCode in setOf(ResultCode.INVALID_ACCOUNT_ID, ResultCode.SDK_NOT_INITIALIZED))
        onNodeWithTag("banner").assertWidthIsEqualTo(320.dp).assertHeightIsEqualTo(50.dp)
    }

    @Test
    fun fullScreenStateRecomposesTheScreen() = runComposeUiTest {
        var shown: Boolean? = null
        var status = PrebidAdStatus.IDLE
        setContent {
            val ad = rememberPrebidInterstitial("interstitial-config")
            status = ad.status
            Column {
                BasicText(ad.status.name, Modifier.testTag("status"))
                BasicText("Load", Modifier.clickable { ad.load() })
                BasicText("Show", Modifier.clickable { shown = ad.show() })
            }
        }
        onNodeWithTag("status").assertTextEquals("IDLE")

        onNodeWithText("Load").performClick()
        waitUntil(timeoutMillis = 5_000) { status == PrebidAdStatus.FAILED }
        onNodeWithTag("status").assertTextEquals("FAILED")
        onNodeWithText("Show").performClick()
        waitForIdle()
        assertTrue(shown == false, "nothing to show after a failed load")
    }
}
