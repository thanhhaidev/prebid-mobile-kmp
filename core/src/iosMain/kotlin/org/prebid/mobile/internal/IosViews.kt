@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class, ExperimentalNativeApi::class)

package org.prebid.mobile.internal

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.useContents
import kotlinx.coroutines.suspendCancellableCoroutine
import org.prebid.mobile.internal.rendering.IosVideoPlayer
import platform.CoreGraphics.CGColorGetAlpha
import platform.CoreGraphics.CGRectIsNull
import platform.Foundation.NSSelectorFromString
import platform.Foundation.NSURL
import platform.SafariServices.SFSafariViewController
import platform.SafariServices.SFSafariViewControllerDelegateProtocol
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationState
import platform.UIKit.UIGestureRecognizer
import platform.UIKit.UIGestureRecognizerDelegateProtocol
import platform.UIKit.UITapGestureRecognizer
import platform.UIKit.UIView
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.WebKit.WKWebView
import platform.darwin.NSObject
import kotlin.coroutines.resume
import kotlin.experimental.ExperimentalNativeApi

internal actual class WeakRef<T : Any> actual constructor(value: T) {
    private val ref = kotlin.native.ref.WeakReference(value)
    actual fun get(): T? = ref.get()
}

internal object IosViewInspector : ViewInspector {

    override fun findWebView(root: Any): Any? = (root as? UIView)?.let(::findIn)

    override fun findWebViews(root: Any): List<Any> {
        val found = ArrayList<Any>()
        fun walk(view: UIView) {
            if (view is WKWebView) found += view
            for (child in view.subviews) (child as? UIView)?.let(::walk)
        }
        (root as? UIView)?.let(::walk)
        return found
    }

    // GADCustomNativeAd's `stringForKey:`, by selector: the SDK doesn't depend on GMA.
    override fun customNativeText(ad: Any, key: String): String? {
        val obj = ad as? platform.darwin.NSObject ?: return null
        val selector = platform.objc.sel_registerName("stringForKey:")
        if (!obj.respondsToSelector(selector)) return null
        return obj.performSelector(selector, withObject = key) as? String
    }

    private fun findIn(view: UIView): WKWebView? {
        if (view is WKWebView) return view
        for (child in view.subviews) (child as? UIView)?.let(::findIn)?.let { return it }
        return null
    }

    override suspend fun innerHtml(webView: Any): String? {
        val web = webView as? WKWebView ?: return null
        return suspendCancellableCoroutine { cont ->
            web.evaluateJavaScript("document.body.innerHTML") { result, _ ->
                if (cont.isActive) cont.resume(result as? String)
            }
        }
    }

    override fun viewExposure(view: Any, focused: Boolean): ViewExposure {
        val v = view as? UIView ?: return ViewExposure.NONE
        val window = v.window ?: return ViewExposure.NONE
        if (focused && UIApplication.sharedApplication.applicationState != UIApplicationState.UIApplicationStateActive) {
            return ViewExposure.NONE
        }
        var node: UIView? = v
        while (node != null) {
            if (node.hidden || node.alpha <= 0.01) return ViewExposure.NONE
            node = node.superview
        }
        val total = v.bounds.useContents { size.width * size.height }
        if (total <= 0.0) return ViewExposure.NONE
        val frame = v.boxInWindow() ?: return ViewExposure.NONE
        val visible = frame.intersect(window.bounds.useContents { Box(origin.x, origin.y, origin.x + size.width, origin.y + size.height) })
            ?: return ViewExposure.NONE
        // Subtract the views drawn above it: later siblings of it and of its ancestors.
        val covers = ArrayList<Box>()
        var child: UIView = v
        var parent = v.superview
        while (parent != null) {
            val siblings = parent.subviews
            for (i in siblings.indexOf(child) + 1 until siblings.size) collectCovers(siblings[i] as UIView, visible, covers)
            child = parent
            parent = parent.superview
        }
        return ViewExposure.of(total, visible, covers, frame.left to frame.top, 1.0)
    }

    /**
     * A view hides what is below it where it draws. A view with a clear background draws only through its layer's
     * contents (a label's text, an image, `draw(_:)`) or layers of its own; otherwise it hides things only through its
     * subviews. Full-screen overlays that draw nothing, like the `FloatingBarHostingView` iOS 26 lays over every
     * navigation controller, so hide nothing.
     */
    private fun collectCovers(view: UIView, target: Box, out: MutableList<Box>) {
        if (view.hidden || view.alpha < MIN_COVER_ALPHA) return
        val box = view.boxInWindow()?.intersect(target) ?: return
        val clear = view.backgroundColor?.let { CGColorGetAlpha(it.CGColor) == 0.0 } ?: true
        if (!clear || view.drawsItself()) {
            out += box
        } else {
            view.subviews.forEach { collectCovers(it as UIView, target, out) }
        }
    }

