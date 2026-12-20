<!-- Generated from website/docs/migration.mdx by scripts/build_migration_plugin_data.py. -->

# Migrating from the native SDKs

Most code written for Prebid's native SDKs keeps its names. The KMP SDK has one API, written in Kotlin, and a layer of native names on top:

- **Android:** the native names are members of the same Kotlin classes. `PrebidMobile` and `TargetingParams` members are static for Java, properties also have their `setX` / `getX` form, and constructors with default arguments have Java overloads.
- **iOS:** the `PrebidMobile` Swift module gives the iOS SDK's names. It has type aliases (`Prebid`, `Targeting`, `NativeRequest`), extensions (`delegate`, `Bool?` consent flags, `ResultCode.prebidDemandFetchSuccess`) and a `BannerView` that is a `UIView`. It re-exports `PrebidMobileKMP`, so the Kotlin names work too.

## Find what changes in your app

The repository has a scanner that reads an app (Kotlin, Java, Swift, Objective-C, Gradle files, Podfile, Swift
package and Xcode project) and lists, with file and line, each dependency to replace, each Android import whose
package differs, and each native name this SDK doesn't have, with what to write instead. It uses the tables on this
page and the measured API coverage.

```bash
python3 plugins/prebid-kmp-migration/skills/migrate-to-prebid-kmp/scripts/scan_prebid_usage.py path/to/app
```

Add `--json` for output a script can read. Names are matched as text: a finding is a place to look at, and the
compiler has the last word.

### With Claude Code

The same scanner is part of `prebid-kmp-migration`, a [Claude Code](https://claude.com/claude-code) plugin. Its
skill swaps the dependencies, rewrites the imports and names, checks the app against the
[behavior differences](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/platform-differences), and builds until the app compiles:

```text
/plugin marketplace add thanhhaidev/prebid-mobile-kmp
/plugin install prebid-kmp-migration@prebid-mobile-kmp
```

Then ask for it in your app's folder, for example *"move this app from prebid-mobile-android to Prebid Mobile KMP"*.
From a clone of this repository, `claude --plugin-dir plugins/prebid-kmp-migration` loads it without installing.

## Coverage

Measured from compiled code, 94% of the documented Android members and 93% of the iOS members exist under the same name ([Benchmark](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/benchmark)). Names, not signatures, and as Java sees them: from Kotlin, a native getter or setter is a property here (see Android below). The rest are below: names that change, and native API that has no equivalent here. Where KMP has no equivalent, the name is left out, not faked, so the compiler shows you each place to change.

## Android

1. Swap the dependency: `org.prebid:prebid-mobile-sdk*` becomes `io.github.thanhhaidev:prebid-mobile-kmp*` at the
   KMP version, and the OM SDK artifact goes away.
2. Raise `minSdk` to 23, or 24 with the GAM, Next-Gen or AdMob module.
3. Keep the imports: the classes are in the native SDK's packages (`org.prebid.mobile.api.rendering.BannerView`,
   `org.prebid.mobile.api.data.AdUnitFormat`…). In Kotlin, `org.prebid.mobile.BannerView` and the other short names
   work too.

The rest of a typical Java integration compiles unchanged:

```java

AdManagerAdRequest.Builder request = new AdManagerAdRequest.Builder();
PrebidMobile.setPrebidServerAccountId("0689a263-318d-448b-a3d4-b02e8a709d9d");
PrebidMobile.initializeSdk(context, "https://prebid-server-test-j.prebid.org/openrtb2/auction", status -> {});
TargetingParams.setSubjectToGDPR(true);
TargetingParams.addExternalUserId(new ExternalUserId("adserver.org", Collections.singletonList(new ExternalUserId.UniqueId("111", 1))));

BannerAdUnit adUnit = new BannerAdUnit("prebid-demo-banner-320-50", 320, 50);
adUnit.setAutoRefreshInterval(30);
adUnit.fetchDemand(request, resultCode -> {});
```

In Kotlin, a native getter or setter is a Kotlin property here, so the call becomes property syntax. The compiler
shows each one as an unresolved `setX`; the code that already used property syntax compiles unchanged:

```kotlin nocheck
// native (Java SDK, called from Kotlin)
adUnit.setAutoRefreshInterval(30)
TargetingParams.setSubjectToGDPR(true)
// KMP
adUnit.autoRefreshInterval = 30
TargetingParams.subjectToGDPR = true
```

