package org.prebid.mobile.internal.rendering

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowInsetsController
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.MediaController
import android.widget.TextView
import android.widget.VideoView
import org.prebid.mobile.internal.isWebUrl

/**
 * The in-app browser of an ad's click-through, as Android's `AdBrowserActivity`: the page under a bar with close,
 * back, forward, reload and open-in-browser buttons. A link to anything but a web page leaves the app and closes
 * the browser. As `AdBrowserActivity`, it also plays the video of MRAID `playVideo`, with the platform's media
 * controls and a close button. Closing it, with its button or Back, runs `onClosed` once.
 */
internal class PrebidBrowserActivity : Activity() {
    private var id = -1
    private var webView: WebView? = null
    private var videoView: VideoView? = null
    private lateinit var back: TextView
    private lateinit var forward: TextView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        id = intent.getIntExtra(EXTRA_ID, -1)
        val url = intent.getStringExtra(EXTRA_URL)
        if (url == null || id !in closeActions) {
            // Recreated after the process died: the ad that opened it is gone.
            finish()
            return
        }
        if (intent.getBooleanExtra(EXTRA_VIDEO, false)) return showVideo(url)
        val web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    leaveIfNotWeb(request.url.toString())

                @Deprecated("Deprecated in Java")
                override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean = leaveIfNotWeb(url)

                override fun onPageFinished(view: WebView, url: String?) = updateButtons()
            }
        }
        webView = web
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(BAR_COLOR)
        }
        bar.addView(button("\u2715", "close") { finish() })
        back = button("\u2039", "back") { if (web.canGoBack()) web.goBack() }
        forward = button("\u203A", "forward") { if (web.canGoForward()) web.goForward() }
        bar.addView(back)
        bar.addView(forward)
        bar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(button("\u21BB", "refresh") { web.reload() })
        bar.addView(button("\u2197", "open in browser") { openOutside(web.url ?: url) })
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setBackgroundColor(BAR_COLOR)
        }
        root.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, BAR_DP.px()))
        root.addView(web, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        darkSystemBarIcons()
        updateButtons()
        web.loadUrl(url)
    }

    /** The video, fit to the screen and playing at once, under the platform's media controls and a close button. */
    private fun showVideo(url: String) {
        val root = FrameLayout(this).apply {
            fitsSystemWindows = true
            setBackgroundColor(Color.BLACK)
        }
        val video = VideoView(this)
        videoView = video
        root.addView(video, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER))
        val close = button("\u2715", "close") { finish() }.apply { setTextColor(Color.WHITE) }
        root.addView(close, FrameLayout.LayoutParams(BAR_DP.px(), BAR_DP.px(), Gravity.TOP or Gravity.END))
        setContentView(root)
        video.setMediaController(MediaController(this).apply { setAnchorView(video) })
        video.setVideoURI(Uri.parse(url))
        video.start()
    }

    /** Dark status and navigation bar icons over the light bar and page. */
    @Suppress("DEPRECATION")
    private fun darkSystemBarIcons() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(light, light)
        } else {
            window.statusBarColor = BAR_COLOR
            window.decorView.systemUiVisibility = window.decorView.systemUiVisibility or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        }
    }

    private fun leaveIfNotWeb(url: String): Boolean {
        if (isWebUrl(url)) return false
        if (openOutside(url)) finish()
        return true
    }

    private fun openOutside(url: String): Boolean = try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }

    private fun updateButtons() {
        val web = webView ?: return
        back.alpha = if (web.canGoBack()) 1f else DISABLED_ALPHA
        forward.alpha = if (web.canGoForward()) 1f else DISABLED_ALPHA
    }

    // Buttons, as the native SDK's, which UI tests written against it look for.
    private fun button(glyph: String, description: String, action: () -> Unit): TextView = Button(this).apply {
        background = null
        isAllCaps = false
        setPadding(0, 0, 0, 0)
        minimumWidth = 0
        minimumHeight = 0
        minHeight = 0
        text = glyph
        contentDescription = description
        textSize = 22f
        setTextColor(Color.rgb(51, 51, 51))
        gravity = Gravity.CENTER
        minWidth = BAR_DP.px()
        setOnClickListener { action() }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val web = webView
        if (keyCode == KeyEvent.KEYCODE_BACK && web != null && web.canGoBack()) {
            web.goBack()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        webView?.destroy()
        webView = null
        videoView?.stopPlayback()
        videoView = null
        if (isFinishing) closeActions.remove(id)?.invoke()
        super.onDestroy()
    }

    private fun Int.px(): Int = (this * resources.displayMetrics.density).toInt()

    companion object {
        private const val EXTRA_ID = "org.prebid.mobile.browser"
        private const val EXTRA_URL = "org.prebid.mobile.browser.url"
        private const val EXTRA_VIDEO = "org.prebid.mobile.browser.video"
        private const val BAR_DP = 48
        private const val DISABLED_ALPHA = 0.3f
        private val BAR_COLOR = Color.rgb(242, 242, 242)
        private var nextId = 0
        private val closeActions = HashMap<Int, () -> Unit>()

        /** Opens [url] in the browser, or as a video ([video]); [onClosed] runs once the user closes it. */
        fun open(context: Context, url: String, onClosed: () -> Unit, video: Boolean = false): Boolean {
            val id = nextId++
            closeActions[id] = onClosed
            val intent = Intent(context, PrebidBrowserActivity::class.java)
                .putExtra(EXTRA_ID, id)
                .putExtra(EXTRA_URL, url)
                .putExtra(EXTRA_VIDEO, video)
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return try {
                context.startActivity(intent)
                true
            } catch (e: ActivityNotFoundException) {
                closeActions.remove(id)
                false
            }
        }
    }
}
