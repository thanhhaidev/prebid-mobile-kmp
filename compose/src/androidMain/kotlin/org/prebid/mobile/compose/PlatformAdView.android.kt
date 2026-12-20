package org.prebid.mobile.compose

import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import org.prebid.mobile.PlatformContext
import org.prebid.mobile.PlatformView

@Composable
internal actual fun platformContext(): PlatformContext? = LocalContext.current

@Composable
internal actual fun PlatformAdView(view: PlatformView, modifier: Modifier) {
    AndroidView(
        factory = {
            // Back in a new AndroidView (the composable moved): the banner leaves its old holder first.
            (view.parent as? ViewGroup)?.removeView(view)
            view
        },
        modifier = modifier,
    )
}
