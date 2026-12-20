// The iOS demo app: Prebid's demo examples (GAM original API, GAM, In-App, AdMob, MAX) against Prebid's public test
// server, on the KMP SDK and its Swift adapters. Build and run with scripts/run_ios_demo_app.sh.
import UIKit
import GoogleMobileAds
import AppLovinSDK
@preconcurrency import PrebidMobileKMP
import PrebidMobile

enum Demo {
    static let server = "https://prebid-server-test-j.prebid.org/openrtb2/auction"
    static let status = "https://prebid-server-test-j.prebid.org/status"
    static let account = "0689a263-318d-448b-a3d4-b02e8a709d9d"
    /// The public SDK key of Prebid's demo apps.
    static let appLovinSdkKey = "1tLUnP4cVQqpHuHH2yMtfdESvvUhTB05NdbCoDTceDDNVnhd_T8kwIzXDN9iwbdULTboByF-TtNaiTmsoVbxZw"
}

/// The demo's settings, kept between launches.
enum DemoSettings {
    private static let defaults = UserDefaults.standard
    static var refreshSeconds: Int {
        get { defaults.integer(forKey: "refresh") }
        set { defaults.set(newValue, forKey: "refresh") }
    }
    static var debugLogs: Bool {
        get { defaults.object(forKey: "debugLogs") as? Bool ?? true }
        set { defaults.set(newValue, forKey: "debugLogs") }
    }
    static var gdprApplies: Bool {
        get { defaults.bool(forKey: "gdpr") }
        set { defaults.set(newValue, forKey: "gdpr") }
    }
    static var coppa: Bool {
        get { defaults.bool(forKey: "coppa") }
        set { defaults.set(newValue, forKey: "coppa") }
    }
    static var sharedId: Bool {
        get { defaults.bool(forKey: "sharedId") }
        set { defaults.set(newValue, forKey: "sharedId") }
    }
    static var lastKind: String? {
        get { defaults.string(forKey: "lastKind") }
        set { defaults.set(newValue, forKey: "lastKind") }
    }
    static var lastFormat: String? {
        get { defaults.string(forKey: "lastFormat") }
        set { defaults.set(newValue, forKey: "lastFormat") }
    }

    /// Puts the settings into the SDKs; called at launch and when they change.
    static func apply() {
        PrebidMobile.shared.logLevel = debugLogs ? .debug : .warn
        Targeting.shared.subjectToGDPR = gdprApplies ? true : nil
        Targeting.shared.subjectToCOPPA = coppa ? true : nil
        TargetingParams.shared.sendSharedId = sharedId
        ALSdk.shared().settings.isVerboseLoggingEnabled = debugLogs
    }
}

/// The latest Prebid initialization status, for the main screen.
enum PrebidStatus {
    static var value: PrebidMobileKMP.InitializationStatus?
    static var listeners: [(PrebidMobileKMP.InitializationStatus) -> Void] = []
    static func observe(_ listener: @escaping (PrebidMobileKMP.InitializationStatus) -> Void) {
        if let value { listener(value) } else { listeners.append(listener) }
    }
}

enum Palette {
    static let prebid = UIColor(red: 0.95, green: 0.41, blue: 0.13, alpha: 1)
    static let success = UIColor.systemGreen
    static let error = UIColor.systemRed
    static let secondary = UIColor.secondaryLabel
}

@main
final class AppDelegate: UIResponder, UIApplicationDelegate {
    var window: UIWindow?

    func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        setvbuf(stdout, nil, _IOLBF, 0) // the [demo] event lines reach `simctl launch --stdout` as they happen
        DemoSettings.apply()
        PrebidMobile.shared.prebidServerAccountId = Demo.account
        PrebidMobile.shared.prebidServerHost = Demo.server
        PrebidMobile.shared.customStatusEndpoint = Demo.status
        TargetingParams.shared.sourceapp = "PrebidKMPDemo"
        let gma = MobileAds.shared.versionNumber
        TargetingParams.shared.globalOrtbConfig =
            "{\"displaymanager\": \"Google\", \"displaymanagerver\": \"\(gma.majorVersion).\(gma.minorVersion).\(gma.patchVersion)\"}"
        PrebidMobile.shared.initializeSdk { status in
            print("[demo] Prebid initialized: \(status)")
            DispatchQueue.main.async {
                PrebidStatus.value = status
                PrebidStatus.listeners.forEach { $0(status) }
                PrebidStatus.listeners = []
            }
        }
        MobileAds.shared.start { _ in print("[demo] Google Mobile Ads initialized") }
        let appLovin = ALSdkInitializationConfiguration(sdkKey: Demo.appLovinSdkKey) { builder in
            builder.mediationProvider = ALMediationProviderMAX
        }
        ALSdk.shared().initialize(with: appLovin) { _ in print("[demo] AppLovin initialized") }

        let navigation = UINavigationController(rootViewController: ExamplesViewController())
        navigation.navigationBar.prefersLargeTitles = true
        navigation.navigationBar.tintColor = Palette.prebid
        window = UIWindow(frame: UIScreen.main.bounds)
        window?.rootViewController = navigation
        window?.makeKeyAndVisible()
        // `-example N` (launch argument) opens example N directly, for testing.
        if let index = UserDefaults.standard.string(forKey: "example").flatMap(Int.init), Catalog.examples.indices.contains(index) {
            navigation.pushViewController(ExampleViewController(example: Catalog.examples[index]), animated: false)
        }
        return true
    }
}
