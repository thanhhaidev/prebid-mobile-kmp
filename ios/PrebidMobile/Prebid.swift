import Foundation

// iOS `Prebid` and `ResultCode` names.

extension PrebidMobile {
    /// Sets the Prebid Server auction URL and initializes the SDK; `completion` runs on the main thread.
    /// Throws when `serverURL` is not an http(s) URL, as the native SDK does.
    public static func initializeSDK(
        serverURL: String,
        _ gadMobileAdsObject: AnyObject? = nil,
        _ completion: PrebidInitializationCallback? = nil
    ) throws {
        try initialize(serverURL: serverURL, gadMobileAdsVersion: nil, completion)
    }

    public static func initializeSDK(
        serverURL: String,
        gadMobileAdsVersion: String? = nil,
        _ completion: PrebidInitializationCallback? = nil
    ) throws {
        try initialize(serverURL: serverURL, gadMobileAdsVersion: gadMobileAdsVersion, completion)
    }

    public static func initializeSDK(serverURL: String, _ completion: PrebidInitializationCallback? = nil) throws {
        try initialize(serverURL: serverURL, gadMobileAdsVersion: nil, completion)
    }

    private static func initialize(
        serverURL: String,
        gadMobileAdsVersion: String?,
        _ completion: PrebidInitializationCallback?
    ) throws {
        try shared.setCustomPrebidServer(url: serverURL)
        if let version = gadMobileAdsVersion, let warning = gmaVersionWarning(version) {
            NSLog("Prebid: %@", warning)
        }
        shared.initializeSdk { status in
            let error = status == .failed ? prebidError(.sdkNotInitialized, "Prebid SDK failed to initialize") : nil
            completion?(status, error)
        }
    }

    /// The Google Mobile Ads version the GAM and AdMob adapters are built and tested with.
    @objc public static let testedGoogleMobileAdsVersion = "13.13.0"

    /// iOS's `PrebidGAMVersionChecker`: a version that isn't three numbers can't be read, and one with a part above
    /// the tested version's is not validated. Nil when there is nothing to report.
    static func gmaVersionWarning(_ version: String) -> String? {
        func parts(_ value: String) -> [Int]? {
            let numbers = value.split(separator: ".").compactMap { Int($0) }
            return numbers.count == 3 ? numbers : nil
        }
        guard let current = parts(version), let tested = parts(testedGoogleMobileAdsVersion) else {
            return "Error occured during GMA SDK version parsing."
        }
        guard zip(tested, current).contains(where: { $0 < $1 }) else { return nil }
        return "The current version of Prebid SDK is not validated with the latest version of GMA SDK. Please update the Prebid SDK or post a ticket on the github."
    }

    /// Sets the auction URL (`prebidServerHost`). Throws when it is not an http(s) URL.
    @objc public func setCustomPrebidServer(url: String) throws {
        guard let parsed = URL(string: url), let scheme = parsed.scheme?.lowercased(), scheme == "http" || scheme == "https",
              parsed.host != nil else {
            throw prebidError(.invalidHostUrl, "Invalid Prebid Server URL: \(url)")
        }
        prebidServerHost = url
    }

    /// The native Prebid Mobile release this SDK matches feature for feature (`prebidMobileVersion`), e.g. `3.5.0`.
    @objc public var version: String { prebidMobileVersion }

    @objc public var omsdkVersion: String { "1.5.5" }

    /// Seconds a banner creative has to load (Kotlin: `creativeFactoryTimeout`, in milliseconds).
    @objc public var creativeFactoryTimeout: TimeInterval {
        get { TimeInterval(__kmpCreativeFactoryTimeout) / 1000 }
        set { __kmpCreativeFactoryTimeout = Int32((newValue * 1000).rounded()) }
    }

    /// Seconds an interstitial, rewarded or video creative has to load (Kotlin: in milliseconds).
    @objc public var creativeFactoryTimeoutPreRenderContent: TimeInterval {
        get { TimeInterval(__kmpCreativeFactoryTimeoutPreRenderContent) / 1000 }
        set { __kmpCreativeFactoryTimeoutPreRenderContent = Int32((newValue * 1000).rounded()) }
    }

    /// The native iOS spelling of `useCacheForReportingWithRenderingApi`.
    @objc public var useCacheForReportingWithRenderingAPI: Bool {
        get { useCacheForReportingWithRenderingApi }
        set { useCacheForReportingWithRenderingApi = newValue }
    }

