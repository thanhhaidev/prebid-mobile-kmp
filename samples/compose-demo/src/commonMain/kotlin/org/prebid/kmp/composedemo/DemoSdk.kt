package org.prebid.kmp.composedemo

import org.prebid.mobile.PlatformContext
import org.prebid.mobile.PrebidMobile

/** Prebid's public test server and account, as in Prebid's demo apps. Shared by both platforms. */
object DemoSdk {
    private const val SERVER = "https://prebid-server-test-j.prebid.org/openrtb2/auction"
    private const val STATUS = "https://prebid-server-test-j.prebid.org/status"
    private const val ACCOUNT_ID = "0689a263-318d-448b-a3d4-b02e8a709d9d"
    private var started = false

    /** [context]: the Android application context; null on iOS. */
    fun start(context: PlatformContext?) {
        if (started) return
        started = true
        PrebidMobile.prebidServerAccountId = ACCOUNT_ID
        PrebidMobile.customStatusEndpoint = STATUS
        PrebidMobile.initializeSdk(context, SERVER) { status -> println("[compose-demo] Prebid initialized: $status") }
    }
}
