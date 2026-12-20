package org.prebid.mobile.compose

/**
 * Whether a UI test can compose a platform view (the banner's). Compose's UI tests on iOS run without the UIKit
 * interop container that `UIKitView` needs; on an Android device, `AndroidView` works.
 */
internal expect val uiTestsHostPlatformViews: Boolean
