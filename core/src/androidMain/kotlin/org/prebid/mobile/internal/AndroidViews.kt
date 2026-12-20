package org.prebid.mobile.internal

import android.app.Activity
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import kotlinx.coroutines.suspendCancellableCoroutine
import org.prebid.mobile.internal.rendering.PrebidBrowserActivity
import kotlin.coroutines.resume

internal actual class WeakRef<T : Any> actual constructor(value: T) {
    private val ref = java.lang.ref.WeakReference(value)
    actual fun get(): T? = ref.get()
}

internal class AndroidViewInspector(private val context: Context) : ViewInspector {

    override fun findWebView(root: Any): Any? = (root as? View)?.let(::findIn)

    override fun findWebViews(root: Any): List<Any> {
        val found = ArrayList<Any>()
        fun walk(view: View) {
            if (view is WebView) found += view
            if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        (root as? View)?.let(::walk)
        return found
    }

    // GAM's NativeCustomFormatAd, by reflection as in prebid-mobile-android: the SDK doesn't depend on GMA.
    override fun customNativeText(ad: Any, key: String): String? = runCatching {
        ad.javaClass.getMethod("getText", String::class.java).invoke(ad, key)?.toString()
    }.getOrNull()

    private fun findIn(view: View): WebView? {
        if (view is WebView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) findIn(view.getChildAt(i))?.let { return it }
        }
        return null
    }

    override suspend fun innerHtml(webView: Any): String? {
        val web = webView as? WebView ?: return null
        return suspendCancellableCoroutine { cont ->
            // The value is a JSON string literal: quotes inside the page come back escaped, which the
            // cache id pattern allows for.
            web.evaluateJavascript("document.body.innerHTML") { value ->
                if (cont.isActive) cont.resume(value?.takeIf { it != "null" })
            }
        }
    }

    override fun viewExposure(view: Any, focused: Boolean): ViewExposure {
        val v = view as? View ?: return ViewExposure.NONE
        if (!v.isShown || v.windowToken == null || (focused && !v.hasWindowFocus())) return ViewExposure.NONE
        val total = v.width.toLong() * v.height
        if (total <= 0) return ViewExposure.NONE
        val visible = Rect()
        if (!v.getGlobalVisibleRect(visible)) return ViewExposure.NONE
        // Like the original ViewExposureChecker: subtract the views drawn after it (siblings of it and of
        // its ancestors), e.g. an action bar laid over edge-to-edge content.
        val covers = ArrayList<Box>()
        var child: View = v
        var parent = v.parent as? ViewGroup
        while (parent != null) {
            for (i in parent.indexOfChild(child) + 1 until parent.childCount) collectCovers(parent.getChildAt(i), visible, covers)
            child = parent
            parent = parent.parent as? ViewGroup
        }
        // The view's top left in the same (global) coordinates as getGlobalVisibleRect.
        val inWindow = IntArray(2).also { v.getLocationInWindow(it) }
        val root = Rect().also { v.rootView.getGlobalVisibleRect(it) }
        val origin = (inWindow[0] + root.left).toDouble() to (inWindow[1] + root.top).toDouble()
        return ViewExposure.of(total.toDouble(), visible.box(), covers, origin, v.resources.displayMetrics.density.toDouble())
    }

    /** A view hides what is below it when it draws: a container without a background only through its children. */
    private fun collectCovers(view: View, target: Rect, out: MutableList<Box>) {
        if (view.visibility != View.VISIBLE || view.alpha < MIN_COVER_ALPHA) return
        // The ad's own close and skip buttons don't cover it, as in the original ViewExposureChecker.
        if (view.id == org.prebid.mobile.kmp.R.id.iv_close_interstitial || view.id == org.prebid.mobile.kmp.R.id.iv_skip) return
        val rect = Rect()
        if (!view.getGlobalVisibleRect(rect) || !Rect.intersects(rect, target)) return
        if (view is ViewGroup && view.background == null) {
            for (i in 0 until view.childCount) collectCovers(view.getChildAt(i), target, out)
        } else {
            out += rect.box()
        }
    }

    private fun Rect.box() = Box(left.toDouble(), top.toDouble(), right.toDouble(), bottom.toDouble())

    override fun watchNewScreens(): ScreenWatcher {
        val app = context.applicationContext as? Application ?: return NoScreens
        val callbacks = object : Application.ActivityLifecycleCallbacks, ScreenWatcher {
            private var latest: WeakRef<View>? = null
            override fun current(): Any? = latest?.get()
            override fun close() = app.unregisterActivityLifecycleCallbacks(this)
            override fun onActivityResumed(activity: Activity) {
                latest = WeakRef(activity.window.decorView)
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        }
        app.registerActivityLifecycleCallbacks(callbacks)
        return callbacks
    }

    override fun onClick(view: Any, action: () -> Unit): ClickRegistration {
        val v = view as View
        v.setOnClickListener { action() }
        val ref = WeakRef(v)
        // Like the original SDK: the listener replaces the view's own, and removing it leaves none.
        return ClickRegistration { ref.get()?.setOnClickListener(null) }
    }

    override fun openUrl(url: String): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            false
        }
    }

    override fun openInAppBrowser(url: String, onClosed: () -> Unit): Boolean =
        PrebidBrowserActivity.open(context, url, onClosed)

    override fun playVideo(url: String, onClosed: () -> Unit): Boolean =
        PrebidBrowserActivity.open(context, url, onClosed, video = true)

    private object NoScreens : ScreenWatcher {
        override fun current(): Any? = null
        override fun close() {}
    }
}
