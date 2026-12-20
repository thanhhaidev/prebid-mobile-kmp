package org.prebid.kmp.demo

import android.app.Activity
import android.content.Context
import android.widget.FrameLayout
import org.prebid.mobile.BannerViewListener
import org.prebid.mobile.InterstitialAdUnitListener
import org.prebid.mobile.PrebidAdError
import org.prebid.mobile.Reward
import org.prebid.mobile.RewardedAdUnitListener

/** What an example gets from its screen. */
interface ExampleHost {
    val activity: Activity
    /** Where a banner or native ad goes. */
    val container: FrameLayout
    /** Seconds between banner refreshes, from the settings; 0 is off. */
    val refreshSeconds: Int
    fun log(event: String, kind: EventKind = EventKind.INFO)
    /** A full-screen ad is ready (or not): the screen enables its Show button. */
    fun setReady(ready: Boolean)
}

enum class EventKind { INFO, SUCCESS, ERROR }

/** One ad of the demo: [load] runs when the screen opens and on Reload, [show] on Show for full-screen ads. */
abstract class AdExample {
    open val isFullScreen: Boolean = false
    abstract fun load(host: ExampleHost)
    open fun show(host: ExampleHost) {}
    open fun destroy() {}
}

/** Logs the KMP SDK's ad events on the example screen. */
class PrebidEvents(private val host: ExampleHost, private val prefix: String = "Prebid") :
    BannerViewListener, InterstitialAdUnitListener, RewardedAdUnitListener {
    override fun onAdLoaded() {
        host.log("$prefix: loaded", EventKind.SUCCESS)
        host.setReady(true)
    }
    override fun onAdDisplayed() = host.log("$prefix: displayed", EventKind.SUCCESS)
    override fun onAdFailed(error: PrebidAdError) = host.log("$prefix: failed (${error.resultCode}) ${error.message}", EventKind.ERROR)
    override fun onAdClicked() = host.log("$prefix: clicked")
    override fun onAdClosed() {
        host.log("$prefix: closed")
        host.setReady(false)
    }
    override fun onUserEarnedReward(reward: Reward?) =
        host.log("$prefix: reward ${reward?.type ?: "-"} ${reward?.count ?: 0}", EventKind.SUCCESS)
}

/** The demo's settings, kept between launches. */
class DemoSettings(context: Context) {
    private val prefs = context.getSharedPreferences("demo", Context.MODE_PRIVATE)

    var refreshSeconds: Int
        get() = prefs.getInt("refresh", 0)
        set(value) = prefs.edit().putInt("refresh", value).apply()
    var debugLogs: Boolean
        get() = prefs.getBoolean("debugLogs", true)
        set(value) = prefs.edit().putBoolean("debugLogs", value).apply()
    var gdprApplies: Boolean
        get() = prefs.getBoolean("gdpr", false)
        set(value) = prefs.edit().putBoolean("gdpr", value).apply()
    var coppa: Boolean
        get() = prefs.getBoolean("coppa", false)
        set(value) = prefs.edit().putBoolean("coppa", value).apply()
    var sharedId: Boolean
        get() = prefs.getBoolean("sharedId", false)
        set(value) = prefs.edit().putBoolean("sharedId", value).apply()
    var lastKind: String?
        get() = prefs.getString("lastKind", null)
        set(value) = prefs.edit().putString("lastKind", value).apply()
    var lastFormat: String?
        get() = prefs.getString("lastFormat", null)
        set(value) = prefs.edit().putString("lastFormat", value).apply()
}
