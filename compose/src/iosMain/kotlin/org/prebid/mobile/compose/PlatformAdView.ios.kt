package org.prebid.mobile.compose

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.ExperimentalForeignApi
import org.prebid.mobile.PlatformContext
import org.prebid.mobile.PlatformView

@Composable
internal actual fun platformContext(): PlatformContext? = null

@OptIn(ExperimentalForeignApi::class)
@Composable
internal actual fun PlatformAdView(view: PlatformView, modifier: Modifier) {
    UIKitView(factory = { view }, modifier = modifier)
}
