package org.prebid.mobile

import org.prebid.mobile.internal.rendering.setAccessibilityId
import platform.Foundation.valueForKey
import platform.UIKit.UIButton
import platform.UIKit.UIView
import kotlin.test.Test
import kotlin.test.assertEquals

/** The ids Prebid's UI tests look for: setting one must not throw, as a cast to the UIKit protocol did. */
class AccessibilityIdTest {
    @Test
    fun setsTheIdentifierOnViewsAndControls() {
        listOf(UIView(), UIButton()).forEach { view ->
            view.setAccessibilityId("PBMCloseButton")
            assertEquals("PBMCloseButton", view.valueForKey("accessibilityIdentifier"))
        }
    }
}
