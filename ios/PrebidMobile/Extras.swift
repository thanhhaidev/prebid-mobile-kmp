import CoreLocation
import MapKit
import UIKit

// The rest of the iOS SDK's public names: raw values of its enums, its constant types, the plugin registry, and the
// properties that are other shapes of KMP ones.

// MARK: - Raw values

/// The native enums are `Int`-backed, so apps write `AdPosition(rawValue: 1)`. A Kotlin enum is a class with one
/// instance per case, and a class's own initializer can't return one of them; a protocol extension's can.
public protocol PrebidRawValueEnum {
    var rawValue: Int { get }
    static var rawValueCases: [AnyObject] { get }
}

extension PrebidRawValueEnum {
    public init?(rawValue: Int) {
        guard let match = Self.rawValueCases.lazy.compactMap({ $0 as? Self }).first(where: { $0.rawValue == rawValue })
        else { return nil }
        self = match
    }
}

extension AdPosition: PrebidRawValueEnum {
    public static var rawValueCases: [AnyObject] { entries }
}

extension Position: PrebidRawValueEnum {
    public static var rawValueCases: [AnyObject] { entries }
}

extension EidsPlacement: PrebidRawValueEnum {
    public static var rawValueCases: [AnyObject] { entries }
}

extension AdUnitFormat {
    /// The iOS option-set bit: banner 1, video 2, native 4.
    @objc public var rawValue: Int {
        switch self {
        case .banner: return 1 << 0
        case .video: return 1 << 1
        default: return 1 << 2
        }
    }

    @objc public var stringEquivalent: String? { name.lowercased() }

    @objc public static var allCases: [AdFormat] { [.banner, .video, .native] }
}

extension AdPosition {
    @objc public var rawValue: Int { Int(value) }
}

extension Position {
    /// The iOS `PBMPosition` number; -1 for `left` and `right`, which iOS doesn't have.
    @objc public var rawValue: Int {
        switch self {
        case .topLeft: return 0
        case .top: return 1
        case .topRight: return 2
        case .bottomLeft: return 4
        case .bottom: return 5
        case .bottomRight: return 6
        default: return -1
        }
    }

    /// `topleft` or `topright`, any case, as the server spells them.
    @objc public static func getPositionByStringLiteral(_ stringValue: String) -> Position? {
        switch stringValue.lowercased() {
        case "topleft": return .topLeft
        case "topright": return .topRight
        default: return nil
        }
    }
}

extension NativeDataAsset.DataType {
    @objc public var rawValue: Int { Int(id) }
    @objc public var exchangeID: Int { Int(id) }
}

extension EidsPlacement {
    @objc public var rawValue: Int { Int(ordinal) }
}

extension InitializationStatus {
    /// The iOS `PrebidInitializationStatus` number.
    @objc public var rawValue: Int {
        switch self {
        case .succeeded: return 0
        case .failed: return 1
        case .serverStatusWarning: return 2
        default: return 3 // serverStatusSkipped
        }
    }
}

extension Signals.Plcmt {
    @objc public static var Standalone: Signals.Plcmt { Signals.Plcmt(4) }
}

// MARK: - Constant types of the native response and of trackers

/// The `type` of a data asset in a native response.
@objc public enum NativeDataAssetType: Int {
    case undefined = 0
    case sponsored = 1
    case desc = 2
    case rating = 3
    case likes = 4
    case downloads = 5
    case price = 6
    case salePrice = 7
    case phone = 8
    case address = 9
    case desc2 = 10
    case displayURL = 11
    case ctaText = 12
    case custom = 500
}

/// The `type` of an image asset in a native response.
@objc public enum NativeImageAssetType: Int {
    case icon = 1
    case main = 3
    case custom = 500
}

