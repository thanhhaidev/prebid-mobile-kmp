package org.prebid.kmp.demo

import android.app.Application
import android.util.Log
import com.applovin.sdk.AppLovinMediationProvider
import com.applovin.sdk.AppLovinSdk
import com.applovin.sdk.AppLovinSdkInitializationConfiguration
import com.google.android.gms.ads.MobileAds
import org.prebid.mobile.InitializationStatus
import org.prebid.mobile.LogLevel
import org.prebid.mobile.PrebidMobile
import org.prebid.mobile.TargetingParams

/** Sets up Prebid (Prebid's public test server), Google Mobile Ads and AppLovin, as Prebid's demo apps do. */
class DemoApplication : Application() {
    lateinit var settings: DemoSettings
        private set

    /** The latest Prebid initialization status, for the main screen. */
    var prebidStatus: InitializationStatus? = null
        private set
    private val statusListeners = mutableListOf<(InitializationStatus) -> Unit>()

    override fun onCreate() {
        super.onCreate()
        settings = DemoSettings(this)
        applySettings()
        PrebidMobile.prebidServerAccountId = ACCOUNT_ID
        PrebidMobile.prebidServerHost = SERVER
        PrebidMobile.customStatusEndpoint = STATUS
        TargetingParams.sourceapp = "PrebidKMPDemo"
        TargetingParams.globalOrtbConfig = """{"displaymanager": "Google", "displaymanagerver": "${MobileAds.getVersion()}"}"""
        PrebidMobile.initializeSdk(this) { status ->
            Log.i(TAG, "Prebid initialized: $status")
            prebidStatus = status
            statusListeners.toList().forEach { it(status) }
        }
        MobileAds.initialize(this) { Log.i(TAG, "Google Mobile Ads initialized") }
        val appLovin = AppLovinSdkInitializationConfiguration.builder(APPLOVIN_SDK_KEY, this)
            .setMediationProvider(AppLovinMediationProvider.MAX)
            .build()
        AppLovinSdk.getInstance(this).settings.setVerboseLogging(settings.debugLogs)
        AppLovinSdk.getInstance(this).initialize(appLovin) { Log.i(TAG, "AppLovin initialized") }
    }

    fun onPrebidStatus(listener: (InitializationStatus) -> Unit) {
        prebidStatus?.let(listener) ?: statusListeners.add(listener)
    }

    /** Puts the settings into the SDK; called at launch and when they change. */
    fun applySettings() {
        PrebidMobile.logLevel = if (settings.debugLogs) LogLevel.DEBUG else LogLevel.WARN
        TargetingParams.subjectToGDPR = settings.gdprApplies.takeIf { it }
        TargetingParams.subjectToCOPPA = settings.coppa.takeIf { it }
        TargetingParams.sendSharedId = settings.sharedId
    }

    companion object {
        const val TAG = "PrebidDemo"
        const val SERVER = "https://prebid-server-test-j.prebid.org/openrtb2/auction"
        const val STATUS = "https://prebid-server-test-j.prebid.org/status"
        const val ACCOUNT_ID = "0689a263-318d-448b-a3d4-b02e8a709d9d"
        /** The public SDK key of Prebid's demo apps. */
        const val APPLOVIN_SDK_KEY = "1tLUnP4cVQqpHuHH2yMtfdESvvUhTB05NdbCoDTceDDNVnhd_T8kwIzXDN9iwbdULTboByF-TtNaiTmsoVbxZw"
    }
}
