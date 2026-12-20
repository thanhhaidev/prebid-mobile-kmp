# Changelog

Prebid Mobile KMP follows [semantic versioning](https://semver.org) on its own: `1.0.0`, `1.1.0`, `2.0.0`.
Each release also names the **Prebid Mobile version**, the native Prebid Mobile release
([Android](https://github.com/prebid/prebid-mobile-android), [iOS](https://github.com/prebid/prebid-mobile-ios))
whose features, behavior and bid request format it matches.

| Change | Version bump |
| --- | --- |
| Breaking change to the public API, or a new Prebid Mobile major (4.x) | major |
| New feature, or a new Prebid Mobile minor or patch | minor |
| Bug fix with the same Prebid Mobile version | patch |

At runtime: `PrebidMobile.sdkVersion` is the KMP version, `PrebidMobile.prebidMobileVersion` the Prebid Mobile version.
Bid requests carry the Prebid Mobile version (`imp.displaymanagerver`, `app.ext.prebid.version`, the `PrebidRenderer`
version), because Prebid Server reads them as a Prebid Mobile version, and the KMP version in
`app.ext.prebid.kmp.version`, so that Prebid Server and buyers can tell this SDK apart.

## 1.0.0 — Prebid Mobile 3.5.0

First release: one Kotlin Multiplatform codebase for Android (AAR) and iOS (XCFramework and Swift package) that
replaces both native Prebid Mobile SDKs. An independent project, not affiliated with Prebid.org, derived from the
Prebid Mobile SDKs (Apache 2.0): `NOTICE` has the attributions and ships in `META-INF` of every Maven artifact.

### Packages

- Maven Central, group `io.github.thanhhaidev`: `prebid-mobile-kmp`, `prebid-mobile-kmp-gam-event-handlers`,
  `prebid-mobile-kmp-next-gen-event-handlers`, `prebid-mobile-kmp-admob-adapters` and
  `prebid-mobile-kmp-max-adapters` (the native artifacts' names with `kmp` for `sdk`), and `prebid-mobile-kmp-compose`
  (Compose Multiplatform, no native counterpart). The Kotlin packages stay `org.prebid.mobile...`. The IAB Open
  Measurement SDK 1.4.1 is inside the AAR.
- Swift package: the native iOS SDK's products and modules (`PrebidMobile`, `PrebidMobileGAMEventHandlers`,
  `PrebidMobileAdMobAdapters`, `PrebidMobileMAXAdapters`), and `PrebidMobileKMP` with the Kotlin names. Xcode embeds
  `OMSDK_Prebidorg.framework` and links the adapter classes: *Embed & Sign* and `-ObjC` are only for an app that links
  the XCFramework by hand. A checkout's `Package.swift` also vends `GoogleMobileAds` and `AppLovinSDK`, so an app that
  depends on them by product name resolves against a checkout as against a release.
- Requirements: Android minSdk 23 (24 with the GAM, Next-Gen or AdMob module), iOS 15 through the Swift package (the
  XCFramework alone: iOS 14). Runtime dependencies: `kotlinx-coroutines-core` and `kotlinx-serialization-json` only.

### Features of Prebid Mobile 3.5.0, on both platforms

- Original API: banner, interstitial, video, rewarded, native, multiformat (`PrebidAdUnit`), in-stream video,
  `fetchDemand` with GAM (also a GMA Next-Gen request builder on Android), AdMob, a `Bundle`, a MAX native loader or
  custom keywords, native from GAM custom templates, the Prebid impression tracker and `PrebidNativeAd`. In-stream
  video with GAM: Android `Util.generateInstreamUriForGam`, iOS `IMAUtils` and `IMAAdSlotSize`.
- Rendering API: `BannerView` (HTML, MRAID 3.0, VAST video), `InterstitialRenderingAdUnit`, `RewardedAdUnit` (end
  cards, server-driven reward rules), plugin renderers, the in-app browser (the SDK's web view screen on Android,
  `SFSafariViewController` on iOS).
- MRAID 3.0: `window.MRAID_ENV`, `exposureChange`, `audioVolumeChange`, `getCurrentAppOrientation`, `getLocation`,
  `unload`, one-part and two-part expand (`expand(url)`), `resize`, `playVideo` (the platform's full-screen player),
  `createCalendarEvent` (the calendar app on Android, the system's New Event screen on iOS 17 and later),
  `storePicture` (after asking the user), `setOrientationProperties`, and `supports()` true only where a feature
  works. `useCustomClose` is kept in the expand properties only: the SDK's close button always shows, as MRAID 3
  says. Rendering requests list MRAID 3 (`banner.api` 6).
- VAST 2–4: wrappers, media file and companion choice, tracking, error codes and macros, end cards.
- Ad servers: GAM event handlers (Android also on the GMA Next-Gen SDK 1.2.1, with the native class names), AdMob and
  AppLovin MAX mediation adapters for banner, interstitial, rewarded and native, on both platforms.
- Open Measurement, SKAdNetwork and SKOverlay (iOS), exposure-based impressions, refresh. An ad counts as not on screen
  while the app isn't active (iOS) or its window doesn't have focus (Android): its video pauses, MRAID reports it not
  viewable, and its impression and refresh wait.
- Targeting, first-party data, SharedID, extended IDs with the native shape (`ExtendedIdProvider.providerInfo`,
  `getExtendedIds()`, `onRegister()` / `onUnregister()`), location, ORTB config, TCF 2, GPP, US Privacy, COPPA.
- Prebid Server's `prebidmobilesdk` passthrough: per-ad `ismuted`, `skipdelay`, `maxvideoduration`, close and skip
  button area and position, and the `cftbanner` / `cftprerender` creative timeouts. Also as properties:
  `creativeFactoryTimeout`, `creativeFactoryTimeoutPreRenderContent`, `customLogger`,
  `useCacheForReportingWithRenderingApi`, `maxVideoDuration`, close and skip button settings.
- `checkGoogleMobileAdsCompatibility` and `checkGoogleMobileAdsNextGenCompatibility` with Android's messages; the iOS
  `gadMobileAdsVersion` check with iOS's rules. iOS `Prebid.shared.debugLogFileEnabled` writes the log to
  `prebid-mobile-sdk.txt` (`PrebidLogFile.shared.getLogFileAsString()`).

### The native SDKs' names

- Android: the native classes, members, Java static members, `setX` setters and constructor overloads, including
  `getJsonObject()` of the ORTB objects and native assets, `ExtendedId.wrap(json)`, `BannerView.setEventHandler` and
  `PrebidNativeAd.addTitle`, `addImage`, `addData`. `Signals.Api`, `Protocols`, `PlaybackMethod`, `Placement`, `Plcmt`,
  `StartDelay` and `CreativeAttribute` wrap the OpenRTB number, as natively: `Signals.Protocols(11)` sends a value the
  SDK has no constant for.
- Swift: `import PrebidMobile` gives the native iOS SDK's names and types over the Kotlin API (`Prebid`, `Targeting`,
  a `BannerView` that is a `UIView`, `BannerParameters.adSizes: [CGSize]?`, the `PrebidNativeAd` strings as `String?`,
  `PrebidEventDelegate`, `NativeAdDelegate`, `Log`, `Utils.shared.findNative(adObject:)`, `GAMUtils`,
  `AdMobUtils`…). The Kotlin member behind a native type has two underscores (`__kmpAdSizes`, `__title`). Under
  `import PrebidMobileKMP` alone, Kotlin's nested classes have flat names (`SignalsApi`; `import PrebidMobile` keeps
  `Signals.Api`).
- Objective-C: through `@import PrebidMobile` and the adapters' modules, the native classes (`Prebid`, `Targeting`,
  `BannerAdUnit`, `NativeRequest`, `PBMBidInfo`, `PBMLog`, `GAMRewardedAdEventHandler`…), `NS_ENUM`s (`ResultCode`,
  `DataAsset`, `PrebidInitializationStatus`) and selectors (`initWithConfigId:size:`,
  `fetchDemandWithAdObject:completion:`, `initializeSDKWithServerURL:error::`). `LogUtil.DEBUG` is `LEVEL_DEBUG` in
  Objective-C, where `DEBUG` is a macro.
- Measured from compiled code: 94% of the documented Android members and 93% of the iOS members exist under the
  native name; in Objective-C, 71 of the native SDK's 72 classes and 617 of its 725 selectors
  (`scripts/api_coverage.py`, `scripts/objc_coverage.sh`).

### Beyond the native SDKs

- **Compose Multiplatform** (`prebid-mobile-kmp-compose`; Android, iosArm64, iosSimulatorArm64; Compose
  Multiplatform 1.11.1 or later): `PrebidBanner`; `rememberPrebidInterstitial` and `rememberPrebidRewarded`, whose
  `PrebidFullScreenAd` holds the ad's status, error and reward as Compose state; `rememberPrebidNativeAd` and
  `PrebidNativeAdBox`, an In-App native ad drawn with the app's own composables, its impression counted once half of
  the box has been on screen for a second. UI tests (`PrebidComposeUiTest`) run on the iOS simulator and on an Android
  emulator. A demo screen shared by both platforms is in `samples/compose-demo`.
- **Rendering API from shared Kotlin:** `BannerView`, `InterstitialRenderingAdUnit` and `RewardedAdUnit` are
  `expect` classes in `commonMain` with the members both platforms have, and `RenderingAds` creates them. Also on both
  platforms: `BannerView.adView` and `creativeSize`; on Android, `BannerView.refreshIntervalSeconds` (as
  `autoRefreshDelaySeconds`); on iOS, `show()` with no argument, which presents from the top view controller.
- **Ad event stream:** `AdEvents` (`org.prebid.mobile.events`) reports the auction (request, winning bid, no bid,
  timeout, error), the ad server's decision, the load and its failures, the impression, MRC viewability (50 % for
  1 s display, 2 s video), time in view, clicks, closes, rewards, video progress and controls, refresh and expiry, from
  shared code on both platforms. Random session, ad unit and auction ids; no device identifiers. Listeners (Kotlin,
  Java lambdas, a Swift closure in the `PrebidMobile` module) run on the main thread in order; Kotlin also gets a
  `SharedFlow`. Off under COPPA, and where GDPR applies without TCF purpose 7 consent or legitimate interest.
- **One layout and one set of buttons:** where the close, sound and countdown controls go (safe area,
  `closeButtonArea`, `closeButtonPosition`, expanded MRAID ads) is computed once in shared code, and the buttons draw
  Prebid's own images on both platforms. No button shows during a video's skip delay; a video with an end card shows
  the skip button once it can skip.
- `PrebidNativeAd.registerExposure(exposure, listener)` and `performClick()`: the tracking of `registerView` for an
  ad drawn without views of its own (Compose), with the share on screen from the app.
- Bid requests carry `app.ext.prebid.kmp.version`, so that Prebid Server and buyers can tell this SDK apart.

### Where the native SDKs disagree

Where Prebid's two SDKs behave differently, KMP has one behavior on both platforms. The main choices (the website's
*Platform differences* page has all of them):