/// The ad events the SDK tracks (VAST, MRAID, impression, click...).
@objc(PBMTrackingEvent) public enum TrackingEvent: Int {
    case request = 0
    case impression
    case click
    case overlayClick
    case companionClick
    case play
    case pause
    case resume
    case rewind
    case skip
    case creativeView
    case start
    case firstQuartile
    case midpoint
    case thirdQuartile
    case complete
    case mute
    case unmute
    case fullscreen
    case exitFullscreen
    case normal
    case expand
    case collapse
    case closeLinear
    case closeOverlay
    case acceptInvitation
    case error
    case loaded
    case prebidWin
    case unknown
}

// MARK: - Native ads

extension PrebidNativeAd {
    /// The description (data asset type 2).
    @objc public var text: String? { description_.nilIfEmpty }

    // iOS types: nil when the ad has no such asset.
    public var title: String? { __title.nilIfEmpty }
    public var callToAction: String? { __callToAction.nilIfEmpty }
    public var sponsoredBy: String? { __sponsoredBy.nilIfEmpty }
    public var iconUrl: String? { __iconUrl.nilIfEmpty }
    public var imageUrl: String? { __imageUrl.nilIfEmpty }

    @objc public var dataObjects: [NativeData] { dataList }

    @objc public func dataObjects(of dataType: NativeDataAssetType) -> [NativeData] {
        dataList.filter { Int($0.type) == dataType.rawValue }
    }

    @objc public func images(of imageType: NativeImageAssetType) -> [NativeImage] {
        images.filter { Int($0.type) == imageType.rawValue }
    }
}

extension NativeTitle {
    public var length: Int? { lengthNumber?.intValue }
}

extension NativeData {
    public var length: Int? { lengthNumber?.intValue }
}

extension NativeImage {
    public var width: Int? { widthNumber?.intValue }
    public var height: Int? { heightNumber?.intValue }
}

extension NativeParameters {
    @objc public var version: String { PrebidMobile.shared.NATIVE_VERSION }

    @objc public var context: ContextType? {
        get { contextType }
        set { contextType = newValue }
    }

    @objc public var contextSubType: ContextSubType? {
        get { contextSubtype }
        set { contextSubtype = newValue }
    }

    @objc public var sequence: Int {
        get { seq?.intValue ?? 0 }
        set { seq = KotlinInt(int: Int32(newValue)) }
    }

    @objc public var asseturlsupport: Int {
        get { aUrlSupport ? 1 : 0 }
        set { aUrlSupport = newValue == 1 }
    }

    public var assets: [NativeAsset]? {
        get { __assets }
        set { __assets = newValue ?? [] }
    }

    @objc public var eventtrackers: [NativeEventTracker]? {
        get { eventTrackers }
        set { eventTrackers = newValue ?? [] }
    }
}

extension Reward {
    /// The reward's `ext`.
    @objc public var ext: [String: Any]? {
        guard let data = extJson?.data(using: .utf8) else { return nil }
        return (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
    }
}

// MARK: - Parameters

/// An integer an OpenRTB field may leave out; an integer literal makes one (`video.maxDuration = 30`).
@objc public class SingleContainerInt: NSObject, ExpressibleByIntegerLiteral {
    public typealias IntegerLiteralType = Int
    @objc public let value: Int

    @objc public required init(integerLiteral value: Int) {
        self.value = value
    }

    public override func isEqual(_ object: Any?) -> Bool {
        (object as? SingleContainerInt)?.value == value
    }

    public override var hash: Int { value.hashValue }

    fileprivate convenience init?(_ number: KotlinInt?) {
        guard let number else { return nil }
        self.init(integerLiteral: Int(number.int32Value))
    }
}

private extension Optional where Wrapped == SingleContainerInt {
    var kotlin: KotlinInt? { map { KotlinInt(int: Int32($0.value)) } }
}

extension VideoParameters {
    @objc public var minDuration: SingleContainerInt? {
        get { SingleContainerInt(__kmpMinDuration) }
        set { __kmpMinDuration = newValue.kotlin }
    }

    @objc public var maxDuration: SingleContainerInt? {
        get { SingleContainerInt(__kmpMaxDuration) }
        set { __kmpMaxDuration = newValue.kotlin }
    }

    @objc public var minBitrate: SingleContainerInt? {
        get { SingleContainerInt(__kmpMinBitrate) }
        set { __kmpMinBitrate = newValue.kotlin }
    }

