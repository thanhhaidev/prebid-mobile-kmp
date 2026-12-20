package org.prebid.mobile.internal.rendering

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import kotlin.math.roundToInt
import org.prebid.mobile.internal.PrebidLog

/**
 * A `WebView` showing one creative. [home] is where the web view lives in the default state (the `BannerView`
 * or the interstitial's root), [homeParams] how it is laid out there.
 */
internal class AndroidCreativeSurface(
    context: Context,
    private val session: DisplaySession,
    /** Where the web view lives in the default state. */
    val home: ViewGroup,
    private val homeParams: () -> ViewGroup.LayoutParams,
) : CreativeSurface {
    private val main = Handler(Looper.getMainLooper())
    private val density = context.resources.displayMetrics.density
    private var expandDialog: Dialog? = null
    private var resizeOverlay: FrameLayout? = null
    private var closeButton: View? = null
    private var twoPart: TwoPartWebView? = null
    private var destroyed = false

    @SuppressLint("SetJavaScriptEnabled")
    override val webView: WebView = WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.setSupportMultipleWindows(false) // window.open navigates the main frame: caught below.
        isHorizontalScrollBarEnabled = false
        isVerticalScrollBarEnabled = false
        setBackgroundColor(Color.TRANSPARENT)
        addJavascriptInterface(Bridge(), "PrebidMraidBridge")
        webViewClient = Client()
        addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (l != ol || t != ot || r != or || b != ob) session.onLayoutChanged()
        }
    }

    private inner class Bridge {
        @JavascriptInterface
        fun postMessage(message: String) {
            main.post { if (!destroyed) session.onMessage(message) }
        }
    }

    private inner class Client : WebViewClient() {
        private var loaded = false

        override fun onPageFinished(view: WebView, url: String?) {
            loaded = true
            session.onPageLoaded()
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame) return false
            // The creative never navigates away inside the ad. A navigation the user started is a click-through;
            // any other (an automatic redirect) is just blocked.
            val byUser = Build.VERSION.SDK_INT < Build.VERSION_CODES.N || request.hasGesture()
            if (loaded) session.onNavigation(request.url.toString(), byUser)
            return true
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail?): Boolean {
            session.onRenderFailed("The web view's render process is gone.")
            return true
        }
    }

    override fun load(html: String) {
        webView.loadDataWithBaseURL(BASE_URL, html, "text/html", "UTF-8", null)
    }

    override fun evaluate(script: String) {
        if (!destroyed) webView.evaluateJavascript(script, null)
    }

    // region MRAID geometry, in dp

    private fun Int.dp(): Int = (this / density).roundToInt()
    private fun Int.px(): Int = (this * density).roundToInt()

    private fun View.windowRect(): MraidRect {
        val location = IntArray(2)
        getLocationInWindow(location)
        return MraidRect(location[0].dp(), location[1].dp(), width.dp(), height.dp())
    }

    private fun contentView(): ViewGroup? =
        (webView.context.findActivity() ?: home.context.findActivity())?.findViewById(android.R.id.content)

    override fun metrics(): MraidMetrics {
        val display = webView.resources.displayMetrics
        val screen = MraidRect(0, 0, display.widthPixels.dp(), display.heightPixels.dp())
        val content = contentView()
        val max = content?.takeIf { it.width > 0 }?.windowRect() ?: screen
        val default = home.takeIf { it.isAttachedToWindow }?.windowRect() ?: MraidRect(0, 0, 0, 0)
        val current = webView.takeIf { it.isAttachedToWindow }?.windowRect() ?: default
        return MraidMetrics(screen, max, default, current)
    }

    // endregion
    // region expand / resize / collapse

    override fun expand(twoPart: TwoPartPage?): Boolean {
        val activity = home.context.findActivity() ?: return false
        removeResizeOverlay()
        val root = FrameLayout(activity)
        val shown = if (twoPart == null) {
            detach()
            webView
        } else {
            // Two-part: the ad stays in its place (back from resized) and the page loads in a web view of its own.
            if (webView.parent == null) home.addView(webView, homeParams())
            TwoPartWebView(activity, twoPart).also { this.twoPart = it }.webView
        }
        root.addView(shown, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // Top right, clear of the status bar and a camera cutout, as on iOS.
        val close = makeCloseButton()
        root.addView(close, FrameLayout.LayoutParams(0, 0))
        var insets: WindowInsets? = null
        fun placeClose() {
            if (root.width > 0) close.place(ScreenLayout.expandedClose(root.width / density.toDouble(), insets.safeInsets(density)), density)
        }
        // Again when the dialog's window hides the status bar: the insets change after the first layout.
        root.setOnApplyWindowInsetsListener { _, applied -> insets = applied; placeClose(); applied }
        root.onSizeDp(density) { _, _ -> placeClose() }
        expandDialog = Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(root)
            setOnCancelListener { session.onCloseTapped() }
            show()
        }
        return true
    }

    override fun resize(frame: MraidRect, closePosition: ClosePosition): Boolean {
        val content = contentView() as? FrameLayout ?: return false
        val origin = content.windowRect()
        val overlay = resizeOverlay ?: FrameLayout(content.context).also {
            resizeOverlay = it
            content.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        overlay.removeAllViews()
        detach()
        val x = frame.x - origin.x
        val y = frame.y - origin.y
        overlay.addView(webView, FrameLayout.LayoutParams(frame.width.px(), frame.height.px()).apply {
            leftMargin = x.px()
            topMargin = y.px()
        })
        // The creative draws its own close control for resized ads: the SDK's has no image, as the native SDK's, but
        // stays tappable and visible to accessibility services (a view with no alpha isn't).
        val close = MraidController.closeRegion(MraidRect(x, y, frame.width, frame.height), closePosition)
        overlay.addView(makeCloseButton(icon = null), FrameLayout.LayoutParams(close.width.px(), close.height.px()).apply {
            leftMargin = close.x.px()
            topMargin = close.y.px()
        })
        return true
    }

    override fun collapse() {
        twoPart?.destroy()
        twoPart = null
        expandDialog?.let(::dismissExpanded)
        expandDialog = null
        releaseOrientation()
        removeResizeOverlay()
        detach()
        home.removeAllViews()
        home.addView(webView, homeParams())
        closeButton = null
    }

    private fun removeResizeOverlay() {
        resizeOverlay?.let { (it.parent as? ViewGroup)?.removeView(it); it.removeAllViews() }
        resizeOverlay = null
    }

    private fun detach() {
        (webView.parent as? ViewGroup)?.removeView(webView)
    }

    /**
     * The page of a two-part expand. As Android, a request for `mraid.js` gets the SDK's (and MRAID_ENV); a page
     * that didn't ask for it gets it once loaded.
     */
    private inner class TwoPartWebView(context: Context, private val page: TwoPartPage) : TwoPartView {
        private val script = TwoPartPage.script()
        private var gone = false

        private inner class Bridge {
            @JavascriptInterface
            fun postMessage(message: String) {
                main.post { if (!gone) page.onMessage(message) }
            }
        }

        @SuppressLint("SetJavaScriptEnabled")
        override val webView: WebView = WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.setSupportMultipleWindows(false)
            addJavascriptInterface(Bridge(), "PrebidMraidBridge")
            webViewClient = object : WebViewClient() {
                private var loaded = false

                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    if (request.url.lastPathSegment != "mraid.js") return null
                    return WebResourceResponse("text/javascript", "UTF-8", script.byteInputStream())
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    if (gone || loaded) return
                    loaded = true
                    view.evaluateJavascript(script, null)
                    page.onPageLoaded()
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    // Redirects of the page itself load; once it loaded, as in the ad.
                    if (!request.isForMainFrame || !loaded) return false
                    val byUser = Build.VERSION.SDK_INT < Build.VERSION_CODES.N || request.hasGesture()
                    page.onNavigation(request.url.toString(), byUser)
                    return true
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail?): Boolean {
                    main.post { page.collapse() }
                    return true
                }
            }
        }

        init {
            page.attach(this)
            webView.loadUrl(page.url)
        }

        override fun evaluate(script: String) {
            if (!gone) webView.evaluateJavascript(script, null)
        }

        override fun metrics(): MraidMetrics {
            val display = webView.resources.displayMetrics
            val screen = MraidRect(0, 0, display.widthPixels.dp(), display.heightPixels.dp())
            val current = webView.takeIf { it.isAttachedToWindow && it.width > 0 }?.windowRect() ?: screen
            return MraidMetrics(screen, current, current, current)
        }

        fun destroy() {
            if (gone) return
            gone = true
            page.detach()
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.removeJavascriptInterface("PrebidMraidBridge")
            webView.stopLoading()
            webView.destroy()
        }
    }

    // endregion
    // region close button

    /** The SDK's close control, for interstitials and expanded / resized ads. */
    fun makeCloseButton(icon: ButtonIcon? = ButtonIcon.CLOSE): View {
        val button = IconButton(webView.context).apply {
            this.icon = icon
            contentDescription = "Close"
            id = org.prebid.mobile.kmp.R.id.iv_close_interstitial // The native SDK's id, for UI tests.
            setOnClickListener { session.onCloseTapped() }
        }
        closeButton = button
        return button
    }

    // endregion
    // region MRAID 3 environment

    /**
     * As Android: `sms` and `tel` with telephony, `location` with GPS; `calendar` with a calendar app, and
     * `storePicture` where the SDK can save to the Pictures folder.
     */
    override fun mraidSupports(): Map<String, Boolean> {
        val context = webView.context
        val pm = context.packageManager
        val telephony = pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
        return DEFAULT_MRAID_SUPPORTS + mapOf(
            "sms" to telephony, "tel" to telephony, "location" to pm.hasSystemFeature(PackageManager.FEATURE_LOCATION_GPS),
            "calendar" to AndroidMraidDevice.canCreateCalendarEvents(context),
            "storePicture" to AndroidMraidDevice.canStorePictures(context),
        )
    }

    override fun storePicture(url: String, onFailed: (String) -> Unit) =
        !destroyed && AndroidMraidDevice.storePicture(webView.context, url, onFailed)

    override fun createCalendarEvent(event: MraidCalendarEvent) =
        !destroyed && AndroidMraidDevice.createCalendarEvent(webView.context, event)

    /** The activity's own requested orientation, while the ad holds it in another. */
    private var appOrientation: Int? = null

    /**
     * As Android: the activity under the ad (the app's, under an expanded ad; the SDK's, for an interstitial) is held
     * in the orientation, which [collapse] gives back. The current one is held as it is, where Android held the
     * `Configuration` value, which locks a landscape screen as "user".
     */
    override fun lockOrientation(lock: OrientationLock?) {
        if (destroyed) return
        val activity = home.context.findActivity() ?: return
        val requested = when (lock) {
            OrientationLock.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            OrientationLock.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            OrientationLock.CURRENT -> ActivityInfo.SCREEN_ORIENTATION_LOCKED
            null -> return releaseOrientation()
        }
        // Unlike Android: an activity that doesn't handle the rotation itself would be recreated, and the ad lost.
        val turns = (lock == OrientationLock.PORTRAIT) != (activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT)
        if (lock != OrientationLock.CURRENT && turns && !activity.turnsInPlace()) {
            return PrebidLog.debug("MRAID", "Not turning the screen to $lock: the activity would be recreated")
        }
        if (appOrientation == null) appOrientation = activity.requestedOrientation
        activity.requestedOrientation = requested
    }

    /** The activity may have gone, with the dialog's window (an app activity recreated while the ad was expanded). */
    private fun dismissExpanded(dialog: Dialog) {
        dialog.setOnCancelListener(null)
        if (dialog.isShowing) runCatching { dialog.dismiss() }
    }

    private fun releaseOrientation() {
        val original = appOrientation ?: return
        appOrientation = null
        home.context.findActivity()?.requestedOrientation = original
    }

    private fun Activity.turnsInPlace(): Boolean = runCatching {
        val needed = ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_SCREEN_SIZE
        packageManager.getActivityInfo(componentName, 0).configChanges and needed == needed
    }.getOrDefault(false)

    /** As Android: the media stream's volume. */
    override fun audioVolume(): Double? {
        val audio = webView.context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max <= 0) return null
        return (audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100.0 / max).coerceIn(0.0, 100.0)
    }

    override fun orientationLocked(): Boolean {
        val activity = home.context.findActivity() ?: return false
        return activity.requestedOrientation !in UNLOCKED_ORIENTATIONS
    }

    // endregion

    override fun hide() {
        webView.visibility = View.GONE
    }

    override fun destroy() {
        if (destroyed) return
        destroyed = true
        twoPart?.destroy()
        twoPart = null
        expandDialog?.let(::dismissExpanded)
        expandDialog = null
        releaseOrientation()
        removeResizeOverlay()
        detach()
        webView.removeJavascriptInterface("PrebidMraidBridge")
        webView.stopLoading()
        webView.destroy()
    }

    companion object {
        const val BASE_URL = "https://prebid.org/"
        private val UNLOCKED_ORIENTATIONS = setOf(
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, ActivityInfo.SCREEN_ORIENTATION_USER,
            ActivityInfo.SCREEN_ORIENTATION_SENSOR, ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR,
            ActivityInfo.SCREEN_ORIENTATION_FULL_USER, ActivityInfo.SCREEN_ORIENTATION_BEHIND,
        )
    }
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

