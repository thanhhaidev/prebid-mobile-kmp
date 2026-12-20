@file:OptIn(ExperimentalForeignApi::class)

package org.prebid.mobile.internal.rendering

import kotlin.math.PI
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import org.prebid.mobile.InterstitialUi
import org.prebid.mobile.PlatformContext
import org.prebid.mobile.internal.TapTarget
import org.prebid.mobile.internal.measurement.FriendlyObstruction
import org.prebid.mobile.internal.measurement.ObstructionPurpose
import org.prebid.mobile.internal.video.IosVideoPlayer
import org.prebid.mobile.internal.video.VideoPlayer
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRect
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSSelectorFromString
import platform.QuartzCore.CAShapeLayer
import platform.QuartzCore.CATransaction
import platform.UIKit.NSTextAlignmentCenter
import platform.UIKit.UIAccessibilityTraitButton
import platform.UIKit.UIBezierPath
import platform.UIKit.UIButton
import platform.UIKit.UIButtonTypeCustom
import platform.UIKit.UIColor
import platform.UIKit.UIControlEventTouchUpInside
import platform.UIKit.UIControlStateNormal
import platform.UIKit.UIFont
import platform.UIKit.UIFontWeightMedium
import platform.UIKit.UILabel
import platform.UIKit.UIModalPresentationOverFullScreen
import platform.UIKit.UITapGestureRecognizer
import platform.UIKit.UIView
import platform.UIKit.UIViewAutoresizingFlexibleBottomMargin
import platform.UIKit.UIViewAutoresizingFlexibleHeight
import platform.UIKit.UIViewAutoresizingFlexibleLeftMargin
import platform.UIKit.UIViewAutoresizingFlexibleRightMargin
import platform.UIKit.UIViewAutoresizingFlexibleTopMargin
import platform.UIKit.UIViewAutoresizingFlexibleWidth
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.accessibilityLabel
import platform.UIKit.accessibilityTraits
import platform.UIKit.accessibilityValue
import platform.UIKit.isAccessibilityElement

/** Interstitials and rewarded ads are presented, full screen, from the app's view controller. */
internal object IosInterstitialUi : InterstitialUi {
    override val context: PlatformContext? get() = null
    override fun createPlayer(url: String): VideoPlayer = IosVideoPlayer(url)

    override fun present(presenter: Any?, host: FullScreenHost): Boolean {
        val from = presenter as? UIViewController ?: return false
        if (from.presentedViewController != null) return false
        val screen = IosFullScreen(host)
        from.presentViewController(screen.controller, animated = true) { host.onScreenReady(screen) }
        return true
    }
}

/**
 * The full-screen screen on iOS: a presented view controller showing one creative or video at a time, with the
 * SDK's close and sound buttons inside the safe area.
 */
private class IosFullScreen(private val host: FullScreenHost) : FullScreen {
    // As the native SDK: over the app, which stays in the view hierarchy beneath.
    val controller = AdScreenController().apply { modalPresentationStyle = UIModalPresentationOverFullScreen }
    private val root: UIView = controller.view.apply { backgroundColor = UIColor.blackColor }
    private val targets = mutableListOf<TapTarget>()
    // The native SDK's identifier, which UI tests written against it look for.
    private val closeButton = button { host.onCloseTapped() }.apply { setAccessibilityId(CLOSE_BUTTON_ID) }
    private val soundButton = button { host.onSoundTapped() }
    private val progressRing = ProgressRing()
    private val watchAgainButton = watchAgainButton(TapTarget { host.onWatchAgainTapped() }.also { targets += it })
    private var content: UIView? = null
    private var buttonLayout = ButtonLayout()

    init {
        closeButton.hidden = true
        soundButton.hidden = true
        root.addSubview(closeButton)
        root.addSubview(soundButton)
        progressRing.view.hidden = true
        watchAgainButton.hidden = true
        root.addSubview(progressRing.view)
        root.addSubview(watchAgainButton)
    }

    private fun button(onTap: () -> Unit): UIButton = iconButton(TapTarget(onTap).also { targets += it })