    @objc public var maxBitrate: SingleContainerInt? {
        get { SingleContainerInt(__kmpMaxBitrate) }
        set { __kmpMaxBitrate = newValue.kotlin }
    }

    @objc public var linearity: SingleContainerInt? {
        get { SingleContainerInt(__kmpLinearity) }
        set { __kmpLinearity = newValue.kotlin }
    }
}

extension VideoParameters {
    @objc public var rawAPI: [Int]? { api?.map { Int($0.value) } }
    @objc public var rawPlaybackMethod: [Int]? { playbackMethod?.map { Int($0.value) } }
    @objc public var rawProtocols: [Int]? { protocols?.map { Int($0.value) } }
    @objc public var rawBattrs: [Int]? { battr?.map { Int($0.value) } }
    @objc public var rawSkippable: NSNumber? { skippable.map { NSNumber(value: $0.boolValue ? 1 : 0) } }

    /// The player size, a `CGSize` in an `NSValue`.
    @objc public func setSize(_ size: NSValue) {
        adSize = size.cgSizeValue
    }

    /// The player size (`imp.video.w`, `h`); the ad unit's size when nil.
    public var adSize: CGSize? {
        get { __adSize.map { CGSize(width: Int($0.width), height: Int($0.height)) } }
        set { __adSize = newValue.map(AdSize.init(cgSize:)) }
    }
}

extension BannerParameters {
    @objc public var rawAPI: [Int]? { api?.map { Int($0.value) } }

    /// The sizes of `imp.banner.format`, in this order; the ad unit's sizes when nil.
    public var adSizes: [CGSize]? {
        get { __adSizeList?.map { CGSize(width: Int($0.width), height: Int($0.height)) } }
        set { __adSizeList = newValue?.map(AdSize.init(cgSize:)) }
    }
}

extension AdSize {
    convenience init(cgSize: CGSize) {
        self.init(width: Int32(cgSize.width), height: Int32(cgSize.height))
    }

    /// The size as a `CGSize`, the type the native SDK uses for sizes.
    @objc public var cgSize: CGSize { CGSize(width: CGFloat(width), height: CGFloat(height)) }
}

extension String {
    var nilIfEmpty: String? { isEmpty ? nil : self }
}

// MARK: - PrebidEventDelegate

/// iOS `PrebidEventDelegate`: sees the request and response of each auction that got an answer from Prebid Server,
/// off the main thread. `Prebid.shared.eventDelegate` holds it weakly, as natively.
@objc public protocol PrebidEventDelegate {
    func prebidBidRequestDidFinish(requestData: Data?, responseData: Data?)
}

final class PrebidEventDelegateBridge: NSObject, PrebidMobileKMP.PrebidEventDelegate {
    weak var delegate: PrebidEventDelegate?

    init(_ delegate: PrebidEventDelegate) {
        self.delegate = delegate
    }

    func onBidResponse(request: String, response: String) {
        delegate?.prebidBidRequestDidFinish(requestData: Data(request.utf8), responseData: Data(response.utf8))
    }
}

extension PrebidMobile {
    @objc public var eventDelegate: PrebidEventDelegate? {
        get { (__kmpEventDelegate as? PrebidEventDelegateBridge)?.delegate }
        set { __kmpEventDelegate = newValue.map { PrebidEventDelegateBridge($0) } }
    }
}

// MARK: - Plugins

/// iOS `ExtendedIdProvider`: a source of EIDs for `user.eids`, registered with `Prebid.register(_:as: .extendedIds)`.
/// As natively, `onRegister()` runs inside a registration that adds the provider, before its IDs are used, and
/// `onUnregister()` when it is unregistered. Without the `PrebidMobile` module the protocol is the Kotlin one, where
/// a Swift class gets them by declaring `@objc func onRegister()` and `@objc func onUnregister()`.
@objc public protocol ExtendedIdProvider: AnyObject {
    /// Name and version: a provider with the same ones can't be registered twice.
    var providerInfo: ExtendedIdProviderInfo { get }

