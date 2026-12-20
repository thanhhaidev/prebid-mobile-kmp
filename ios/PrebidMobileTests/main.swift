import CoreLocation
import MapKit
// Runtime checks of the `PrebidMobile` Swift module (the native iOS SDK's names): scripts/test_swift_compat.sh
// builds this for the simulator and runs it there. Exits 1 on the first failed check.

import UIKit
import PrebidMobile

var checks = 0

func check(_ condition: @autoclosure () -> Bool, _ message: String, line: Int = #line) {
    checks += 1
    if !condition() {
        print("FAILED line \(line): \(message)")
        exit(1)
    }
}

final class InterstitialDelegate: NSObject, InterstitialAdUnitDelegate {
    var expired = 0
    var displayed = 0
    func interstitialDidExpireAd(_ interstitial: InterstitialRenderingAdUnit) { expired += 1 }
    func interstitialDidDisplayAd(_ interstitial: InterstitialRenderingAdUnit) { displayed += 1 }
}
final class Rewarded: NSObject, RewardedAdUnitDelegate {
    var expired = 0
    func rewardedAdDidExpire(_ rewardedAd: RewardedAdUnit) { expired += 1 }
}
final class BannerDelegate: NSObject, BannerViewDelegate {
    var expired = 0
    func bannerViewPresentationController() -> UIViewController? { nil }
    func bannerViewDidExpire(_ bannerView: BannerView) { expired += 1 }
}
final class VideoDelegate: NSObject, BannerViewVideoPlaybackDelegate {
    var events: [String] = []
    func videoPlaybackDidPause(_ banner: BannerView) { events.append("pause") }
    func videoPlaybackDidResume(_ banner: BannerView) { events.append("resume") }
    func videoPlaybackWasMuted(_ banner: BannerView) { events.append("muted") }
    func videoPlaybackWasUnmuted(_ banner: BannerView) { events.append("unmuted") }
    func videoPlaybackDidComplete(_ banner: BannerView) { events.append("complete") }
}
final class PluginDelegate: NSObject, PluginEventDelegate {
    func getPluginName() -> String { "MyRenderer" }
}

// Prebid
Prebid.shared.shouldDisableStatusCheck = true
do {
    try Prebid.initializeSDK(serverURL: "not a url")
    check(false, "an invalid server URL throws")
} catch {
    check((error as NSError).code == 9, "invalid URL error carries prebidServerURLInvalid's raw value")
}
try! Prebid.initializeSDK(serverURL: "https://pbs.example.com/openrtb2/auction")
check(Prebid.shared.prebidServerHost == "https://pbs.example.com/openrtb2/auction", "initializeSDK sets the host")
check(Prebid.shared.version == Prebid.shared.prebidMobileVersion, "version is the matching native release")

// ResultCode
check(ResultCode.prebidDemandFetchSuccess == .success, "fetch success")
check(ResultCode.prebidDemandNoBids == .noBids, "no bids")
check(ResultCode.prebidDemandTimedOut == .timeout, "timeout")
check(ResultCode.success.rawValue == 0 && ResultCode.noBids.rawValue == 7 && ResultCode.noCachedBids.rawValue == 11, "raw values")
switch ResultCode.noBids {
case .prebidDemandFetchSuccess: check(false, "switch picks the matching case")
case .prebidDemandNoBids: break
default: check(false, "switch picks the matching case")
}

