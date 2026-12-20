package org.prebid.mobile

import android.content.Context

/** The mockable android.jar of unit tests makes a View that does nothing. */
internal actual fun newPlatformView(): PlatformView = PlatformView(null as Context?)