    /// Called before each request, on any thread: return at once.
    func getExtendedIds() -> [ExtendedId]

    @objc optional func onRegister()

    @objc optional func onUnregister()
}

/// Gives the Kotlin registry an `ExtendedIdProvider` of this module; the registry calls the bridge's `onRegister`
/// and `onUnregister` by selector.
final class ExtendedIdProviderBridge: NSObject, PrebidMobileKMP.ExtendedIdProvider {
    let provider: ExtendedIdProvider

    init(_ provider: ExtendedIdProvider) {
        self.provider = provider
    }

    var providerInfo: ExtendedIdProviderInfo { provider.providerInfo }

    func getExtendedIds() -> [any ExtendedId] { provider.getExtendedIds() }

    @objc func onRegister() { provider.onRegister?() }

    @objc func onUnregister() { provider.onUnregister?() }
}

extension TargetingParams {
    /// Same as `Prebid.register(provider, as: .extendedIds)`.
    @objc public func registerExtendedIdProvider(provider: ExtendedIdProvider) {
        registerExtendedIdProvider(provider: ExtendedIdProviderBridge(provider))
    }

    @objc public func unregisterExtendedIdProvider(provider: ExtendedIdProvider) {
        unregisterExtendedIdProvider(provider: ExtendedIdProviderBridge(provider))
    }
}

/// A kind of plugin `Prebid.register(_:as:)` takes.
@objcMembers
public final class PluginCapability: NSObject {
    public static let renderer = PluginCapability(name: "renderer")
    public static let extendedIds = PluginCapability(name: "extendedIds")

    public let name: String

    private init(name: String) {
        self.name = name
    }

    public override var description: String { name }

    fileprivate var kotlin: PrebidMobileKMP.PluginCapability<AnyObject> {
        let companion = PrebidMobileKMP.PluginCapability<AnyObject>.companion
        let capability: AnyObject = self === PluginCapability.renderer ? companion.RENDERER : companion.EXTENDED_IDS
        return unsafeDowncast(capability, to: PrebidMobileKMP.PluginCapability<AnyObject>.self)
    }
}

extension PrebidMobile {
    /// Registers a `PrebidMobilePluginRenderer` (`.renderer`) or an `ExtendedIdProvider` (`.extendedIds`).
    @objc(registerPlugin:as:)
    public static func register(_ plugin: AnyObject, as capability: PluginCapability) {
        PrebidMobile.shared.registerPlugin(plugin: kotlinPlugin(plugin), capability: capability.kotlin)
    }

    @objc(unregisterPlugin:as:)
    public static func unregister(_ plugin: AnyObject, as capability: PluginCapability) {
        PrebidMobile.shared.unregisterPlugin(plugin: kotlinPlugin(plugin), capability: capability.kotlin)
    }

    @objc(containsPlugin:as:)
    public static func contains(_ plugin: AnyObject, as capability: PluginCapability) -> Bool {
        PrebidMobile.shared.containsPlugin(plugin: kotlinPlugin(plugin), capability: capability.kotlin)
    }

    /// An `ExtendedIdProvider` of this module goes to the Kotlin registry through a bridge. The registry finds
    /// plugins by name and version, so a new bridge unregisters the provider an earlier one registered.
    private static func kotlinPlugin(_ plugin: AnyObject) -> AnyObject {
        if plugin is PrebidMobileKMP.ExtendedIdProvider { return plugin }
        if let provider = plugin as? ExtendedIdProvider { return ExtendedIdProviderBridge(provider) }
        return plugin
    }

