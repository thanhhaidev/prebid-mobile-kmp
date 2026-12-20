import CoreGraphics
import Foundation

// Objective-C names of the native SDK that need a native Objective-C type: the `NS_ENUM`s `ResultCode`, `DataAsset` and
// `PrebidInitializationStatus` (Kotlin enums are classes in Objective-C) and the methods that take them. Swift doesn't
// see any of this (`@available(swift, obsoleted: 1)`, `__` names): Swift code keeps the Kotlin enums.
//
// An @objc member here must not take a selector the Kotlin class already has: it would replace Kotlin's method at run
// time. `scripts/check_objc_collisions.py` checks that.

// MARK: - Native enums

@objc(ResultCode) public enum __ObjCResultCode: Int {
    case prebidDemandFetchSuccess = 0
    case prebidServerNotSpecified = 1
    case prebidInvalidAccountId = 2
    case prebidInvalidConfigId = 3
    case prebidInvalidSize = 4
    case prebidNetworkError = 5
    case prebidServerError = 6
    case prebidDemandNoBids = 7
    case prebidDemandTimedOut = 8
    case prebidServerURLInvalid = 9
    case prebidUnknownError = 10
    case prebidDemandNoCachedBids = 11
    case prebidInvalidResponseStructure = 1000
    case prebidInternalSDKError = 7000
    case prebidWrongArguments = 7001
    case prebidNoVastTagInMediaData = 7002
    case prebidSDKMisuse = 8000
    case prebidSDKMisusePreviousFetchNotCompletedYet = 8001
    case prebidInvalidRequest = 8002

    init(_ code: ResultCode) { self = __ObjCResultCode(rawValue: code.rawValue) ?? .prebidUnknownError }
}

@objc(DataAsset) public enum __ObjCDataAsset: Int {
    case sponsored = 1, description, rating, likes, downloads, price, saleprice, phone, address, description2, displayurl,
         ctatext, custom

    var kotlin: DataAsset { DataAsset.entries.first { Int($0.id) == rawValue } ?? .custom }
}

@objc(PrebidInitializationStatus) public enum __ObjCInitializationStatus: Int {
    case succeeded = 0, failed, serverStatusWarning, serverStatusSkipped
}

private func objcStatusCallback(
    _ completion: ((__ObjCInitializationStatus, Error?) -> Void)?
) -> PrebidInitializationCallback? {
    completion.map { completion in
        { status, error in completion(__ObjCInitializationStatus(rawValue: status.rawValue) ?? .failed, error) }
    }
}

// MARK: - Methods that take them

extension PrebidMobile {
    @available(swift, obsoleted: 1)
    @objc(initializeSDKWithServerURL::error::)
    public static func __objcInitializeSDK(
        serverURL: String,
        _ gadMobileAdsObject: AnyObject?,
        _ completion: ((__ObjCInitializationStatus, Error?) -> Void)?
    ) throws {
        try initializeSDK(serverURL: serverURL, gadMobileAdsObject, objcStatusCallback(completion))
    }

    @available(swift, obsoleted: 1)
    @objc(initializeSDKWithServerURL:gadMobileAdsVersion:error::)
    public static func __objcInitializeSDK(
        serverURL: String,
        gadMobileAdsVersion: String?,
        _ completion: ((__ObjCInitializationStatus, Error?) -> Void)?
    ) throws {
        try initializeSDK(serverURL: serverURL, gadMobileAdsVersion: gadMobileAdsVersion, objcStatusCallback(completion))
    }

    @available(swift, obsoleted: 1)
    @objc(initializeSDKWithServerURL:error::)
    public static func __objcInitializeSDK(
        serverURL: String,
        _ completion: ((__ObjCInitializationStatus, Error?) -> Void)?
    ) throws {
        try initializeSDK(serverURL: serverURL, objcStatusCallback(completion))
    }
}

extension AdUnit {
    @available(swift, obsoleted: 1)
    @objc(fetchDemandWithAdObject:completion:)
    public func __objcFetchDemand(adObject: AnyObject, completion: @escaping (__ObjCResultCode) -> Void) {
        fetchDemand(adObject: adObject) { completion(__ObjCResultCode($0)) }
    }

    @available(swift, obsoleted: 1)
    @objc(fetchDemandBidInfoWithAdObject:completion:)
    public func __objcFetchDemandBidInfo(adObject: AnyObject, completion: @escaping (BidInfo) -> Void) {
        fetchDemandBidInfo(adObject: adObject, completion: completion)
    }
}

extension PrebidAdUnit {
    @available(swift, obsoleted: 1)
    @objc(fetchDemandWithAdObject:request:completion:)
    public func __objcFetchDemand(adObject: AnyObject, request: PrebidRequest, completion: @escaping (BidInfo) -> Void) {
        fetchDemand(adObject: adObject, request: request, completion: completion)
    }

    @available(swift, obsoleted: 1)
    @objc(fetchDemandWithRequest:completion:)
    public func __objcFetchDemand(request: PrebidRequest, completion: @escaping (BidInfo) -> Void) {
        fetchDemandBidInfo(request: request, completion: completion)
    }
}

private final class FetchCompleteBridge: NSObject, OnFetchCompleteListener {
    private let completion: (ResultCode) -> Void
    init(_ completion: @escaping (ResultCode) -> Void) { self.completion = completion }
    func onComplete(result: FetchDemandResult) { completion(result.toResultCode()) }
}

