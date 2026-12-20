package org.prebid.mobile.internal.rendering

import org.prebid.mobile.PrebidMobile

/** The second web view of a two-part expand, made by the platform's [CreativeSurface.expand]. */
internal interface TwoPartView {
    val webView: Any
    fun evaluate(script: String)
    fun metrics(): MraidMetrics
}

/**
 * MRAID two-part expand, as the native SDKs: `mraid.expand(url)` loads [url] in a second, full-screen web view with
 * the SDK's mraid.js, its page in the `expanded` state, while the ad's own page is expanded too. Closing it, from
 * the SDK's close button or from either page, goes back to the ad; its `unload` removes the ad.
 */
internal class TwoPartPage(val url: String, private val session: DisplaySession) : MraidHost {
    private var view: TwoPartView? = null
    val mraid = MraidController(MraidPlacement.INLINE, this, startState = MraidState.EXPANDED)

    /** The platform made the web view and starts loading [url] in it. */
    fun attach(view: TwoPartView) {
        this.view = view
    }

    /** The web view is gone (collapse): nothing more reaches it. */
    fun detach() {
        view = null
    }

    fun onPageLoaded() {
        val view = view ?: return
        if (mraid.state != MraidState.LOADING) return
        mraid.onPageLoaded()
        // Full screen over the app: on screen while it is shown.
        mraid.onViewableChanged(true)
        PrebidMobile.services?.views?.let { mraid.onExposureChanged(it.viewExposure(view.webView)) }
        mraid.onVolumeChanged(session.audioVolume())
    }

    fun onMessage(message: String) {
        if (view != null) mraid.onMessage(message)
    }

    /** A navigation in the loaded page: a click-through when the user started it, as in the ad. */
    fun onNavigation(url: String, byUser: Boolean) {
        if (view != null) session.onNavigation(url, byUser)
    }

    // region MraidHost

    override fun evaluate(script: String) {
        view?.evaluate(script)
    }

    override fun metrics(): MraidMetrics = view?.metrics() ?: session.metrics()
    override fun open(url: String) = session.open(url)
    override fun playVideo(url: String) = session.playVideo(url)
    override fun storePicture(url: String, onFailed: (String) -> Unit) = session.storePicture(url, onFailed)
    override fun createCalendarEvent(event: MraidCalendarEvent) = session.createCalendarEvent(event)
    override fun lockOrientation(lock: OrientationLock?) = session.lockOrientation(lock)

    // The page starts expanded, where MRAID allows neither.
    override fun expand(url: String?) = false
    override fun resize(frame: MraidRect, closePosition: ClosePosition) = false

    override fun collapse() = session.closeExpanded()
    override fun closeAd() = session.closeExpanded()

    override fun unloadAd(loaded: Boolean) {
        session.closeExpanded()
        session.unloadAd(loaded = true)
    }

    override fun device(): MraidDevice = session.device()

    // endregion

    companion object {
        /** mraid.js and MRAID_ENV, which the platforms put in the page before its own scripts run. */
        fun script(): String = MraidEnvironment.script() + MRAID_JS
    }
}