    /// The timeout taken from Prebid Server's `tmaxrequest`, once it is known.
    @objc public var timeoutMillisDynamic: NSNumber? {
        timeoutUpdated ? NSNumber(value: timeoutMillis) : nil
    }
}

extension PrebidMobilePluginRenderer {
    /// The renderer's `data`, as a dictionary.
    public func jsonDictionary() -> [String: Any]? {
        guard let data = dataJson?.data(using: .utf8) else { return nil }
        return (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
    }
}

extension ExternalUserId {
    /// The `user.ext.eids` entry of this id.
    @objc public func toJSONDictionary() -> [String: Any] {
        var json: [String: Any] = ["source": source]
        json["uids"] = uniqueIds.map { uid -> [String: Any] in
            var entry: [String: Any] = ["id": uid.id, "atype": Int(uid.atype)]
            if let ext = uid.ext { entry["ext"] = ext }
            return entry
        }
        if let inserter { json["inserter"] = inserter }
        if let matcher { json["matcher"] = matcher }
        if let mm { json["mm"] = mm.intValue }
        if let ext { json["ext"] = ext }
        return json
    }
}

// MARK: - Targeting

private var targetingParameters = [String: String]()
private var targetingContentUrl: String?
private var targetingLocation: CLLocation?

extension TargetingParams {
    /// `app.bundle`.
    @objc public var itunesID: String? {
        get { bundleName }
        set { bundleName = newValue }
    }

    /// Deprecated on iOS and not sent in the request there either; set `app.content.url` with
    /// `setGlobalORTBConfig(_:)` or `appContent`.
    @available(*, deprecated, message: "Not sent in the bid request; set app.content.url with setGlobalORTBConfig(_:) instead.")
    @objc public var contentUrl: String? {
        get { targetingContentUrl }
        set { targetingContentUrl = newValue }
    }

    /// Kept for the app, as on iOS; the SDK reads the device location itself (`shareGeoLocation`).
    @objc public var location: CLLocation? {
        get { targetingLocation }
        set { targetingLocation = newValue }
    }

    /// The user's coordinates (`user.geo`), a `CLLocationCoordinate2D` in an `NSValue`.
    @objc public var coordinate: NSValue? {
        get {
            guard let latitude = userLatitude?.doubleValue, let longitude = userLongitude?.doubleValue else { return nil }
            return NSValue(mkCoordinate: CLLocationCoordinate2D(latitude: latitude, longitude: longitude))
        }
        set {
            guard let coordinate = newValue?.mkCoordinateValue else {
                setUserLatLng(latitude: nil, longitude: nil)
                return
            }
            setLatitude(coordinate.latitude, longitude: coordinate.longitude)
        }
    }

    /// The app's parameters; `url` is `storeURL` (`app.storeurl`), the others aren't sent, as on iOS.
    @objc public var parameterDictionary: [String: String] {
        get {
            var parameters = targetingParameters
            parameters["url"] = storeUrl
            return parameters
        }
        set {
            var parameters = newValue
            storeUrl = parameters.removeValue(forKey: "url")
            targetingParameters = parameters
        }
    }

    /// Adds `value` under `withName`; an empty value removes it.
    @objc public func addParam(_ value: String, withName: String?) {
        guard let name = withName else { return }
        var parameters = parameterDictionary
        parameters[name] = value.isEmpty ? nil : value
        parameterDictionary = parameters
    }
}

// MARK: - Ad units

extension PrebidAdUnit {
    @objc public func setAutoRefreshMillis(time: Double) {
        autoRefreshInterval = Int32(time / 1000)
    }

    @objc public func activatePrebidAdViewImpressionTracker(adView: UIView) {
        activatePrebidImpressionTracker(adView: adView)
    }

    @objc public func activatePrebidInterstitialImpressionTracker() {
        activateInterstitialPrebidImpressionTracker()
    }
}

extension PrebidRequest {
    @objc public convenience init(
        bannerParameters: BannerParameters? = nil,
        videoParameters: VideoParameters? = nil,
        nativeParameters: NativeParameters? = nil,
        isInterstitial: Bool = false,
        isRewarded: Bool = false
    ) {
        self.init()
        self.bannerParameters = bannerParameters
        self.videoParameters = videoParameters
        self.nativeParameters = nativeParameters
        self.isInterstitial = isInterstitial
        self.isRewarded = isRewarded
    }