    private fun UIView.drawsItself(): Boolean {
        if (layer.contents != null) return true
        val sublayers = layer.sublayers ?: return false
        val subviewLayers = subviews.map { (it as UIView).layer }.toSet()
        return sublayers.any { it !in subviewLayers }
    }

    private fun UIView.boxInWindow(): Box? {
        val rect = convertRect(bounds, toView = null)
        if (CGRectIsNull(rect)) return null
        return rect.useContents { Box(origin.x, origin.y, origin.x + size.width, origin.y + size.height) }
    }

    override fun watchNewScreens(): ScreenWatcher {
        val initial = topViewController()?.let { WeakRef<UIViewController>(it) }
        return object : ScreenWatcher {
            override fun current(): Any? {
                val top = topViewController() ?: return null
                return if (top === initial?.get()) null else top.view
            }
            override fun close() {}
        }
    }

    fun keyWindow(): UIWindow? =
        UIApplication.sharedApplication.windows.filterIsInstance<UIWindow>().firstOrNull { it.isKeyWindow() }

    fun topViewController(): UIViewController? {
        var top = keyWindow()?.rootViewController ?: return null
        while (true) top = top.presentedViewController ?: return top
    }

    override fun onClick(view: Any, action: () -> Unit): ClickRegistration {
        val target = TapTarget(action)
        val v = view as UIView
        v.userInteractionEnabled = true
        val recognizer = UITapGestureRecognizer(target, NSSelectorFromString("onTap"))
        v.addGestureRecognizer(recognizer)
        val ref = WeakRef(v)
        // The recognizer doesn't retain its target: the registration does, until it is removed.
        return ClickRegistration {
            ref.get()?.removeGestureRecognizer(recognizer)
            recognizer.removeTarget(target, null)
        }
    }

    /** Like iOS `TouchTrackingOverlayView`: the creative still gets the tap; the recognizer only listens. */
    override fun onTapThrough(view: Any, action: () -> Unit): ClickRegistration {
        val target = PassThroughTapTarget(action)
        val v = view as UIView
        val recognizer = UITapGestureRecognizer(target, NSSelectorFromString("onTap"))
        recognizer.cancelsTouchesInView = false
        recognizer.delaysTouchesEnded = false
        recognizer.delegate = target
        v.addGestureRecognizer(recognizer)
        val ref = WeakRef(v)
        return ClickRegistration {
            ref.get()?.removeGestureRecognizer(recognizer)
            recognizer.removeTarget(target, null)
        }
    }

    override fun openUrl(url: String): Boolean {
        val nsUrl = NSURL.URLWithString(url) ?: return false
        val app = UIApplication.sharedApplication
        if (!app.canOpenURL(nsUrl)) return false
        app.openURL(nsUrl, options = emptyMap<Any?, Any>(), completionHandler = null)
        return true
    }

    /** As iOS: an `SFSafariViewController` presented over the top screen. */
    override fun openInAppBrowser(url: String, onClosed: () -> Unit): Boolean {
        val nsUrl = NSURL.URLWithString(url) ?: return false
        val presenter = topViewController() ?: return false
        val safari = SFSafariViewController(nsUrl)
        val delegate = BrowserDelegate { closed ->
            openBrowsers.remove(closed)
            onClosed()
        }
        // The controller keeps its delegate weakly: held here until the browser closes.
        openBrowsers += delegate
        safari.delegate = delegate
        presenter.presentViewController(safari, animated = true, completion = null)
        return true
    }

    private val openBrowsers = HashSet<BrowserDelegate>()

    override fun playVideo(url: String, onClosed: () -> Unit): Boolean {
        val nsUrl = NSURL.URLWithString(url) ?: return false
        val presenter = topViewController() ?: return false
        lateinit var player: IosVideoPlayer
        player = IosVideoPlayer(nsUrl) {
            openPlayers.remove(player)
            onClosed()
        }
        // Held here until the player closes.
        openPlayers += player
        player.show(presenter)
        return true
    }

    private val openPlayers = HashSet<IosVideoPlayer>()
}

internal class BrowserDelegate(private val onFinish: (BrowserDelegate) -> Unit) :
    NSObject(), SFSafariViewControllerDelegateProtocol {
    private var finished = false

    override fun safariViewControllerDidFinish(controller: SFSafariViewController) {
        if (finished) return
        finished = true
        onFinish(this)
    }
}

internal class PassThroughTapTarget(private val action: () -> Unit) : NSObject(), UIGestureRecognizerDelegateProtocol {
    @ObjCAction
    fun onTap() = action()

    override fun gestureRecognizer(
        gestureRecognizer: UIGestureRecognizer,
        shouldRecognizeSimultaneouslyWithGestureRecognizer: UIGestureRecognizer,
    ): Boolean = true
}

internal class TapTarget(private val action: () -> Unit) : NSObject() {
    @ObjCAction
    fun onTap() = action()
}