    /** The buttons where [ScreenLayout.fullScreenButtons] puts them, inside the safe area (notch, Dynamic Island). */
    private fun placeButtons() {
        val safe = root.window.safeInsets()
        val frames = root.bounds.useContents { ScreenLayout.fullScreenButtons(size.width, size.height, safe, buttonLayout) }
        closeButton.setFrame(frames.close.cgRect())
        soundButton.setFrame(frames.sound.cgRect())
        closeButton.fitIcon()
        soundButton.fitIcon()
        progressRing.view.setFrame(frames.progressRing.cgRect())
        val closeLeft = buttonLayout.isLeft
        val leftMask = UIViewAutoresizingFlexibleRightMargin or UIViewAutoresizingFlexibleBottomMargin
        val rightMask = UIViewAutoresizingFlexibleLeftMargin or UIViewAutoresizingFlexibleBottomMargin
        closeButton.autoresizingMask = if (closeLeft) leftMask else rightMask
        soundButton.autoresizingMask = if (closeLeft) rightMask else leftMask
        root.bounds.useContents { watchAgainButton.center = CGPointMake(size.width / 2, size.height / 2) }
        progressRing.view.autoresizingMask = UIViewAutoresizingFlexibleRightMargin or UIViewAutoresizingFlexibleTopMargin
        root.bringSubviewToFront(closeButton)
        root.bringSubviewToFront(soundButton)
        root.bringSubviewToFront(progressRing.view)
        root.bringSubviewToFront(watchAgainButton)
    }

    private fun replaceContent(view: UIView) {
        controller.onLayout = null
        content?.removeFromSuperview()
        content = view
        root.insertSubview(view, atIndex = 0)
        placeButtons()
    }

    override fun showCreative(session: DisplaySession) {
        // The creative at its own size in the middle of the screen, as the native SDKs show it.
        val frame = { root.bounds.useContents { fullScreenFrame(session.ad.width, session.ad.height, MraidRect(0, 0, size.width.toInt(), size.height.toInt())) } }
        val surface = IosCreativeSurface(session, root) { frame().cgRect() }
        surface.adView.autoresizingMask = UIViewAutoresizingFlexibleLeftMargin or UIViewAutoresizingFlexibleRightMargin or
            UIViewAutoresizingFlexibleTopMargin or UIViewAutoresizingFlexibleBottomMargin
        replaceContent(surface.adView)
        // At its size in the screen's new bounds after a rotation, scaled down where it no longer fits.
        controller.onLayout = { surface.adView.setFrame(frame().cgRect()) }
        session.start(surface)
    }

    override fun showVideo(player: VideoPlayer) {
        val view = player.view as UIView
        view.setFrame(root.bounds)
        view.autoresizingMask = UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight
        val target = TapTarget { host.onVideoTapped() }.also { targets += it }
        view.addGestureRecognizer(UITapGestureRecognizer(target, NSSelectorFromString("onTap")))
        replaceContent(view)
    }

    override fun setCloseButton(mode: CloseMode, countdownSeconds: Int, skips: Boolean) {
        val face = CloseButtonFace.of(mode, skips)
        closeButton.hidden = face.icon == null
        face.icon?.let { closeButton.showIcon(it) }
        closeButton.accessibilityLabel = face.description
        // Invisible, still tappable: MRAID 2.0 keeps a close region even when the creative draws its own.
        closeButton.setIconHidden(mode == CloseMode.TRANSPARENT)
    }

    override fun setButtonLayout(layout: ButtonLayout) {
        buttonLayout = layout
        placeButtons()
    }

    override fun setSoundButton(visible: Boolean, muted: Boolean) {
        soundButton.hidden = !visible
        val face = SoundButtonFace.of(muted)
        soundButton.showIcon(face.icon)
        soundButton.accessibilityLabel = face.description
    }

    override fun setProgress(remainingMillis: Long?, totalMillis: Long) {
        if (remainingMillis == null || totalMillis <= 0) {
            progressRing.view.hidden = true
            return
        }
        progressRing.update(remainingMillis, totalMillis)
        progressRing.view.hidden = false
    }

    override fun setWatchAgain(visible: Boolean) {
        watchAgainButton.hidden = !visible
        if (visible) placeButtons()
    }