    @objc public static func registerPluginRenderer(_ pluginRenderer: PrebidMobilePluginRenderer) {
        PrebidMobilePluginRegister.shared.registerPlugin(renderer: pluginRenderer)
    }

    @objc public static func unregisterPluginRenderer(_ pluginRenderer: PrebidMobilePluginRenderer) {
        PrebidMobilePluginRegister.shared.unregisterPlugin(renderer: pluginRenderer)
    }

    @objc public static func containsPluginRenderer(_ pluginRenderer: PrebidMobilePluginRenderer) -> Bool {
        PrebidMobilePluginRegister.shared.containsPlugin(renderer: pluginRenderer)
    }
}

// The native case names. Several native codes have one KMP code: `prebidServerNotSpecified` and
// `prebidServerURLInvalid` are both `invalidHostUrl`, so in a `switch` the first of them listed matches.
extension ResultCode {
    @objc public static var prebidDemandFetchSuccess: ResultCode { .success }
    @objc public static var prebidServerNotSpecified: ResultCode { .invalidHostUrl }
    @objc public static var prebidInvalidAccountId: ResultCode { .invalidAccountId }
    @objc public static var prebidInvalidConfigId: ResultCode { .invalidConfigId }
    @objc public static var prebidInvalidSize: ResultCode { .invalidSize }
    @objc public static var prebidNetworkError: ResultCode { .networkError }
    @objc public static var prebidDemandNoBids: ResultCode { .noBids }
    @objc public static var prebidDemandTimedOut: ResultCode { .timeout }
    @objc public static var prebidServerURLInvalid: ResultCode { .invalidHostUrl }
    /// The primary ad server's SDK failed (KMP `thirdParty`).
    @objc public static var prebidUnknownError: ResultCode { .thirdParty }
    @objc public static var prebidDemandNoCachedBids: ResultCode { .noCachedBids }
    @objc public static var prebidInvalidResponseStructure: ResultCode { .prebidServerError }
    @objc public static var prebidInternalSDKError: ResultCode { .invalidContext }
    @objc public static var prebidWrongArguments: ResultCode { .invalidAdObject }
    /// A VAST ad that can't be played (KMP `invalidAdObject`).
    @objc public static var prebidNoVastTagInMediaData: ResultCode { .invalidAdObject }
    @objc public static var prebidSDKMisuse: ResultCode { .sdkNotInitialized }
    @objc public static var prebidInvalidRequest: ResultCode { .invalidPrebidRequestObject }
    @objc public static var prebidSDKMisusePreviousFetchNotCompletedYet: ResultCode { .previousFetchNotCompleted }

    /// The native SDK's description of the code. Where several native codes share a KMP code, the text of the first.
    public func name() -> String {
        switch self {
        case .success: return "Prebid demand fetch successful"
        case .invalidHostUrl: return "Prebid server url is invalid"
        case .invalidAccountId: return "Prebid server does not recognize account id"
        case .invalidConfigId: return "Prebid server does not recognize config id"
        case .invalidSize: return "Prebid server does not recognize the size requested"
        case .networkError: return "Network Error"
        case .prebidServerError: return "Prebid server error"
        case .noBids: return "Prebid Server did not return bids"
        case .timeout: return "Prebid demand timedout"
        case .thirdParty: return "Prebid unknown error occurred"
        case .noCachedBids: return "Prebid Server returned no cached bids"
        case .invalidContext: return "Internal SDK error"
        case .invalidAdObject: return "Wrong arguments"
        case .sdkNotInitialized: return "SDK misuse"
        case .previousFetchNotCompleted: return "SDK misuse, previous fetch has not complete yet"
        default: return "Prebid Request does not contain any parameters"
        }
    }

    /// The native SDK's raw value of the code.
    @objc public var rawValue: Int {
        switch self {
        case .success: return 0
        case .invalidAccountId: return 2
        case .invalidConfigId: return 3
        case .invalidSize: return 4
        case .networkError: return 5
        case .prebidServerError: return 6
        case .noBids: return 7
        case .timeout: return 8
        case .invalidHostUrl: return 9
        case .thirdParty: return 10
        case .noCachedBids: return 11
        case .invalidContext: return 7000
        case .invalidAdObject: return 7001
        case .sdkNotInitialized: return 8000
        case .previousFetchNotCompleted: return 8001
        default: return 8002 // invalidNativeRequest, invalidPrebidRequestObject: prebidInvalidRequest
        }
    }
}
