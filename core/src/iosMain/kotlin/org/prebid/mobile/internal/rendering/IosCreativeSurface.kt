@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package org.prebid.mobile.internal.rendering

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import org.prebid.mobile.internal.IosViewInspector
import org.prebid.mobile.internal.TapTarget
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.outputVolume
import platform.CoreGraphics.CGPoint
import platform.CoreGraphics.CGRect
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSError
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.Foundation.setValue
import platform.UIKit.UIButton
import platform.UIKit.UIColor
import platform.UIKit.UIEvent
import platform.UIKit.UIInterfaceOrientationMaskLandscape
import platform.UIKit.UIInterfaceOrientationMaskPortrait
import platform.UIKit.UIInterfaceOrientationMaskPortraitUpsideDown
import platform.UIKit.UIModalPresentationOverFullScreen
import platform.UIKit.UIResponder
import platform.UIKit.UIScreen
import platform.UIKit.UIView
import platform.UIKit.UIViewAutoresizingFlexibleHeight
import platform.UIKit.UIViewAutoresizingFlexibleLeftMargin
import platform.UIKit.UIViewAutoresizingFlexibleWidth
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.accessibilityLabel
import platform.UIKit.supportedInterfaceOrientations
import platform.WebKit.WKAudiovisualMediaTypeNone
import platform.WebKit.WKNavigation
import platform.WebKit.WKNavigationAction
import platform.WebKit.WKNavigationActionPolicy
import platform.WebKit.WKNavigationDelegateProtocol
import platform.WebKit.WKNavigationTypeLinkActivated
import platform.WebKit.WKScriptMessage
import platform.WebKit.WKScriptMessageHandlerProtocol
import platform.WebKit.WKUIDelegateProtocol
import platform.WebKit.WKUserContentController
import platform.WebKit.WKUserScript
import platform.WebKit.WKUserScriptInjectionTime
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.WebKit.WKWindowFeatures
import platform.darwin.NSObject

/**
 * A `WKWebView` showing one creative. [home] is where the web view lives in the default state (the `BannerView`
 * or the interstitial's view), [homeFrame] its frame there.
 */