// Targeting
let targeting = Targeting.shared
targeting.subjectToGDPR = true
check(targeting.subjectToGDPR == true, "subjectToGDPR is a Bool?")
targeting.subjectToGDPR = nil
check(targeting.subjectToGDPR == nil, "subjectToGDPR clears")
targeting.coppa = 1
check(targeting.subjectToCOPPA == true, "coppa sets subjectToCOPPA")
targeting.purposeConsents = "101"
check(targeting.getPurposeConsent(index: 0) == true && targeting.getPurposeConsent(index: 1) == false, "purpose consents")
check(targeting.getDeviceAccessConsent() == true, "device access consent")
targeting.addAppKeyword("sports")
check(targeting.appKeywords == "sports", "addAppKeyword(_:)")
targeting.addAppExtData(key: "section", value: "home")
check(targeting.getAppExtData()["section"] == ["home"], "app ext data")
targeting.locationPrecision = 2
check(targeting.locationDecimalPrecision?.intValue == 2, "location precision")
targeting.addExternalUserId(ExternalUserId(source: "adserver.org", uids: [UserUniqueID(uniqueId: "111", aType: 1)]))
check(targeting.externalUserIds.first?.uids.first?.uniqueId == "111", "external user ids")
targeting.removeExternalUserId("adserver.org")
check(targeting.externalUserIds.isEmpty, "removeExternalUserId(_:)")

// Original API
let banner = BannerAdUnit(configId: "banner", size: CGSize(width: 320, height: 50))
check(banner.sizes == [AdSize(width: 320, height: 50)], "BannerAdUnit(configId:size:)")
banner.adFormats = [.video]
check(banner.adFormats == [AdFormat.video], "adFormats")
banner.setAutoRefreshMillis(time: 45_000)
check(banner.autoRefreshInterval == 45, "setAutoRefreshMillis")
banner.setGPID("/123/banner")
check(banner.getGPID() == "/123/banner", "GPID")

let nativeUnit = NativeRequest(
    configId: "native",
    assets: [NativeAssetTitle(length: 90, required: true), NativeAssetData(type: DataAsset.description, required: false)],
    eventTrackers: [NativeEventTracker(event: EventType.Impression, methods: [EventTracking.Image])]
)
nativeUnit.context = ContextType.Social
nativeUnit.placementType = PlacementType.FeedContent
nativeUnit.placementCount = 3
nativeUnit.asseturlsupport = 1
check(nativeUnit.assets?.count == 2 && nativeUnit.eventtrackers?.count == 1, "assets and trackers")
check(nativeUnit.nativeParameters.contextType == .socialCentric, "context")
check(nativeUnit.nativeParameters.placementType == .contentFeed, "placement type")
check(nativeUnit.placementCount == 3 && nativeUnit.nativeParameters.aUrlSupport, "placement count, aurlsupport")
check((nativeUnit.assets?[1] as? NativeAssetData)?.type == .description_, "DataAsset.description")

let videoParameters = VideoParameters(mimes: ["video/mp4"])
videoParameters.protocols = [Signals.Protocols.VAST_2_0]
check(videoParameters.protocols?.first?.value == 2, "Signals.Protocols.VAST_2_0")
check(Signals.Placement.getPlacementByRawValue(2) == .InBanner, "getPlacementByRawValue")
check(Signals.Placement.getPlacementByRawValue(9) == nil, "getPlacementByRawValue, unknown value")
videoParameters.protocols = [Signals.Protocols.VAST_4_0, Signals.Protocols(11)]
check(videoParameters.protocols?.map(\.value) == [7, 11], "Signals.Protocols(11): a value the SDK has no constant for")
check(Signals.Api(7) == Signals.Api.OMID_1 && Signals.Plcmt.Standalone == Signals.Plcmt.NoContent, "Signals values compare by value")

// Rendering
let interstitial = InterstitialRenderingAdUnit(configID: "interstitial")
var delegate: InterstitialDelegate? = InterstitialDelegate()
interstitial.delegate = delegate
check(interstitial.delegate === delegate && interstitial.listener != nil, "delegate sets the listener")
delegate = nil
check(interstitial.delegate == nil, "the delegate is weak")
check(!interstitial.isReady, "isReady")

let rewarded = RewardedAdUnit(configID: "rewarded")
let rewardedDelegate = Rewarded()
rewarded.delegate = rewardedDelegate
check(rewarded.delegate === rewardedDelegate, "rewarded delegate")