The native listener interfaces (`BannerViewListener`, `InterstitialAdUnitListener`...) take nullable arguments, as
Kotlin reads them from Java, so `override fun onAdLoaded(bannerView: BannerView?)` overrides them unchanged.

### Names that change

| Native | KMP |
| --- | --- |
| `NativeDataAsset.DATA_TYPE`, `NativeAdUnit.CONTEXT_TYPE`, `NativeAdUnit.CONTEXTSUBTYPE`, `NativeAdUnit.PLACEMENTTYPE`, `NativeImageAsset.IMAGE_TYPE`, `NativeEventTracker.EVENT_TYPE`, `NativeEventTracker.EVENT_TRACKING_METHOD` | `NativeDataAsset.DataType`, `NativeParameters.ContextType`, `NativeParameters.ContextSubtype`, `NativeParameters.PlacementType`, `NativeImageAsset.ImageType`, `NativeEventTracker.EventType`, `NativeEventTracker.TrackingMethod`, in the same order; the entries keep their names |
| `nativeData.getType()`, `nativeImage.getType()` (a `NativeData.Type`, `NativeImage.Type`) | `type` is the OpenRTB number, as on iOS: `NativeData.Type.getFromTypeNumber(nativeData.type)`, `NativeImage.Type.getTypeFromNumber(nativeImage.type)`. The two enums keep their names and entries |
| `PrebidMobile.LogLevel` | `LogLevel` (`org.prebid.mobile`) |
| `TargetingParams.setUserLatLng(Float, Float)` | `setUserLatLng(Double, Double)` |
| `override fun onComplete(resultCode: ResultCode?)` in a Kotlin `OnCompleteListener` | `resultCode: ResultCode`: never null here |
| `BidResponseCache.getInstance().popBidResponse(responseId)` (an internal class, `org.prebid.mobile.rendering.bidding.display`) | `PrebidMediation.takeBid(responseId, PrebidMediation.keywords(responseId))` |
| A plugin renderer of the app's own (`createBannerAdView(context, displayViewListener, …, adUnitConfiguration, bidResponse)`) | The KMP plugin API, the same on iOS: `createBannerView(container, bid, listener)` with a `PluginBid` and a `BannerViewListener`, `createInterstitialController(context, bid, listener)`; `name`, `version`, `dataJson` are properties. See [below](#your-own-plugin-renderers-event-handlers-and-adapters) |
| `PrebidMobile.setPbsConfig` | Not needed: server ad settings are read from the response |
| `override fun getProviderInfo()` in a Kotlin `ExtendedIdProvider` | `override val providerInfo` (a property, as on iOS). Java implementations are unchanged |
| `NativeAdProvider.getNativeAd(extras)` (an internal class, `org.prebid.mobile.rendering.utils.ntv`) | `PrebidMediation.nativeAd(extras.getString(NativeAdUnit.BUNDLE_KEY_CACHE_ID))` (`org.prebid.mobile.api.mediation`), which also reports the win event |

The listeners in `org.prebid.mobile.api.rendering.listeners` (`BannerViewListener`, `BannerVideoListener`, `InterstitialAdUnitListener`, `RewardedAdUnitListener`) have the native signatures: the ad unit as first argument, `AdException`, a default `onAdExpired`. `setBannerListener`, `setInterstitialAdUnitListener` and `setRewardedAdUnitListener` take them. The cross-platform listeners in `org.prebid.mobile` (no ad unit argument, `onAdFailed(PrebidAdError)`) work too; an ad unit takes either.

## iOS

Replace the native packages (`prebid-mobile-ios-sdk`, `prebid-mobile-ios-adapters`) or pods with the one KMP Swift package at its own version, from 1.0.0, and keep the products (see [Installation](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/installation)). The deployment target is iOS 15. With the KMP adapters, Google Mobile Ads and AppLovin come from their Swift packages, so drop their pods. Keep `import PrebidMobile`:

```swift

try Prebid.initializeSDK(serverURL: "https://prebid-server-test-j.prebid.org/openrtb2/auction") { status, error in }
Prebid.shared.prebidServerAccountId = "0689a263-318d-448b-a3d4-b02e8a709d9d"
Targeting.shared.subjectToGDPR = true

let request = AdManagerRequest()
let adUnit = BannerAdUnit(configId: "prebid-demo-banner-320-50", size: CGSize(width: 320, height: 50))
adUnit.fetchDemand(adObject: request) { resultCode in
    if resultCode == .prebidDemandFetchSuccess { /* load the ad */ }
}

let bannerView = PrebidMobile.BannerView(frame: CGRect(x: 0, y: 0, width: 320, height: 50),
                                         configID: "prebid-demo-banner-320-50",
                                         adSize: CGSize(width: 320, height: 50))
bannerView.loadAd()
```

