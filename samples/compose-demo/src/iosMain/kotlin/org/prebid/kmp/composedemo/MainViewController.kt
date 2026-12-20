package org.prebid.kmp.composedemo

import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

/** The demo's screen for the iOS app (iosApp/App.swift). */
fun MainViewController(): UIViewController {
    DemoSdk.start(null)
    return ComposeUIViewController { App() }
}