let bannerView = BannerView(frame: CGRect(x: 0, y: 0, width: 320, height: 50), configID: "banner", adSize: CGSize(width: 320, height: 50))
bannerView.refreshInterval = 45
check(bannerView.banner.refreshIntervalSeconds == 45, "BannerView.refreshInterval")
check(bannerView.subviews.first === bannerView.banner.view, "BannerView shows the KMP banner's view")
bannerView.setImpORTBConfig("{}")
check(bannerView.getImpORTBConfig() == "{}", "BannerView ORTB config")

// Expiry, video and plugin delegates
let expiring = InterstitialRenderingAdUnit(configID: "interstitial")
let expiringDelegate = InterstitialDelegate()
expiring.delegate = expiringDelegate
(expiring.listener as? AdExpirationListener)?.onAdExpired()
expiring.listener?.onAdDisplayed()
check(expiringDelegate.expired == 1, "interstitialDidExpireAd")
check(expiringDelegate.displayed == 1, "interstitialDidDisplayAd")
(rewarded.listener as? AdExpirationListener)?.onAdExpired()
check(rewardedDelegate.expired == 1, "rewardedAdDidExpire")

let bannerDelegate = BannerDelegate()
bannerView.delegate = bannerDelegate
(bannerView.banner.listener as? AdExpirationListener)?.onAdExpired()
check(bannerDelegate.expired == 1, "bannerViewDidExpire")

let videoDelegate = VideoDelegate()
bannerView.videoPlaybackDelegate = videoDelegate
bannerView.banner.videoListener?.onVideoPaused()
bannerView.banner.videoListener?.onVideoResumed()
bannerView.banner.videoListener?.onVideoUnMuted()
bannerView.banner.videoListener?.onVideoMuted()
bannerView.banner.videoListener?.onVideoCompleted()
check(videoDelegate.events == ["pause", "resume", "unmuted", "muted", "complete"], "BannerViewVideoPlaybackDelegate")

check(bannerView.isMuted && bannerView.isSoundButtonVisible, "a banner video starts muted, with its sound button")
bannerView.isMuted = false
check(!bannerView.banner.isMuted, "BannerView.isMuted")
bannerView.additionalSizes = [CGSize(width: 300, height: 250)]
check(bannerView.additionalSizes == [CGSize(width: 300, height: 250)], "BannerView.additionalSizes")
check(bannerView.lastBidResponse == nil, "no bid response before a load")

bannerView.setPluginEventDelegate(PluginDelegate())
check(bannerView.banner.pluginEventListener?.pluginRendererName == "MyRenderer", "setPluginEventDelegate")
interstitial.setPluginEventDelegate(PluginDelegate())
check(interstitial.pluginEventListener?.pluginRendererName == "MyRenderer", "interstitial setPluginEventDelegate")

final class NativeMediationDelegate: NSObject, PrebidMediationDelegate {
    func setResponseToLocalExtras(responseId: String, keywords: [String: String]) {}
    func handleKeywordsUpdate(keywords: [String: String]) {}
    func canPerformRefresh() -> Bool { false }
}

let mediationNative = MediationNativeAdUnit(configId: "native", mediationDelegate: NativeMediationDelegate())
mediationNative.addNativeAssets([NativeAssetTitle(length: 90, required: true)])
mediationNative.setContextType(.Social)
mediationNative.setPlacementCount(2)
mediationNative.setPrivacy(1)
check(mediationNative.nativeParameters.assets?.count == 1, "MediationNativeAdUnit.addNativeAssets")
check(mediationNative.nativeParameters.contextType == .socialCentric && mediationNative.nativeParameters.placementCount?.intValue == 2, "MediationNativeAdUnit setters")
check(mediationNative.nativeParameters.privacy, "MediationNativeAdUnit.setPrivacy")