private final class FetchDemandResultBridge: NSObject, OnFetchDemandResult {
    private let completion: (BidInfo) -> Void
    init(_ completion: @escaping (BidInfo) -> Void) { self.completion = completion }
    func onComplete(bidInfo: BidInfo) { completion(bidInfo) }
}

extension MediationBaseAdUnit {
    /// Calls `completion` with the auction's `ResultCode`, after the keywords went to the ad object.
    public func fetchDemand(completion: ((ResultCode) -> Void)?) {
        fetchDemand(listener: FetchCompleteBridge { completion?($0) })
    }

    public func fetchDemandBidInfo(completion: @escaping (BidInfo) -> Void) {
        fetchDemandBidInfo(listener: FetchDemandResultBridge(completion))
    }

    @available(swift, obsoleted: 1)
    @objc(fetchDemandWithCompletion:)
    public func __objcFetchDemand(completion: ((__ObjCResultCode) -> Void)?) {
        fetchDemand { code in completion?(__ObjCResultCode(code)) }
    }

    @available(swift, obsoleted: 1)
    @objc(fetchDemandBidInfoWithCompletion:)
    public func __objcFetchDemandBidInfo(completion: @escaping (BidInfo) -> Void) {
        fetchDemandBidInfo(completion: completion)
    }
}

extension MediationNativeAdUnit {
    @available(swift, obsoleted: 1)
    @objc(fetchDemandWithCompletion:)
    public func __objcFetchDemand(completion: ((__ObjCResultCode) -> Void)?) {
        fetchDemand { code in completion?(__ObjCResultCode(code)) }
    }
}

extension NativeDataAsset {
    @available(swift, obsoleted: 1)
    @objc(initWithType:required:)
    public convenience init(__objcType type: __ObjCDataAsset, required: Bool) {
        self.init(dataType: type.kotlin, required: required)
    }

    @available(swift, obsoleted: 1)
    @objc(type)
    public var __objcType: __ObjCDataAsset { __ObjCDataAsset(rawValue: Int(dataType.id)) ?? .custom }
}

// Sizes: `[CGSize]` in Swift, `NSArray<NSValue *>` (`CGSize` values) in Objective-C, as natively.

private func objcSizes(_ sizes: [CGSize]?) -> [NSValue]? { sizes?.map { NSValue(cgSize: $0) } }

extension BannerParameters {
    @available(swift, obsoleted: 1)
    @objc(adSizes)
    public var __objcAdSizes: [NSValue]? {
        get { objcSizes(adSizes) }
        set { adSizes = newValue?.map { $0.cgSizeValue } }
    }
}

extension MediationBannerAdUnit {
    @available(swift, obsoleted: 1)
    @objc(additionalSizes)
    public var __objcAdditionalSizes: [NSValue]? {
        get { objcSizes(additionalSizes) }
        set { additionalSizes = newValue?.map { $0.cgSizeValue } }
    }
}

extension MediationInterstitialAdUnit {
    @available(swift, obsoleted: 1)
    @objc(additionalSizes)
    public var __objcAdditionalSizes: [NSValue]? {
        get { objcSizes(additionalSizes) }
        set { additionalSizes = newValue?.map { $0.cgSizeValue } }
    }
}

extension InterstitialRenderingAdUnit {
    /// `eventHandler` is a `GAMInterstitialEventHandler`; anything else, or nil, means no primary ad server.
    @objc public convenience init(configID: String, minSizePercentage: CGSize, eventHandler: AnyObject?) {
        self.init(configID: configID, eventHandler: eventHandler)
        self.minSizePercentage = AdSize(width: Int32(minSizePercentage.width), height: Int32(minSizePercentage.height))
    }
}

// MARK: - Log

/// The native SDK's logger (`PBMLog` in Objective-C). It writes through `LogUtil`, so `PrebidMobile.logLevel` and
/// `PrebidMobile.customLogger` apply to its lines too.
@objc(PBMLog) @objcMembers
public final class Log: NSObject {
    public static var logLevel: LogLevel {
        get { PrebidMobile.shared.logLevel }
        set { PrebidMobile.shared.logLevel = newValue }
    }

    public static func error(_ object: Any, filename: String = #file, line: Int = #line, function: String = #function) {
        LogUtil.shared.error(tag: tag, msg: text(object, filename, line, function))
    }

    public static func info(_ object: Any, filename: String = #file, line: Int = #line, function: String = #function) {
        LogUtil.shared.info(tag: tag, msg: text(object, filename, line, function))
    }

    public static func debug(_ object: Any, filename: String = #file, line: Int = #line, function: String = #function) {
        LogUtil.shared.debug(tag: tag, msg: text(object, filename, line, function))
    }

    public static func verbose(_ object: Any, filename: String = #file, line: Int = #line, function: String = #function) {
        LogUtil.shared.verbose(tag: tag, msg: text(object, filename, line, function))
    }

    public static func warn(_ object: Any, filename: String = #file, line: Int = #line, function: String = #function) {
        LogUtil.shared.warning(tag: tag, msg: text(object, filename, line, function))
    }

    public static func severe(_ object: Any, filename: String = #file, line: Int = #line, function: String = #function) {
        LogUtil.shared.error(tag: tag, msg: text(object, filename, line, function))
    }

    public static func whereAmI(filename: String = #file, line: Int = #line, function: String = #function) {
        LogUtil.shared.info(tag: tag, msg: text("", filename, line, function))
    }

    private static let tag = "PrebidMobile"

    private static func text(_ object: Any, _ filename: String, _ line: Int, _ function: String) -> String {
        "\((filename as NSString).lastPathComponent):\(line) \(function) -> \(object)"
    }
}