internal class IosCreativeSurface(
    private val session: DisplaySession,
    private val home: UIView,
    private val homeFrame: () -> CValue<CGRect>,
) : CreativeSurface {
    private val handler = Handler()
    private var expandedController: UIViewController? = null
    private var resizeContainer: UIView? = null
    private var closeButton: UIButton? = null
    private var closeTarget: TapTarget? = null
    private var twoPart: TwoPartWebView? = null
    private var destroyed = false

    override val webView: WKWebView = WKWebView(
        frame = homeFrame(),
        configuration = WKWebViewConfiguration().apply {
            allowsInlineMediaPlayback = true
            mediaTypesRequiringUserActionForPlayback = WKAudiovisualMediaTypeNone
            userContentController = WKUserContentController().apply { addScriptMessageHandler(handler, MESSAGE_HANDLER) }
        },
    ).apply {
        setAccessibilityId(INTERNAL_WEB_VIEW_ID)
        autoresizingMask = UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight
        opaque = false
        backgroundColor = UIColor.clearColor
        scrollView.scrollEnabled = false
        scrollView.bounces = false
        navigationDelegate = handler
        UIDelegate = handler
    }

    /**
     * As the native SDK's `PBMWebView`: a view holding the [webView], which UI tests written against the native SDK
     * look for. It is what moves between the ad's home, the expanded screen and the resized frame.
     */
    val adView: UIView = UIView(frame = homeFrame()).apply {
        setAccessibilityId(WEB_VIEW_ID)
        backgroundColor = UIColor.clearColor
        webView.setFrame(bounds)
        addSubview(webView)
    }

    /** WebKit callbacks. WebKit keeps the message handler, so it must not keep the surface alive past destroy(). */
    private inner class Handler : NSObject(), WKScriptMessageHandlerProtocol, WKNavigationDelegateProtocol, WKUIDelegateProtocol {
        var loaded = false

        override fun userContentController(userContentController: WKUserContentController, didReceiveScriptMessage: WKScriptMessage) {
            (didReceiveScriptMessage.body as? String)?.let { if (!destroyed) session.onMessage(it) }
        }

        override fun webView(webView: WKWebView, didFinishNavigation: WKNavigation?) {
            if (loaded) return
            loaded = true
            session.onPageLoaded()
        }

        override fun webView(webView: WKWebView, didFailProvisionalNavigation: WKNavigation?, withError: NSError) {
            if (!loaded) session.onRenderFailed("The creative failed to load: ${withError.localizedDescription}")
        }

        override fun webViewWebContentProcessDidTerminate(webView: WKWebView) {
            session.onRenderFailed("The web view's content process terminated.")
        }

        override fun webView(
            webView: WKWebView,
            decidePolicyForNavigationAction: WKNavigationAction,
            decisionHandler: (WKNavigationActionPolicy) -> Unit,
        ) {
            val action = decidePolicyForNavigationAction
            val mainFrame = action.targetFrame?.mainFrame ?: true
            if (!loaded || !mainFrame) {
                decisionHandler(WKNavigationActionPolicy.WKNavigationActionPolicyAllow)
                return
            }
            // The creative never navigates away inside the ad. A link the user tapped is a click-through;
            // any other navigation (an automatic redirect) is just blocked.
            decisionHandler(WKNavigationActionPolicy.WKNavigationActionPolicyCancel)
            action.request.URL?.absoluteString?.let { session.onNavigation(it, byUser = action.navigationType == WKNavigationTypeLinkActivated) }
        }

        // window.open: WebKit only allows it after a user gesture, so it is a click-through.
        override fun webView(
            webView: WKWebView,
            createWebViewWithConfiguration: WKWebViewConfiguration,
            forNavigationAction: WKNavigationAction,
            windowFeatures: WKWindowFeatures,
        ): WKWebView? {
            forNavigationAction.request.URL?.absoluteString?.let(session::onLinkClicked)
            return null
        }
    }

    override fun load(html: String) {
        webView.loadHTMLString(html, baseURL = NSURL.URLWithString(BASE_URL))
    }

    override fun evaluate(script: String) {
        if (!destroyed) webView.evaluateJavaScript(script, completionHandler = null)
    }

    // region MRAID geometry, in points

    private fun UIView.windowRect(): MraidRect? {
        if (window == null) return null
        return convertRect(bounds, toView = null).useContents {
            MraidRect(origin.x.toInt(), origin.y.toInt(), size.width.toInt(), size.height.toInt())
        }
    }

    override fun metrics(): MraidMetrics {
        val screen = UIScreen.mainScreen.bounds.useContents { MraidRect(0, 0, size.width.toInt(), size.height.toInt()) }
        val window = adView.window ?: home.window ?: IosViewInspector.keyWindow()
        val max = window?.let { w ->
            w.safeAreaLayoutGuide.layoutFrame.useContents {
                MraidRect(origin.x.toInt(), origin.y.toInt(), size.width.toInt(), size.height.toInt())
            }
        } ?: screen
        val default = home.windowRect() ?: MraidRect(0, 0, 0, 0)
        val current = adView.windowRect() ?: default
        return MraidMetrics(screen, max, default, current)
    }

    // endregion
    // region expand / resize / collapse

    override fun expand(twoPart: TwoPartPage?): Boolean {
        val presenter = IosViewInspector.topViewController() ?: return false
        removeResizeContainer()
        val controller = AdScreenController()
        // As the native SDK: over the app, which stays in the view hierarchy beneath.
        controller.modalPresentationStyle = UIModalPresentationOverFullScreen
        controller.view.backgroundColor = UIColor.blackColor
        val shown = if (twoPart == null) {
            adView.removeFromSuperview()
            adView
        } else {
            // Two-part: the ad stays in its place (back from resized) and the page loads in a web view of its own.
            if (adView.superview !== home) moveHome()
            TwoPartWebView(twoPart).also { this.twoPart = it }.webView
        }
        shown.setFrame(controller.view.bounds)
        shown.autoresizingMask = UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight
        controller.view.addSubview(shown)
        addCloseButton(controller.view, closeButtonFrame(controller.view, presenter.view.window), flexibleLeft = true)
        expandedController = controller
        presenter.presentViewController(controller, animated = true, completion = null)
        return true
    }

    override fun resize(frame: MraidRect, closePosition: ClosePosition): Boolean {
        val window = adView.window ?: home.window ?: return false
        removeResizeContainer()
        adView.removeFromSuperview()
        // Covers the window but only the ad and its close region take touches: the app stays usable around it.
        val container = PassThroughView(window.bounds)
        adView.autoresizingMask = 0u
        adView.setFrame(CGRectMake(frame.x.toDouble(), frame.y.toDouble(), frame.width.toDouble(), frame.height.toDouble()))
        container.addSubview(adView)
        val close = MraidController.closeRegion(frame, closePosition)
        addCloseButton(container, CGRectMake(close.x.toDouble(), close.y.toDouble(), close.width.toDouble(), close.height.toDouble()), flexibleLeft = false)
        // The creative draws its own close control for resized ads; the SDK's region stays tappable.
        closeButton?.setIconHidden(true)
        window.addSubview(container)
        resizeContainer = container
        return true
    }

    override fun collapse() {
        twoPart?.destroy()
        twoPart = null
        expandedController?.dismissViewControllerAnimated(true, completion = null)
        expandedController = null
        removeResizeContainer()
        closeButton?.removeFromSuperview()
        closeButton = null
        moveHome()
    }

    private fun moveHome() {
        adView.removeFromSuperview()
        adView.autoresizingMask = 0u
        adView.setFrame(homeFrame())
        home.addSubview(adView)
    }

    /** The page of a two-part expand, with the SDK's mraid.js (and MRAID_ENV) before its own scripts. */
    private inner class TwoPartWebView(private val page: TwoPartPage) : TwoPartView {
        private val handler = TwoPartHandler()
        private var gone = false

        override val webView: WKWebView = WKWebView(
            frame = UIScreen.mainScreen.bounds,
            configuration = WKWebViewConfiguration().apply {
                allowsInlineMediaPlayback = true
                mediaTypesRequiringUserActionForPlayback = WKAudiovisualMediaTypeNone
                userContentController = WKUserContentController().apply {
                    addUserScript(WKUserScript(TwoPartPage.script(), WKUserScriptInjectionTime.WKUserScriptInjectionTimeAtDocumentStart, true))
                    addScriptMessageHandler(handler, MESSAGE_HANDLER)
                }
            },
        ).apply {
            navigationDelegate = handler
        }

        private inner class TwoPartHandler : NSObject(), WKScriptMessageHandlerProtocol, WKNavigationDelegateProtocol {
            var loaded = false

            override fun userContentController(userContentController: WKUserContentController, didReceiveScriptMessage: WKScriptMessage) {
                (didReceiveScriptMessage.body as? String)?.let { if (!gone) page.onMessage(it) }
            }

            override fun webView(webView: WKWebView, didFinishNavigation: WKNavigation?) {
                if (gone || loaded) return
                loaded = true
                page.onPageLoaded()
            }

            override fun webView(
                webView: WKWebView,
                decidePolicyForNavigationAction: WKNavigationAction,
                decisionHandler: (WKNavigationActionPolicy) -> Unit,
            ) {
                val action = decidePolicyForNavigationAction
                val mainFrame = action.targetFrame?.mainFrame ?: true
                // Redirects of the page itself load; once it loaded, as in the ad.
                if (!loaded || !mainFrame) {
                    decisionHandler(WKNavigationActionPolicy.WKNavigationActionPolicyAllow)
                    return
                }
                decisionHandler(WKNavigationActionPolicy.WKNavigationActionPolicyCancel)
                action.request.URL?.absoluteString?.let { page.onNavigation(it, byUser = action.navigationType == WKNavigationTypeLinkActivated) }
            }

            override fun webViewWebContentProcessDidTerminate(webView: WKWebView) {
                page.collapse()
            }
        }

        init {
            page.attach(this)
            NSURL.URLWithString(page.url)?.let { webView.loadRequest(NSURLRequest.requestWithURL(it)) }
        }

        override fun evaluate(script: String) {
            if (!gone) webView.evaluateJavaScript(script, completionHandler = null)
        }

        override fun metrics(): MraidMetrics {
            val screen = UIScreen.mainScreen.bounds.useContents { MraidRect(0, 0, size.width.toInt(), size.height.toInt()) }
            val current = webView.windowRect() ?: screen
            return MraidMetrics(screen, current, current, current)
        }

        fun destroy() {
            if (gone) return
            gone = true
            page.detach()
            webView.configuration.userContentController.removeScriptMessageHandlerForName(MESSAGE_HANDLER)
            webView.navigationDelegate = null
            webView.stopLoading()
            webView.removeFromSuperview()
        }
    }

    private fun removeResizeContainer() {
        resizeContainer?.removeFromSuperview()
        resizeContainer = null
    }

    // endregion
    // region close button

    /** Top-right corner of a full-screen [parent], inside the safe area of [window] (notch, status bar). */
    fun closeButtonFrame(parent: UIView, window: UIWindow?): CValue<CGRect> {
        val safe = window.safeInsets()
        return parent.bounds.useContents { ScreenLayout.expandedClose(size.width, safe) }.cgRect()
    }

    /** The SDK's close control, for interstitials and expanded / resized ads. */
    fun addCloseButton(parent: UIView, frame: CValue<CGRect>, flexibleLeft: Boolean) {
        closeButton?.removeFromSuperview()
        val target = TapTarget { session.onCloseTapped() }
        val button = iconButton(target).apply {
            setFrame(frame)
            showIcon(ButtonIcon.CLOSE)
            accessibilityLabel = "Close"
            setAccessibilityId(CLOSE_BUTTON_ID)
            if (flexibleLeft) autoresizingMask = UIViewAutoresizingFlexibleLeftMargin
        }
        parent.addSubview(button)
        closeButton = button
        closeTarget = target
    }

    // endregion
    // region MRAID 3 environment

    /**
     * As iOS: `sms`, `tel`, `location` and inline video. Unlike iOS, `calendar` on iOS 17 and later, and
     * `storePicture` when the app declares `NSPhotoLibraryAddUsageDescription`.
     */
    override fun mraidSupports(): Map<String, Boolean> =
        DEFAULT_MRAID_SUPPORTS + mapOf(
            "sms" to true, "tel" to true, "location" to true,
            "calendar" to IosMraidDevice.canCreateCalendarEvents(),
            "storePicture" to IosMraidDevice.canStorePictures(),
        )

    override fun storePicture(url: String, onFailed: (String) -> Unit) = !destroyed && IosMraidDevice.storePicture(url, onFailed)

    override fun createCalendarEvent(event: MraidCalendarEvent) = !destroyed && IosMraidDevice.createCalendarEvent(event)

    /** The expanded screen, or the interstitial's; dismissing it gives the app its orientations back. */
    override fun lockOrientation(lock: OrientationLock?) {
        if (destroyed) return
        val screen = expandedController as? AdScreenController ?: generateSequence<UIResponder>(home) { it.nextResponder }
            .firstNotNullOfOrNull { it as? AdScreenController } ?: return
        screen.lock(lock)
    }

    /** As iOS: the audio session's output volume. */
    override fun audioVolume(): Double? = AVAudioSession.sharedInstance().outputVolume * 100.0

    /** As iOS: locked when the top screen supports only portrait or only landscape orientations. */
    override fun orientationLocked(): Boolean {
        val mask = IosViewInspector.topViewController()?.supportedInterfaceOrientations() ?: return false
        val portrait = mask and (UIInterfaceOrientationMaskPortrait or UIInterfaceOrientationMaskPortraitUpsideDown) != 0uL
        val landscape = mask and UIInterfaceOrientationMaskLandscape != 0uL
        return !portrait || !landscape
    }

    // endregion

    override fun hide() {
        adView.hidden = true
    }

    override fun destroy() {
        if (destroyed) return
        destroyed = true
        twoPart?.destroy()
        twoPart = null
        expandedController?.dismissViewControllerAnimated(false, completion = null)
        expandedController = null
        removeResizeContainer()
        closeButton?.removeFromSuperview()
        webView.configuration.userContentController.removeScriptMessageHandlerForName(MESSAGE_HANDLER)
        webView.navigationDelegate = null
        webView.UIDelegate = null
        webView.stopLoading()
        adView.removeFromSuperview()
    }

    companion object {
        const val BASE_URL = "https://prebid.org/"
        const val MESSAGE_HANDLER = "prebidMraid"
        const val CLOSE_SIZE = ScreenLayout.BUTTON_SIZE
    }
}

internal fun MraidRect.cgRect(): CValue<CGRect> = CGRectMake(x.toDouble(), y.toDouble(), width.toDouble(), height.toDouble())

/** A full-window layer that lets touches through except on its subviews. */
internal class PassThroughView(frame: CValue<CGRect>) : UIView(frame) {
    override fun hitTest(point: CValue<CGPoint>, withEvent: UIEvent?): UIView? {
        val hit = super.hitTest(point, withEvent)
        return if (hit === this) null else hit
    }
}

/** The native SDK's accessibility identifiers (`PrebidConstants`), which UI tests written against it look for. */
internal const val CLOSE_BUTTON_ID = "PBMCloseButton"
internal const val WEB_VIEW_ID = "PBMWebView"
internal const val INTERNAL_WEB_VIEW_ID = "PBMInternalWebViewAccessibilityIdentifier"
internal const val PROGRESS_RING_ID = "CircularProgressView"

/**
 * `accessibilityIdentifier`, set by key: UIView adopts its protocol in a category Kotlin doesn't see on the class, and a
 * cast to the protocol fails at run time.
 */
internal fun UIView.setAccessibilityId(id: String) {
    setValue(id, forKey = "accessibilityIdentifier")
}