// Native iOS types over members whose Kotlin type differs.
let sizedBanner = BannerParameters()
sizedBanner.adSizes = [CGSize(width: 320, height: 50), CGSize(width: 300, height: 250)]
check(sizedBanner.adSizes == [CGSize(width: 320, height: 50), CGSize(width: 300, height: 250)], "BannerParameters.adSizes is [CGSize]?")
let sizedVideo = VideoParameters(mimes: ["video/mp4"])
sizedVideo.adSize = CGSize(width: 300, height: 250)
check(sizedVideo.adSize == CGSize(width: 300, height: 250), "VideoParameters.adSize is CGSize?")
check(ResultCode.prebidDemandFetchSuccess.name() == "Prebid demand fetch successful", "ResultCode.name() gives the native text")
check(PrebidLocalCacheIdKey == "hb_cache_id_local", "PrebidLocalCacheIdKey")
let sizedRequest = PrebidRequest(bannerParameters: sizedBanner, isInterstitial: false)
check(sizedRequest.bannerParameters === sizedBanner && !sizedRequest.isInterstitial, "PrebidRequest(bannerParameters:…)")

var sizeError: Error?
AdViewUtils.findPrebidCreativeSize(UIView(), success: { _ in }, failure: { sizeError = $0 })
check((sizeError as NSError?)?.code == Int(PbFindSizeError.companion.NO_WEBVIEW_CODE), "AdViewUtils.findPrebidCreativeSize without a web view")

// The rest of the iOS names.
check(AdFormat.banner.rawValue == 1 && AdFormat.video.rawValue == 2 && AdFormat.native.rawValue == 4, "AdFormat.rawValue")
check(AdFormat.allCases.count == 3 && AdFormat.video.stringEquivalent == "video", "AdFormat.allCases / stringEquivalent")
check(Position.topLeft.rawValue == 0 && Position.bottomRight.rawValue == 6, "Position.rawValue")
check(Position.getPositionByStringLiteral("TopRight") == .topRight && Position.getPositionByStringLiteral("x") == nil, "Position.getPositionByStringLiteral")
check(DataAsset.ctatext.exchangeID == 12 && DataAsset.sponsored.rawValue == 1, "DataAsset.exchangeID")
check(NativeDataAssetType.ctaText.rawValue == 12 && NativeImageAssetType.main.rawValue == 3, "native response asset types")
check(TrackingEvent.request.rawValue == 0 && TrackingEvent.unknown.rawValue > TrackingEvent.prebidWin.rawValue, "TrackingEvent")

let video = VideoParameters(mimes: ["video/mp4"])
video.protocols = [Signals.Protocols.VAST_2_0]
video.setSize(NSValue(cgSize: CGSize(width: 640, height: 480)))
check(video.adSize?.width == 640 && video.rawProtocols == [2], "VideoParameters.setSize / rawProtocols")

final class PrebidEventDelegateProbe: NSObject, PrebidEventDelegate {
    var request: Data?
    func prebidBidRequestDidFinish(requestData: Data?, responseData: Data?) { request = requestData }
}
final class Provider: NSObject, ExtendedIdProvider {
    let providerInfo = ExtendedIdProviderInfo(name: "p", version: "1")
    func getExtendedIds() -> [any ExtendedId] { [] }
}
final class RawProvider: NSObject, ExtendedIdProvider {
    let ids: [any ExtendedId]
    init(ids: [any ExtendedId]) { self.ids = ids }
    let providerInfo = ExtendedIdProviderInfo(name: "raw", version: "1")
    func getExtendedIds() -> [any ExtendedId] { ids }
}
let provider = Provider()
Prebid.register(provider, as: .extendedIds)
check(Prebid.contains(provider, as: .extendedIds), "Prebid.register(_:as:)")
Prebid.unregister(provider, as: .extendedIds)
check(!Prebid.contains(provider, as: .extendedIds), "Prebid.unregister(_:as:)")
check(PluginCapability.renderer.name == "renderer", "PluginCapability.name")
check(ExtendedIdProviderInfo(name: "p", version: "1") == ExtendedIdProviderInfo(name: "p", version: "1"), "ExtendedIdProviderInfo equality")

