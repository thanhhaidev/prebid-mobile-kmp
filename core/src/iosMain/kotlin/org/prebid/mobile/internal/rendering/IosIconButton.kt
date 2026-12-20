@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package org.prebid.mobile.internal.rendering

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import org.prebid.mobile.internal.TapTarget
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSData
import platform.Foundation.NSSelectorFromString
import platform.Foundation.create
import platform.UIKit.UIButton
import platform.UIKit.UIButtonTypeCustom
import platform.UIKit.UIControlEventTouchUpInside
import platform.UIKit.UIImage
import platform.UIKit.UIImageView
import platform.UIKit.UIViewContentMode

/** The image view inside an [iconButton]. */
private const val ICON_VIEW_TAG = 0x50424DL

private val iconImages = HashMap<ButtonIcon, UIImage>()

@OptIn(BetaInteropApi::class)
private fun ByteArray.nsData(): NSData = usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }

/** The icon's image, decoded once, at 3x as iOS's SDK made its images. */
internal fun ButtonIcon.image(): UIImage? =
    iconImages[this] ?: UIImage.imageWithData(png.nsData(), scale = 3.0)?.also { iconImages[this] = it }

/**
 * One of the SDK's buttons: no background of its own, and a [ButtonIcon] image ([showIcon]) fitted inside the button
 * less [ScreenLayout.iconInset]. Call [fitIcon] after changing its frame.
 */
internal fun iconButton(target: TapTarget): UIButton = UIButton.buttonWithType(UIButtonTypeCustom).apply {
    val image = UIImageView().apply {
        tag = ICON_VIEW_TAG
        contentMode = UIViewContentMode.UIViewContentModeScaleAspectFit
        userInteractionEnabled = false
    }
    addSubview(image)
    addTarget(target, NSSelectorFromString("onTap"), UIControlEventTouchUpInside)
}

private val UIButton.iconView: UIImageView? get() = viewWithTag(ICON_VIEW_TAG) as? UIImageView

internal fun UIButton.showIcon(icon: ButtonIcon) {
    val view = iconView ?: return
    if (view.restorationIdentifier == icon.name) return
    view.image = icon.image()
    view.restorationIdentifier = icon.name
    fitIcon()
}

/**
 * As the native SDK's transparent close button (an empty image): nothing drawn, still tappable, and still a visible
 * element to accessibility and UI tests, which an almost transparent button isn't.
 */
internal fun UIButton.setIconHidden(hidden: Boolean) {
    iconView?.hidden = hidden
}

internal fun UIButton.fitIcon() {
    val view = iconView ?: return
    val icon = ButtonIcon.entries.firstOrNull { it.name == view.restorationIdentifier } ?: return
    bounds.useContents {
        val inset = ScreenLayout.iconInset(icon, minOf(size.width, size.height))
        view.setFrame(CGRectMake(inset, inset, size.width - 2 * inset, size.height - 2 * inset))
    }
}