    @objc public func setImpORTBConfig(_ ortbConfig: String?) { impOrtbConfig = ortbConfig }
    @objc public func getImpORTBConfig() -> String? { impOrtbConfig }
    @objc public func setGlobalORTBConfig(_ ortbConfig: String?) { globalOrtbConfig = ortbConfig }
    @objc public func getGlobalORTBConfig() -> String? { globalOrtbConfig }
}

extension MediationNativeAdUnit {
    @objc public func setImpORTBConfig(_ ortbConfig: String?) { impOrtbConfig = ortbConfig }
    @objc public func getImpORTBConfig() -> String? { impOrtbConfig }
    @objc public func setGlobalORTBConfig(_ ortbConfig: String?) { globalOrtbConfig = ortbConfig }
    @objc public func getGlobalORTBConfig() -> String? { globalOrtbConfig }
}

/// The iOS base class of `MediationInterstitialAdUnit` and `MediationRewardedAdUnit`.
public typealias MediationBaseInterstitialAdUnit = MediationBaseFullScreenAdUnit

extension MediationBaseFullScreenAdUnit {
    @objc public func setImpORTBConfig(_ ortbConfig: String?) { impOrtbConfig = ortbConfig }
    @objc public func setGlobalORTBConfig(_ ortbConfig: String?) { globalOrtbConfig = ortbConfig }
}

extension MediationInterstitialAdUnit {
    /// The display sizes the interstitial accepts, sent in `imp.banner.format`.
    public var additionalSizes: [CGSize]? {
        get { __kmpAdditionalSizes.isEmpty ? nil : __kmpAdditionalSizes.map { CGSize(width: Int($0.width), height: Int($0.height)) } }
        set { __kmpAdditionalSizes = (newValue ?? []).map { AdSize(width: Int32($0.width), height: Int32($0.height)) } }
    }
}

extension MediationBannerAdUnit {
    @available(*, deprecated, message: "Use `adFormats` instead.")
    @objc public var adFormat: AdFormat {
        get { adUnitFormats.contains(.video) ? .video : .banner }
        set { adUnitFormats = [newValue] }
    }

    /// The sizes added to the primary one.
    public var additionalSizes: [CGSize]? {
        get { __kmpAdditionalSizes.map { CGSize(width: Int($0.width), height: Int($0.height)) } }
        set { addAdditionalSizes(sizes: (newValue ?? []).map { AdSize(width: Int32($0.width), height: Int32($0.height)) }) }
    }
}

extension MediationInterstitialAdUnit {
    @objc public var adFormats: Set<AdFormat> {
        get { adUnitFormats }
        set { adUnitFormats = newValue }
    }
}

extension RewardedAdUnit {
    @objc public var adFormats: Set<AdFormat> {
        get { adUnitFormats }
        set { adUnitFormats = newValue }
    }
}

// MARK: - Native ad markup

extension NativeAdMarkup {
    /// Reads a native response, wrapped in `{"native": …}` or not; nil if it is empty or not a JSON object.
    @objc public convenience init?(jsonString: String?) {
        guard let parsed = NativeAdMarkup.companion.fromJson(json: jsonString) else { return nil }
        self.init()
        take(parsed)
    }

    /// Reads a native response from its JSON dictionary.
    @objc public convenience init(jsonDictionary: [String: Any]) {
        self.init()
        guard !jsonDictionary.isEmpty, JSONSerialization.isValidJSONObject(jsonDictionary),
              let data = try? JSONSerialization.data(withJSONObject: jsonDictionary),
              let parsed = NativeAdMarkup.companion.fromJson(json: String(data: data, encoding: .utf8)) else { return }
        take(parsed)
    }

    private func take(_ other: NativeAdMarkup) {
        version = other.version
        assets = other.assets
        assetsurl = other.assetsurl
        dcourl = other.dcourl
        link = other.link
        imptrackers = other.imptrackers
        jstracker = other.jstracker
        eventtrackers = other.eventtrackers
        privacy = other.privacy
        ext = other.ext
    }
}

extension NativeAdMarkupAsset {
    public var id: Int? {
        get { idNumber.map { Int($0.int32Value) } }
        set { idNumber = newValue.map { KotlinInt(int: Int32($0)) } }
    }