    override fun friendlyObstructions(): List<FriendlyObstruction> = listOf(
        FriendlyObstruction(closeButton, ObstructionPurpose.CLOSE_AD, "Close button"),
        FriendlyObstruction(soundButton, ObstructionPurpose.MEDIA_CONTROLS, "Mute button"),
        FriendlyObstruction(progressRing.view, ObstructionPurpose.MEDIA_CONTROLS, "Progress bar"),
        FriendlyObstruction(watchAgainButton, ObstructionPurpose.MEDIA_CONTROLS, "Watch Again button"),
    )

    override fun dismiss() {
        controller.presentingViewController?.dismissViewControllerAnimated(true, completion = null)
    }

}

/** UIKit's safe area of the window, or none. */
internal fun UIWindow?.safeInsets(): SafeInsets =
    this?.safeAreaInsets?.useContents { SafeInsets(top, left, bottom, right) } ?: SafeInsets()

internal fun LayoutRect.cgRect(): CValue<CGRect> = CGRectMake(x, y, width, height)

/**
 * iOS's video countdown (`CircularProgressBarView`): a dark disc with a white ring that empties as the time runs out
 * and the seconds left in the middle.
 */
/** iOS's Watch Again: a text button, to put in the middle of the video ([target] holds its action). */
internal fun watchAgainButton(target: TapTarget): UIButton = UIButton.buttonWithType(UIButtonTypeCustom).apply {
    setTitle("Watch Again", forState = UIControlStateNormal)
    setTitleColor(UIColor.whiteColor, forState = UIControlStateNormal)
    titleLabel?.font = UIFont.systemFontOfSize(18.0)
    backgroundColor = UIColor.blackColor.colorWithAlphaComponent(0.6)
    layer.cornerRadius = 8.0
    accessibilityLabel = "Watch Again"
    addTarget(target, NSSelectorFromString("onTap"), UIControlEventTouchUpInside)
    sizeToFit()
    // 20 pt on the sides and 10 pt above and below the title, as iOS's button.
    val (w, h) = frame.useContents { size.width to size.height }
    setFrame(CGRectMake(0.0, 0.0, w + 40.0, h + 20.0))
    autoresizingMask = UIViewAutoresizingFlexibleLeftMargin or UIViewAutoresizingFlexibleRightMargin or
        UIViewAutoresizingFlexibleTopMargin or UIViewAutoresizingFlexibleBottomMargin
}

private class ProgressRing {
    val view = UIView(CGRectMake(0.0, 0.0, ScreenLayout.RING_SIZE, ScreenLayout.RING_SIZE)).apply {
        backgroundColor = UIColor.colorWithRed(51.0 / 255, 51.0 / 255, 51.0 / 255, 0.75)
        layer.cornerRadius = ScreenLayout.RING_SIZE / 2
        isAccessibilityElement = true
        // The native SDK's `CircularProgressBarView`: UI tests look for a button with this name and the seconds left
        // as its value.
        setAccessibilityId(PROGRESS_RING_ID)
        accessibilityTraits = UIAccessibilityTraitButton
    }
    private val ring = CAShapeLayer().apply {
        val inset = 3.0
        val side = ScreenLayout.RING_SIZE - 2 * inset
        // Starts at the top and runs clockwise.
        path = UIBezierPath.bezierPathWithArcCenter(
            CGPointMake(ScreenLayout.RING_SIZE / 2, ScreenLayout.RING_SIZE / 2), side / 2, -PI / 2, 3 * PI / 2, true,
        ).CGPath
        strokeColor = UIColor.whiteColor.CGColor
        fillColor = UIColor.clearColor.CGColor
        lineWidth = 2.0
    }
    private val label = UILabel(CGRectMake(0.0, 0.0, ScreenLayout.RING_SIZE, ScreenLayout.RING_SIZE)).apply {
        textColor = UIColor.whiteColor
        font = UIFont.systemFontOfSize(16.0, weight = UIFontWeightMedium)
        textAlignment = NSTextAlignmentCenter
    }

    init {
        view.layer.addSublayer(ring)
        view.addSubview(label)
    }

    fun update(remainingMillis: Long, totalMillis: Long) {
        val countdown = CountdownRing.of(remainingMillis, totalMillis)
        label.text = countdown.seconds.toString()
        view.accessibilityLabel = countdown.description
        view.accessibilityValue = countdown.seconds.toString()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        ring.strokeEnd = countdown.fraction
        CATransaction.commit()
    }
}