- The end of an interstitial video without an end card shows the close button, as on Android, instead of closing the
  ad as iOS does. `isAutoCloseOnCompletionEnabled = true` gives the iOS behavior; mediation interstitials follow the
  same default.
- The native win notice is sent as on iOS: `nurl` and `ext.prebid.events.win` when `PrebidNativeAd.create` reads the
  ad, once the ad server picked Prebid; the impression also sends `burl`.
- As on iOS: a VAST `close` URL is requested with `closeLinear`; a video's OM session reports the full-screen player
  state when it starts and the impression after the media start, and goes on over the end card.
- Bids without the winning `hb_pb` / `hb_bidder` keys give `SUCCESS` with the bids' keywords; no bids at all give
  `NO_BIDS` (iOS's behavior).
- `fetchDemand(adObject)` of every ad unit puts a native bid's local cache id into a `Bundle` (under
  `NativeAdUnit.BUNDLE_KEY_CACHE_ID`) or a MAX native loader, as Android's `Util.saveCacheId` does.
- An interstitial's creative is laid out again after a rotation, scaled down to fit the new screen.
- `imp.clickbrowser` is 0 on Android and 1 on iOS, and `imp.secure` 1 for iOS video, as natively.

### Checked against the native SDKs

- Bid requests: 13 scenarios recorded from prebid-mobile-android and prebid-mobile-ios
  (`scripts/update_golden_requests.sh`, `scripts/update_golden_requests_ios.sh`), compared field by field with
  Android's on the JVM and with iOS's on iOS (`GoldenRequestTest`).
