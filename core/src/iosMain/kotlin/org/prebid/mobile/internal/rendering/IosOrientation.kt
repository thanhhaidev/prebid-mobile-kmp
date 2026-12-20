package org.prebid.mobile.internal.rendering

import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.interpretObjCPointerOrNull
import kotlinx.cinterop.rawValue
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.staticCFunction
import org.prebid.mobile.internal.PrebidLog
import platform.Foundation.NSNumber
import platform.Foundation.NSOperatingSystemVersion
import platform.Foundation.NSProcessInfo
import platform.Foundation.setValue
import platform.UIKit.UIApplication
import platform.UIKit.UIDevice
import platform.UIKit.UIInterfaceOrientation
import platform.UIKit.UIInterfaceOrientationLandscapeLeft
import platform.UIKit.UIInterfaceOrientationMask
import platform.UIKit.UIInterfaceOrientationMaskAll
import platform.UIKit.UIInterfaceOrientationMaskAllButUpsideDown
import platform.UIKit.UIInterfaceOrientationMaskLandscape
import platform.UIKit.UIInterfaceOrientationMaskPortrait
import platform.UIKit.UIInterfaceOrientationPortrait
import platform.UIKit.UIUserInterfaceIdiomPad
import platform.UIKit.UIViewController
import platform.UIKit.UIWindowScene
import platform.UIKit.UIWindowSceneGeometryPreferencesIOS
import platform.UIKit.attemptRotationToDeviceOrientation
import platform.UIKit.setNeedsUpdateOfSupportedInterfaceOrientations
import platform.objc.class_addMethod
import platform.objc.object_getClass
import platform.objc.sel_registerName

/**
 * The full-screen screen of an expanded ad or an interstitial: UIKit asks it which orientations it supports, which
 * the ad may hold to one ([lock]).
 */
@OptIn(ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)
internal class AdScreenController : UIViewController(nibName = null, bundle = null) {
    /** After UIKit laid the screen out, as after a rotation. */
    var onLayout: (() -> Unit)? = null

    override fun viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        onLayout?.invoke()
    }

    /** The scene and the orientation the app was in before the ad turned the screen, given back when it closes. */
    private var scene: UIWindowScene? = null
    private var appOrientation: UIInterfaceOrientation? = null

    override fun viewDidDisappear(animated: Boolean) {
        super.viewDidDisappear(animated)
        // Not when the ad opens something over itself (a click-through, a calendar event).
        if (!isBeingDismissed()) return
        val scene = scene ?: return
        val orientation = appOrientation ?: return
        this.scene = null
        appOrientation = null
        if (scene.interfaceOrientation != orientation) turn(scene, 1uL shl orientation.toInt(), orientation)
    }

    /** Null: what UIKit gives a full-screen screen. */
    var orientations: UIInterfaceOrientationMask? = null
        private set

    init {
        // `supportedInterfaceOrientations` comes from a UIKit category, which Kotlin can't override: it is added
        // to this class once, in the Objective-C runtime.
        if (!methodAdded) {
            methodAdded = true
            val added = class_addMethod(
                object_getClass(this),
                sel_registerName("supportedInterfaceOrientations"),
                staticCFunction(::supportedOrientations).reinterpret(),
                "Q@:",
            )
            if (!added) PrebidLog.error("MRAID", "Can not hold the orientation of full-screen ads")
        }
    }

    /**
     * MRAID orientation properties: the screen turns to [lock] and stays there, as far as the app allows; null lets
     * it turn again. Unlike iOS, which turns the device (which iOS 16 no longer does) and never holds it.
     */
    fun lock(lock: OrientationLock?) {
        val window = view.window
        val app = window?.let { UIApplication.sharedApplication.supportedInterfaceOrientationsForWindow(it) } ?: UIInterfaceOrientationMaskAll
        val wanted = when (lock) {
            OrientationLock.PORTRAIT -> UIInterfaceOrientationMaskPortrait
            OrientationLock.LANDSCAPE -> UIInterfaceOrientationMaskLandscape
            OrientationLock.CURRENT -> window?.windowScene?.interfaceOrientation?.let { 1uL shl it.toInt() }
            null -> null
        }
        // UIKit raises when a screen supports none of the app's orientations.
        val mask = wanted?.let { it and app }?.takeIf { it != 0uL }
        if (wanted != null && mask == null) PrebidLog.debug("MRAID", "The app doesn't support the orientation $lock")
        orientations = mask
        val windowScene = window?.windowScene
        if (mask != null && scene == null && windowScene != null) {
            scene = windowScene
            appOrientation = windowScene.interfaceOrientation
        }
        if (NSProcessInfo.processInfo.isOperatingSystemAtLeastVersion(iOS16)) setNeedsUpdateOfSupportedInterfaceOrientations()
        val turnTo = when (lock) {
            OrientationLock.PORTRAIT -> UIInterfaceOrientationPortrait
            OrientationLock.LANDSCAPE -> UIInterfaceOrientationLandscapeLeft
            else -> null
        }
        if (mask != null && windowScene != null) turn(windowScene, mask, turnTo)
    }

    /** iOS 16 and later: asks the scene to turn into [mask]; before, as iOS, turns the device to [orientation]. */
    private fun turn(scene: UIWindowScene, mask: UIInterfaceOrientationMask, orientation: UIInterfaceOrientation?) {
        if (NSProcessInfo.processInfo.isOperatingSystemAtLeastVersion(iOS16)) {
            scene.requestGeometryUpdateWithPreferences(UIWindowSceneGeometryPreferencesIOS(mask), errorHandler = null)
        } else {
            orientation?.let { UIDevice.currentDevice.setValue(NSNumber(long = it), forKey = "orientation") }
            UIViewController.attemptRotationToDeviceOrientation()
        }
    }
}

private var methodAdded = false

@OptIn(ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)
private val iOS16 = kotlinx.cinterop.cValue<NSOperatingSystemVersion> { majorVersion = 16; minorVersion = 0; patchVersion = 0 }

@OptIn(ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)
private fun supportedOrientations(self: COpaquePointer?, @Suppress("UNUSED_PARAMETER") selector: COpaquePointer?): UIInterfaceOrientationMask {
    val controller = self?.let { interpretObjCPointerOrNull<AdScreenController>(it.rawValue) }
    return controller?.orientations
        ?: if (UIDevice.currentDevice.userInterfaceIdiom == UIUserInterfaceIdiomPad) UIInterfaceOrientationMaskAll else UIInterfaceOrientationMaskAllButUpsideDown
}