// iOS ExtendedIdProvider lifecycle: onRegister when a registration adds the provider, onUnregister on the one registered.
final class LifecycleProvider: NSObject, ExtendedIdProvider {
    var events: [String] = []
    let providerInfo = ExtendedIdProviderInfo(name: "lifecycle", version: "1")
    func getExtendedIds() -> [any ExtendedId] { [] }
    func onRegister() { events.append("register") }
    func onUnregister() { events.append("unregister") }
}
let lifecycle = LifecycleProvider(), duplicate = LifecycleProvider()
Prebid.register(lifecycle, as: .extendedIds)
Prebid.register(duplicate, as: .extendedIds)
check(lifecycle.events == ["register"] && duplicate.events.isEmpty, "ExtendedIdProvider.onRegister, not for a duplicate")
Prebid.unregister(duplicate, as: .extendedIds)
check(lifecycle.events == ["register", "unregister"] && duplicate.events.isEmpty && !Prebid.contains(lifecycle, as: .extendedIds),
      "ExtendedIdProvider.onUnregister on the provider registered")

// iOS PrebidEventDelegate, held weakly.
final class EventDelegate: NSObject, PrebidEventDelegate {
    func prebidBidRequestDidFinish(requestData: Data?, responseData: Data?) {}
}
var eventDelegate: EventDelegate? = EventDelegate()
Prebid.shared.eventDelegate = eventDelegate
check(Prebid.shared.eventDelegate === eventDelegate && Prebid.shared.__kmpEventDelegate != nil, "Prebid.eventDelegate")
eventDelegate = nil
check(Prebid.shared.eventDelegate == nil, "Prebid.eventDelegate is weak")
Prebid.shared.eventDelegate = nil
let bridged = PrebidEventDelegateProbe()
Prebid.shared.eventDelegate = bridged
Prebid.shared.__kmpEventDelegate?.onBidResponse(request: "{\"id\":1}", response: "{}")
check(bridged.request.flatMap { String(data: $0, encoding: .utf8) } == "{\"id\":1}", "PrebidEventDelegate gets the request as Data")
Prebid.shared.eventDelegate = nil

let eid = ExternalUserId(source: "adserver.org", uniqueIds: [ExternalUserId.UniqueId(uniqueId: "abc", aType: 1, ext: nil)])
check((eid.toJSONDictionary()["uids"] as? [[String: Any]])?.first?["id"] as? String == "abc", "ExternalUserId.toJSONDictionary")

Targeting.shared.itunesID = "123456"
check(Targeting.shared.bundleName == "123456", "Targeting.itunesID")
Targeting.shared.coordinate = NSValue(mkCoordinate: CLLocationCoordinate2D(latitude: 10.5, longitude: 106.7))
check(Targeting.shared.userLatitude?.doubleValue == 10.5 && Targeting.shared.coordinate != nil, "Targeting.coordinate")
Targeting.shared.addParam("https://apps.apple.com/app/id123456", withName: "url")
Targeting.shared.addParam("v", withName: "k")
check(Targeting.shared.storeURL == "https://apps.apple.com/app/id123456" && Targeting.shared.parameterDictionary["k"] == "v", "Targeting.addParam")
Targeting.shared.location = CLLocation(latitude: 1, longitude: 2)
check(Targeting.shared.location?.coordinate.latitude == 1, "Targeting.location")

let request = PrebidRequest()
request.setImpORTBConfig("{\"bidfloor\":1}")
check(request.getImpORTBConfig() == "{\"bidfloor\":1}", "PrebidRequest.setImpORTBConfig")
mediationNative.setGlobalORTBConfig("{}")
check(mediationNative.nativeAdUnit.globalOrtbConfig == "{}", "MediationNativeAdUnit.setGlobalORTBConfig")

let rendering = InterstitialRenderingAdUnit(configID: "i")
rendering.adPosition = .header
check(rendering.adPosition == .header, "InterstitialRenderingAdUnit.adPosition")
bannerView.bannerParameters.api = [Signals.Api.MRAID_3]
check(bannerView.banner.bannerParameters?.rawAPI == [6], "BannerView.bannerParameters")
check(Prebid.shared.timeoutMillisDynamic == nil && !Prebid.shared.timeoutUpdated, "Prebid.timeoutMillisDynamic")