- Results and tracking: the twenty-four responses of `benchmarks/golden/responses.json`, played through each SDK.
  `GoldenResponseTest` compares KMP's `BidInfo`, rendering events and the requests made after the auction (win,
  impression, `nurl`, `burl`, Prebid Cache, click trackers, VAST tracking) with Android's on the JVM and with iOS's on
  iOS, and on iOS the Open Measurement SDK calls.
- Prebid's own demo apps, migrated with the plugin and built in CI (`scripts/prebid_demos.sh`, patches in
  `tests/prebid-demos`): PrebidDemoKotlin and PrebidNextGenDemo, run on an emulator; PrebidDemoSwift, run on the
  simulator; PrebidDemoObjectiveC, compiled.
- Prebid's internal test apps (187 cases on Android, 218 on iOS), migrated the same way, with Prebid's UI tests:
  `tests/prebid-demos/README.md` lists the tests repaired, left out and still failing.
- `scripts/test_mraid_js.js` runs the shared `mraid.js` under Node; `scripts/test_swift_compat.sh` runs the
  `PrebidMobile` module's Swift and Objective-C names on the simulator.

### Migration

- `prebid-kmp-migration`, a Claude Code plugin: a skill and a scanner that list, file by file, the dependencies,
  imports and names an app changes to move from the native SDKs, with what to write instead. It also reports what the
  app must meet: `minSdk` 23 (24 with the GAM, Next-Gen or AdMob module), iOS 15, Google Mobile Ads or AppLovin pods
  that would link twice next to the KMP adapters, and a native version older or newer than the matched one. It
  rewrites Swift package references, their version requirements and `Package.resolved` pins, and handles a local
  checkout (`XCLocalSwiftPackageReference`) before the first release.

### Not in 1.0.0

See the website's [Feature parity](website/docs/parity.mdx) page: helpers the native SDKs make public for their own
use (`Util`, `ImageHelper`, `VisibilityMonitor`…), iOS `readsCachedLocationOnStart` and `Host`'s non-tracking URL.
A plugin renderer written against the native SDK's internal classes is rewritten to KMP's plugin types.