    public var required: Int? {
        get { requiredNumber.map { Int($0.int32Value) } }
        set { requiredNumber = newValue.map { KotlinInt(int: Int32($0)) } }
    }
}

extension NativeLink {
    /// Reads a `link` object.
    @objc public convenience init(jsonDictionary: [String: Any]) {
        self.init()
        url = jsonDictionary["url"] as? String
        clicktrackers = jsonDictionary["clicktrackers"] as? [String]
        fallback = jsonDictionary["fallback"] as? String
        ext = jsonDictionary["ext"] as? [String: Any]
    }
}

// MARK: - Extended IDs and location

/// iOS `RawExtendedId`: an OpenRTB 2.6 EID given as JSON, for `ExtendedIdProvider.getExtendedIds()`. The request
/// carries the JSON as it is.
public final class RawExtendedId: NSObject, ExtendedId {
    private let json: [String: Any]
    public let source: String

    /// Nil if `json` has no non-empty `source` string or can't be encoded as JSON.
    public init?(json: [String: Any]) {
        guard let source = json["source"] as? String, !source.isEmpty, JSONSerialization.isValidJSONObject(json) else {
            return nil
        }
        self.json = json
        self.source = source
        super.init()
    }

    public func toJSONDictionary() -> [String: Any] { json }
}

extension PrebidMobile {
    /// iOS `debugLogFileEnabled`: the SDK's log lines are also written to `prebid-mobile-sdk.txt` in the temporary
    /// directory. Read it with `PrebidLogFile.shared.getLogFileAsString()` (iOS `Log.getLogFileAsString()`).
    @objc public var debugLogFileEnabled: Bool {
        get { PrebidLogFile.shared.enabled }
        set { PrebidLogFile.shared.enabled = newValue }
    }

    /// iOS `locationUpdatesEnabled`: sends the device location in `device.geo` when the app may read it. KMP reads the
    /// location the system last had at each request (`shareGeoLocation`), and it is off until you turn it on.
    @objc public var locationUpdatesEnabled: Bool {
        get { shareGeoLocation }
        set { shareGeoLocation = newValue }
    }
}

// MARK: - In-stream video with GAM (iOS `IMAUtils`)

/** The ad slot size of a GAM in-stream ad tag. */
@objc public class IMAAdSlotSize: SingleContainerInt {
    @objc public static let Size400x300 = IMAAdSlotSize(integerLiteral: 1)
    @objc public static let Size640x480 = IMAAdSlotSize(integerLiteral: 2)
    @objc public static let Size320x480 = IMAAdSlotSize(integerLiteral: 3)

    fileprivate var sizeString: String {
        switch value {
        case 1: return "400x300"
        case 2: return "640x480"
        case 3: return "320x480"
        default: return ""
        }
    }
}

/** Builds the GAM ad tag URL of an in-stream video player (IMA), with the bid's keywords in `cust_params`. */
@objcMembers public final class IMAUtils: NSObject {
    public static let shared = IMAUtils()

    private override init() {}

    private enum Failure: Error { case invalidSize(String) }

    public func generateInstreamUriForGAM(adUnitID: String, adSlotSizes: [IMAAdSlotSize], customKeywords: [String: String]?) throws -> String {
        guard !adSlotSizes.isEmpty else { throw Failure.invalidSize("adslot size not provided") }
        return SwiftApiKt.__gam(inStreamUriAdUnitId: adUnitID, sizes: adSlotSizes.map(\.sizeString), customKeywords: customKeywords)
    }
}

// MARK: - UIView

extension UIView {
    /// The views of type `T` in this view's hierarchy, itself included, depth first: a public helper of the native SDK.
    public func allSubViewsOf<T: UIView>(type: T.Type) -> [T] {
        var all = [T]()
        func collect(_ view: UIView) {
            if let match = view as? T { all.append(match) }
            view.subviews.forEach(collect)
        }
        collect(self)
        return all
    }
}