// Full-screen video options. The end of the video shows the close button, as on Android: no auto close.
check(!rendering.isAutoCloseOnCompletionEnabled && !rendering.isVideoProgressIndicatorVisible, "InterstitialRenderingAdUnit video defaults")
rendering.isAutoCloseOnCompletionEnabled = true
check(rendering.isAutoCloseOnCompletionEnabled, "InterstitialRenderingAdUnit auto close")
rendering.isAutoCloseOnCompletionEnabled = false
rendering.isVideoProgressIndicatorVisible = true
check(!rendering.isAutoCloseOnCompletionEnabled && rendering.isVideoProgressIndicatorVisible, "InterstitialRenderingAdUnit video options")
check(RewardedAdUnit(configID: "r").isVideoProgressIndicatorVisible, "RewardedAdUnit shows the countdown by default")
let mediationInterstitial = MediationInterstitialAdUnit(configId: "mi", formats: [.video], delegate: NativeMediationDelegate())
check(!mediationInterstitial.isAutoCloseOnCompletionEnabled && !mediationInterstitial.isVideoProgressIndicatorVisible, "MediationInterstitialAdUnit video defaults")

// Native markup models, as iOS reads them.
let markup = NativeAdMarkup(jsonString: #"{"native": {"ver": "1.2", "assets": [{"id": 3, "required": 1, "title": {"text": "T"}}], "link": {"url": "https://c", "clicktrackers": ["https://t"]}, "imptrackers": ["https://i"], "ext": {"k": "v"}}}"#)
check(markup?.version == "1.2" && markup?.assets?.first?.id == 3 && markup?.assets?.first?.required == 1, "NativeAdMarkup(jsonString:) assets")
check(markup?.assets?.first?.title?.text == "T" && markup?.link?.clicktrackers == ["https://t"] && markup?.imptrackers == ["https://i"], "NativeAdMarkup(jsonString:) fields")
check(markup?.ext?["k"] as? String == "v", "NativeAdMarkup ext")
check(NativeAdMarkup(jsonString: "") == nil && NativeAdMarkup(jsonString: "nope") == nil, "NativeAdMarkup(jsonString:) rejects bad JSON")
check(NativeAdMarkup(jsonDictionary: ["ver": "1.1", "privacy": "https://p"]).privacy == "https://p", "NativeAdMarkup(jsonDictionary:)")
check(NativeLink(jsonDictionary: ["url": "https://u", "fallback": "https://f"]).fallback == "https://f", "NativeLink(jsonDictionary:)")

// SingleContainerInt video fields take integer literals.
let videoParams = VideoParameters(mimes: ["video/mp4"])
videoParams.maxDuration = 30
videoParams.minBitrate = 300
check(videoParams.maxDuration?.value == 30 && videoParams.minBitrate == SingleContainerInt(integerLiteral: 300) && videoParams.linearity == nil, "VideoParameters SingleContainerInt fields")

// Raw extended IDs, location, codes.
let rawJson: [String: Any] = ["source": "example.com", "uids": [["id": "abc", "atype": 1]], "mm": 2]
let rawId = RawExtendedId(json: rawJson)
check(rawId?.source == "example.com" && (rawId?.toJSONDictionary() as NSDictionary?) == rawJson as NSDictionary, "RawExtendedId(json:)")
check(RawExtendedId(json: ["uids": []]) == nil && RawExtendedId(json: ["source": 123]) == nil, "RawExtendedId(json:) needs a source")
check(RawExtendedId(json: ["source": "example.com", "uids": [["id": Date()]]]) == nil, "RawExtendedId(json:) needs valid JSON")
let rawProvider = RawProvider(ids: [rawId!, ExternalUserId(source: "", uniqueIds: [])])
TargetingParams.shared.registerExtendedIdProvider(provider: rawProvider)
let collected = TargetingParams.shared.getExtendedIds()
check(collected.contains { $0.source == "example.com" } && !collected.contains { $0.source.isEmpty }, "a provider's RawExtendedId is collected, an empty ID is not")
TargetingParams.shared.unregisterExtendedIdProvider(provider: rawProvider)
Prebid.shared.locationUpdatesEnabled = true
check(Prebid.shared.shareGeoLocation, "locationUpdatesEnabled sets shareGeoLocation")
Prebid.shared.locationUpdatesEnabled = false
check(ResultCode.prebidSDKMisusePreviousFetchNotCompletedYet.rawValue == 8001, "prebidSDKMisusePreviousFetchNotCompletedYet raw value")
check(InitializationStatus.failed.rawValue == 1 && InitializationStatus.serverStatusWarning.rawValue == 2 && InitializationStatus.serverStatusSkipped.rawValue == 3, "PrebidInitializationStatus raw values")
mediationInterstitial.additionalSizes = [CGSize(width: 320, height: 480)]
check(mediationInterstitial.additionalSizes == [CGSize(width: 320, height: 480)], "MediationInterstitialAdUnit.additionalSizes")

// The imp.native object of a native request, as iOS gives it.
let nativeRequestForObject = NativeRequest(configId: "native-object", assets: [NativeAssetTitle(length: 25, required: true)])
if let requestObject = nativeRequestForObject.getNativeRequestObject(), let requestJson = requestObject["request"] as? String {
    check(requestObject["ver"] as? String == "1.2" && requestJson.contains("\"len\":25"), "NativeRequest.getNativeRequestObject()")
} else {
    check(false, "NativeRequest.getNativeRequestObject()")
}

// iOS IMAUtils: the GAM in-stream ad tag URL.
let inStreamUrl = try? IMAUtils.shared.generateInstreamUriForGAM(adUnitID: "/1/video", adSlotSizes: [.Size640x480], customKeywords: ["hb_pb": "0.50"])
check(inStreamUrl == "https://pubads.g.doubleclick.net/gampad/ads?output=xml_vast4&unviewed_position_start=1&gdfp_req=1&env=vp&sz=640x480&iu=/1/video&cust_params=hb_pb%3D0.50", "IMAUtils.generateInstreamUriForGAM")
check((try? IMAUtils.shared.generateInstreamUriForGAM(adUnitID: "/1/video", adSlotSizes: [], customKeywords: nil)) == nil, "IMAUtils throws without a size")

// iOS debugLogFileEnabled: a warning the SDK logs lands in the file.
PrebidLogFile.shared.clearLogFile()
Prebid.shared.debugLogFileEnabled = true
let emptyIdProvider = RawProvider(ids: [ExternalUserId(source: "", uniqueIds: [])])
TargetingParams.shared.registerExtendedIdProvider(provider: emptyIdProvider)
_ = TargetingParams.shared.getExtendedIds()
TargetingParams.shared.unregisterExtendedIdProvider(provider: emptyIdProvider)
Prebid.shared.debugLogFileEnabled = false
check(PrebidLogFile.shared.getLogFileAsString()?.contains("Skipping an ID from raw") == true, "debugLogFileEnabled writes the log file")
PrebidLogFile.shared.clearLogFile()
check(PrebidLogFile.shared.getLogFileAsString() == "", "PrebidLogFile.clearLogFile")
// KMP's ad event stream: a closure listener, the event names, the consent gate.
let adEventListener = AdEvents.shared.addListener { event in print(event.name, event.toMap()) }
AdEvents.shared.removeListener(listener: adEventListener)
check(AdEventType.viewableImpression.eventName == "viewable_impression", "AdEventType.eventName")
check(AdEventType.auctionResponse.stage == AdEventStage.auction, "AdEventType.stage")
Targeting.shared.subjectToCOPPA = true
check(!AdEvents.shared.isAllowedByConsent, "AdEvents off under COPPA")
Targeting.shared.subjectToCOPPA = nil
check(AdEvents.shared.isAllowedByConsent, "AdEvents on without privacy signals")

let objcChecks = Int(PBMRunObjCChecks())
print("PrebidMobile Swift module: \(checks) checks passed, and \(objcChecks) from Objective-C")
