package org.prebid.mobile.compose

import org.prebid.mobile.InterstitialAdUnitListener
import org.prebid.mobile.PrebidAdError
import org.prebid.mobile.Reward
import org.prebid.mobile.ResultCode
import org.prebid.mobile.RewardedAdUnitListener
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PrebidFullScreenAdTest {
    private val calls = mutableListOf<String>()
    private val ad = PrebidFullScreenAd("unit", { calls += "load" }, { calls += "show" })

    @Test
    fun statesFollowTheAd() {
        assertEquals(PrebidAdStatus.IDLE, ad.status)
        assertFalse(ad.show(), "nothing to show yet")

        ad.load()
        assertEquals(PrebidAdStatus.LOADING, ad.status)
        val events = InterstitialEvents(ad) { null }
        events.onAdLoaded()
        assertTrue(ad.isLoaded)

        assertTrue(ad.show())
        assertEquals(PrebidAdStatus.SHOWING, ad.status)
        events.onAdDisplayed()
        events.onAdClosed()
        assertEquals(PrebidAdStatus.CLOSED, ad.status)
        assertFalse(ad.show())
        assertEquals(listOf("load", "show"), calls)
    }

    @Test
    fun failureAndANewLoad() {
        ad.load()
        val error = PrebidAdError(ResultCode.PREBID_SERVER_ERROR, "no bids")
        InterstitialEvents(ad) { null }.onAdFailed(error)
        assertEquals(PrebidAdStatus.FAILED, ad.status)
        assertSame(error, ad.error)

        ad.load()
        assertNull(ad.error)
        assertEquals(PrebidAdStatus.LOADING, ad.status)
    }

    @Test
    fun rewardAndTheAppListener() {
        val heard = mutableListOf<String>()
        val app = object : RewardedAdUnitListener {
            override fun onAdLoaded() { heard += "loaded" }
            override fun onAdDisplayed() { heard += "displayed" }
            override fun onAdFailed(error: PrebidAdError) { heard += "failed" }
            override fun onAdClicked() { heard += "clicked" }
            override fun onAdClosed() { heard += "closed" }
            override fun onUserEarnedReward(reward: Reward?) { heard += "reward ${reward?.count}" }
        }
        var current: RewardedAdUnitListener? = null
        val events = RewardedEvents(ad) { current }
        ad.load()
        events.onAdLoaded() // no app listener yet
        current = app // the latest composition's listener
        ad.show()
        events.onAdDisplayed()
        events.onAdClicked()
        events.onUserEarnedReward(Reward("coins", 10, null))
        events.onAdClosed()
        assertTrue(ad.isRewarded)
        assertEquals("coins", ad.reward?.type)
        assertEquals(listOf("displayed", "clicked", "reward 10", "closed"), heard)

        ad.load()
        assertFalse(ad.isRewarded)
        assertNull(ad.reward)
    }

    @Test
    fun interstitialListenerGetsEveryEvent() {
        val heard = mutableListOf<String>()
        val events = InterstitialEvents(ad) {
            object : InterstitialAdUnitListener {
                override fun onAdLoaded() { heard += "loaded" }
                override fun onAdDisplayed() { heard += "displayed" }
                override fun onAdFailed(error: PrebidAdError) { heard += "failed" }
                override fun onAdClicked() { heard += "clicked" }
                override fun onAdClosed() { heard += "closed" }
            }
        }
        events.onAdLoaded(); events.onAdDisplayed(); events.onAdClicked(); events.onAdClosed()
        events.onAdFailed(PrebidAdError(ResultCode.PREBID_SERVER_ERROR, "x"))
        assertEquals(listOf("loaded", "displayed", "clicked", "closed", "failed"), heard)
    }
}
