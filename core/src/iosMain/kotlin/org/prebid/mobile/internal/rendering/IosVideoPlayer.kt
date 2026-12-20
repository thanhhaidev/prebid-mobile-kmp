@file:OptIn(ExperimentalForeignApi::class)

package org.prebid.mobile.internal.rendering

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import org.prebid.mobile.internal.TapTarget
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVKit.AVPlayerViewController
import platform.Foundation.NSURL
import platform.UIKit.UIColor
import platform.UIKit.UIModalPresentationFullScreen
import platform.UIKit.UIViewAutoresizingFlexibleHeight
import platform.UIKit.UIViewAutoresizingFlexibleLeftMargin
import platform.UIKit.UIViewAutoresizingFlexibleWidth
import platform.UIKit.UIView
import platform.UIKit.UIViewController
import platform.UIKit.accessibilityLabel
import platform.UIKit.addChildViewController
import platform.UIKit.didMoveToParentViewController

/**
 * The full-screen player of MRAID `playVideo`, as the native SDK's: a screen of the SDK with the platform's player
 * (`AVPlayerViewController`, playing at once) and the SDK's close button over it, which UI tests written against the
 * native SDK look for. [onClosed] runs once it closed.
 */
internal class IosVideoPlayer(url: NSURL, private val onClosed: () -> Unit) {
    private val player = AVPlayer(uRL = url)
    private val playerController = AVPlayerViewController().also { it.player = player }

    // The player is a child of the SDK's screen, which holds the close button: AVKit's own view isn't ours to add to.
    private val controller = UIViewController(nibName = null, bundle = null).apply {
        // Covering the ad: its own close button, under a resized ad, leaves the view hierarchy meanwhile.
        modalPresentationStyle = UIModalPresentationFullScreen
        view.backgroundColor = UIColor.blackColor
        addChildViewController(playerController)
        playerController.view.setFrame(view.bounds)
        playerController.view.autoresizingMask = UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight
        view.addSubview(playerController.view)
        playerController.didMoveToParentViewController(this)
    }
    private val closeTarget = TapTarget { controller.dismissViewControllerAnimated(true) { close() } }
    private var closed = false
    /** Resized ads, which sit on the window over any screen: hidden while the player shows, as the native SDK shows one. */
    private var hiddenResized: List<UIView> = emptyList()

    fun show(presenter: UIViewController) {
        hiddenResized = presenter.view.window?.subviews.orEmpty().filterIsInstance<PassThroughView>().filter { !it.hidden }
        hiddenResized.forEach { it.hidden = true }
        presenter.presentViewController(controller, animated = true) {
            addCloseButton()
            player.play()
        }
    }

    /** Once on screen, where the safe area is known. */
    private fun addCloseButton() {
        val view = controller.view
        val safe = view.window.safeInsets()
        val button = iconButton(closeTarget).apply {
            setFrame(view.bounds.useContents { ScreenLayout.expandedClose(size.width, safe) }.cgRect())
            showIcon(ButtonIcon.CLOSE)
            accessibilityLabel = "Close"
            setAccessibilityId(CLOSE_BUTTON_ID)
            autoresizingMask = UIViewAutoresizingFlexibleLeftMargin
        }
        view.addSubview(button)
    }

    private fun close() {
        if (closed) return
        closed = true
        player.pause()
        hiddenResized.forEach { it.hidden = false }
        hiddenResized = emptyList()
        onClosed()
    }
}