One default differs: at the end of an interstitial video without an end card, the ad shows its close button, as on Android, instead of closing itself. For the native iOS behavior, set `isAutoCloseOnCompletionEnabled = true` on `InterstitialRenderingAdUnit` or `MediationInterstitialAdUnit`.

### Names that change {#ios-names-that-change}

| Native | KMP |
| --- | --- |
| `switch` on `ResultCode` over every native case | Add a `default:`. The native names are there, but some share a code: `prebidServerNotSpecified` and `prebidServerURLInvalid` are both `.invalidHostUrl`. `rawValue` gives the native number |
| `Prebid.shared.timeoutMillis: Int` | `Int32` |
| `GAMBannerEventHandler.adSizes`, a `[CGSize]` | `[AdSize]`, as KMP's `BannerEventHandler` requires: `.cgSize` gives each one's `CGSize` |
| `Prebid.shared.locationUpdatesEnabled` | The same name, for `shareGeoLocation`: the SDK reads the location the system last had at each request, and it is off until you turn it on (native iOS: on) |
| `Log.logToFile`, `Log.getLogFileAsString()`, `Log.clearLogFile()` | `Prebid.shared.debugLogFileEnabled`, then `PrebidLogFile.shared.getLogFileAsString()` and `clearLogFile()`. `Log` keeps its levels (`Log.error(…)`…) |
| `Log.setCustomLogger(_:)` | `Prebid.shared.customLogger` |
| `ImageHelper.downloadImageAsync(_:completion:)` | Not ported: a helper the native SDK made public for its own use. Download the image with `URLSession` or the app's image library |
| A plugin renderer of the app's own (`PrebidMobilePluginRenderer` on the native SDK's classes) | The KMP plugin API: see [below](#your-own-plugin-renderers-event-handlers-and-adapters) |
| A primary ad server of the app's own (`BannerEventHandler`, `InterstitialEventHandlerProtocol`, `RewardedEventHandlerProtocol`) | The KMP event handler protocols: see [below](#your-own-plugin-renderers-event-handlers-and-adapters). The GAM handlers keep their native names |
| A mediation adapter of the app's own (`PrebidMediationDelegate` with `setUpAdObject(with:)`) | The KMP `PrebidMediationDelegate`: see [below](#your-own-plugin-renderers-event-handlers-and-adapters). The AdMob and MAX utils keep their native names |
| `readsCachedLocationOnStart` | Not ported: the location is read at the request, not at start |
| A `Signals` value from an integer literal (`let api: Signals.Api = 7`) | `Signals.Api(7)` |
| `adUnitConfig.adConfiguration.videoControlsConfig` (`VideoControlsConfiguration`) | Properties of the ad unit, under the same names (`isMuted`, `skipDelay`, `closeButtonArea`, `isAutoCloseOnCompletionEnabled`…). KMP doesn't expose the ad unit's configuration object |
| `Position.center`, `.custom`, `.undefined` | Not ported: the native setters of `closeButtonPosition` and `skipButtonPosition` keep only `topLeft` and `topRight`, as KMP does. (`AdPosition.locked` is unavailable natively too.) |
| The `BannerView` modal and display delegate methods (`willPresentModal`, `trackImpression`…), `PluginRendererFactory`, `RewardedConfig`, `NativeAdConfiguration`, `NativeMarkupRequestObject` | Not ported: the native SDK's own plumbing, callbacks between its classes and objects reached only through `adUnitConfig`. `NativeRequest.getNativeRequestObject()` is there, and gives the same `imp.native` object |

#### Your own plugin renderers, event handlers and adapters

These extension points have one shape on both platforms in KMP, Android's, so code written against the native iOS
protocols changes:

- **Plugin renderers** ([Plugin renderers](./measurement#plugin-renderers)):
  - `createBannerView(container:bid:listener:)` gets a `PluginBid` and a `BannerViewListener`: call `onAdLoaded()`
    or `onAdFailed(error:)`.
  - `createInterstitialController(context:bid:listener:)` returns a `PluginInterstitialController`
    (`show(presenter:)`, `destroy()`), which reports through its `PluginInterstitialListener`.
  - The renderer gives `dataJson` (native `data`), `sendsWinNotice` and `isSupportRenderingFor(adUnit:)`.
  - A renderer that conforms to `PluginEventSupport` gets `registerEventDelegate(pluginEventDelegate:adUnitConfigFingerprint:)`
    and `unregisterEventDelegate(adUnitConfigFingerprint:)`, as natively. `didInjectView` is not ported.
- **Event handlers** (`BannerEventHandler`, `InterstitialEventHandler`, `RewardedEventHandler`):
  - `requestAd(bid:)` gets Prebid's winning `PrebidBid`, nil when there is none.
  - Report to the listener that `setBannerEventListener(listener:)` (or the interstitial or rewarded one) gives:
    `onPrebidSdkWin()`, `onAdServerWin(view:adSize:)`, `onAdFailed(error:)`… This replaces the two delegates.
  - Full screen: `show(presenter:)`. Also `trackImpression()` and `destroy()`.
- **Mediation adapters** (`PrebidMediationDelegate`):
  - `setResponseToLocalExtras(responseId:keywords:)` stores the bid where the adapter finds it.
  - `handleKeywordsUpdate(keywords:)` gives a new bid's keywords.
  - `canPerformRefresh()` replaces the visibility check of `getAdView()`.

In files that also import Google Mobile Ads 12 or later, qualify the names both SDKs declare, as with the native SDK: `PrebidMobile.BannerView`, `PrebidMobile.NativeAd`. KMP also declares `AdSize` (the size of a Prebid ad unit), which the native SDK does not, so in those files Google's `AdSize` becomes `GoogleMobileAds.AdSize`, and Prebid's is `PrebidMobile.AdSize`.

### Objective-C

Keep `@import PrebidMobile;` and the adapters' `@import PrebidMobileGAMEventHandlers;`, `PrebidMobileAdMobAdapters` and `PrebidMobileMAXAdapters`. The module gives Objective-C the native SDK's names: its classes (`Prebid`, `Targeting`, `BannerAdUnit`, `NativeRequest`, `NativeAssetData`, `PBMBidInfo`, `PBMLog`, `GAMRewardedAdEventHandler`…), its `NS_ENUM`s `ResultCode`, `DataAsset` and `PrebidInitializationStatus`, and its selectors:

```objc
@import GoogleMobileAds;
@import PrebidMobile;

NSError *error = nil;
[Prebid initializeSDKWithServerURL:@"https://prebid-server-test-j.prebid.org/openrtb2/auction"
                             error:&error
                                  :^(enum PrebidInitializationStatus status, NSError *initError) {}];
Prebid.shared.prebidServerAccountId = @"0689a263-318d-448b-a3d4-b02e8a709d9d";

GAMRequest *request = [GAMRequest request];
BannerAdUnit *adUnit = [[BannerAdUnit alloc] initWithConfigId:@"prebid-demo-banner-320-50" size:CGSizeMake(320, 50)];
[adUnit fetchDemandWithAdObject:request completion:^(enum ResultCode resultCode) {
    if (resultCode == ResultCodePrebidDemandFetchSuccess) { /* load the ad */ }
}];
```

Prebid's own Objective-C demo app compiles against it with the changes below and those of the table above.
[Benchmark](./benchmark#api-compatibility) has the coverage.

| Native | KMP |
| --- | --- |
| `reward.count`, an `NSNumber *` | An `int32_t`: `(double)reward.count` |
| A plugin renderer in Objective-C | The KMP plugin API, as in Swift: `createBannerViewContainer:bid:listener:` with `PluginBid` and `id<BannerViewListener>`, `createInterstitialControllerContext:bid:listener:` returning an `id<PluginInterstitialController>` (`showPresenter:`, `destroy`). A failure is a `PrebidAdError`, made with a KMP code: `[[PrebidAdError alloc] initWithResultCode:PMKMPResultCode.invalidAdObject message:…]` |
| `initializeSDKWithServerURL:nonTrackingURLString:…` | Not ported, as `Host`'s non-tracking URL |
| A KMP type without a native name | The framework's prefix: `PMKMPResultCode` (the Kotlin enum behind `ResultCode`), `PMKMPAdSize` |

## Not ported, on both platforms

- Classes the native SDKs make public for their own use: `Util` (only `Util.generateInstreamUriForGam` is there, and iOS `IMAUtils`), `VisibilityMonitor`, `PrebidRenderer`, the ORTB model classes. `LogUtil`, `Host` and `CacheManager` are there with their public members.

The full list, name by name, is in `benchmarks/results/api-coverage-android.json` and `api-coverage-ios.json`. Behavior differences are in [Differences from the native SDKs](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/platform-differences).
