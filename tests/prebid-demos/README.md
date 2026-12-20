# Prebid's demo apps, migrated

`android.patch`, `nextgen.patch`, `internal.patch`, `ios.patch`, `objc.patch` and `ios-internal.patch` move Prebid's own
demo apps from the native SDKs to Prebid Mobile KMP: PrebidDemoKotlin, PrebidNextGenDemo (GAM through the GMA Next-Gen
SDK) and PrebidInternalTestApp (Prebid's own test app: 187 cases over every API, ad server and creative kind) from
[prebid-mobile-android](https://github.com/prebid/prebid-mobile-android), and the Swift package project of PrebidDemo, its
Objective-C app PrebidDemoObjectiveC and InternalTestApp (218 cases, with its unit and UI test targets) from
[prebid-mobile-ios](https://github.com/prebid/prebid-mobile-ios), at the release
`PREBID_MOBILE_VERSION` in `gradle.properties` names. The demos are Prebid.org's, under the Apache License 2.0; the
patches keep their license headers.

`scripts/prebid_demos.sh android`, `nextgen`, `internal`, `ios`, `objc` and `ios-internal` check out the demo, apply the patch, scan the result
with the migration plugin and build it against this checkout, as CI does. The Objective-C app's target is only in the
CocoaPods project, so `objc` compiles each of its `.m` files against the Swift package's modules instead of building
an app (after `ios`, which resolves Google IMA). API coverage compares names; building real app
code also catches a wrong type, a missing optional or a missing overload.

## What the patches change

The rows of the plugin's scan, applied as its skill says, plus what the compiler then asked for:

- Android: the dependencies, `mavenLocal()` until the first release is on Maven Central, the imports and setters the
  scan lists, and `NativeAdProvider.getNativeAd(extras)` → `PrebidMediation.nativeAd(cacheId)`. Before the patch, the
  script makes the demo an app of its own, on the release's native artifacts instead of Prebid's Gradle modules.
- Android Next-Gen: the same kinds of rows (dependencies, `mavenLocal()`, setters, the renamed native-ad enums with
  `import org.prebid.mobile.NativeParameters`, the `Reward` import); the Next-Gen event handlers keep their names.
- Android internal test app: the same kinds of rows, plus Kotlin getters to properties, `!!` where KMP takes a
  non-null argument, `NativeData.Type.getFromTypeNumber(data.type)`, the plugin renderer sample rewritten to the KMP
  plugin API, and the native SDK's internal helpers the app reached into replaced by public API:
  `BidResponseCache.popBidResponse` → `PrebidMediation.takeBid`, `AppInfoManager.setAppName` → `globalOrtbConfig`,
  `Views.removeFromParent`, `Ext` → a `Map`, and the advertising id in the MRAID 3 UI test read with
  `AdvertisingIdClient`. `AppTheme.AdAttribution` loses its parent, a style of the native SDK's resources. Some changes
  are not migration, but repairs of the app and of its UI tests: see "UI tests of the internal test apps".
- iOS: the package reference, pointed at this checkout (an `XCLocalSwiftPackageReference` four folders up); the plugin
  renderer sample rewritten to the KMP plugin API (`PluginBid`, `BannerViewListener`, `PluginInterstitialController`);
  the app's own image download for the native SDK's `ImageHelper`; the demo's logger for `Log.error`; `PrebidLogFile`
  and `debugLogFileEnabled` in the test helpers.
- Objective-C: the plugin renderer sample rewritten to the KMP plugin API, as in Swift, and `reward.count`, an `int32_t`
  in KMP. The rest compiles unchanged: the `PrebidMobile` module gives Objective-C the native class names, `NS_ENUM`s
  and selectors.

- iOS internal test app: the project's PrebidMobile frameworks and its remote GMA and AppLovin packages replaced by this
  checkout's package (whose local mode vends both); the plugin renderer sample rewritten as in PrebidDemo; Google's
  `AdSize` written `GoogleMobileAds.AdSize` in files that import GMA, since KMP declares one too; `Signals.Api(1)` for
  integer literals; `AdSize.cgSize` where the GAM test compares `GAMBannerEventHandler.adSizes` to `CGSize`s; and the
  check of the response's `ext.prebid.passthrough`, which KMP applies itself without exposing, left out.
  Two UI test changes are for iOS 26, not the SDK: the click-through browser's close button, "Done" before, is now
  "Close" (`safariCloseButton`), and the search field keeps its last text, so a retried iteration clears it first.
  Two are for documented differences (see Platform differences on the site): the video interstitial's click-through is
  a tap on the video, as KMP has no Learn More button; and the interstitial examples whose tests wait for the ad to
  close at the end of its video set `isAutoCloseOnCompletionEnabled`, which iOS 3.5.0 turns on by default.

Not migrated: the CocoaPods project of PrebidDemo (`PrebidDemo.xcodeproj`), which holds its test targets.

## UI tests of the internal test apps

The internal test apps carry Prebid's own UI tests (UI Automator on Android, XCUITest on iOS), run against KMP on an
emulator or simulator. Several of them also fail in Prebid's own app on the native SDK 3.5.0: they were written for
creatives, example names or OS versions of the past. The patches repair those, and the repaired tests were run on the
native app too.

Android:

- The home page's search field is found as an `EditText` or, on Android 16, an `AutoCompleteTextView`.
- The "Banner 320x50 Layout" example crashed with a `ClassCastException`: only its `BannerView` comes from a layout now
  (`testPpmBannerLayout`).
- Creatives Prebid's server has changed since: `testPpmInterstitial320x480`,
  `testPpmInterstitialWithBannersCloseAfterUpdate`, `testVastWithMraidEndCard` and
  `testOutstreamVideoAdWithEndCardEvents` look for the ones it sends now.
- `testResizeWithErrors…` look for "bad timing" and "bad values" without the footnote numbers, which Chromium now
  exposes apart. `testMraid3Properties` finds the audio's play button by its description.
- `testMraid3ResizeNegative` scrolls through the results, which are longer than the screen, and leaves out the 13th
  check: a width over the maximum with `allowOffscreen`, which Android accepts.
- `testPpmVideoInterstitial320x480`, `testPpmOffsetVideo` and `testPpmRewardedVideo` wait for the close button and close
  the ad before they read its events.
- The GAM video interstitial and rewarded tests close the ad with Prebid's or GAM's close button when there is one: they
  tapped the top right corner, where no button is. `testGamVideoInterstitial320x480Random` didn't close it at all.
- The GAM interstitial tests look for the creative Prebid's server sends now.
- `testPpmBannerWithIncorrectDataVast` expects the ad to load: the bid is HTML with the VAST inside.
- `testResizeCreateCalendarEvent` expects no `onAdClicked`: MRAID `createCalendarEvent` isn't a click on Android.
- Ignored, with the reason: `testViewabilityCompliance` (the creative's script is gone from its server) and the eight
  `…NativeStyles…` tests, In-App and GAM (the app has no such example).

iOS:

- The SKAdNetwork and custom renderer tests use the examples' present names. The 320x50 SKAdNetwork banner is gone from
  the app: its test opens the 300x250 one.
- `PrebidMRAIDFullScreenUITest` reads the two timers from one snapshot: the creative rewrites one every 10 ms.
- `PrebidVideoInterstitialUITest.testTapEndCardThenClose` closes the ad with its own button once the end card's
  click-through closes.

What still fails:

- On KMP and the native SDK alike: on Android, `testGamVideoRewardedEndCard320x480NoBids` and `…Random`, as the server of
  GAM's own ad for them refuses the connection to its video; on iOS, `testGAMInterstitial_Video_noBids_gamAd` in two
  classes, whose example never loads an ad. The other GAM tests can fail now and then, when Google has no ad for its
  test ad unit (`Ad failed to load : 3`).
- Only on the native Android SDK: `testMraid3ResizeNegative` and `testResizeWithErrorsOffscreenTrue`, as it resizes an ad
  whose close area is off screen (see Platform differences on the site), `testResizeCreateCalendarEvent`, whose
  event it refuses with `create_calendar_event_error`, and GAM's `testMraidExpand`, as the ad stays expanded when the
  test taps the creative's own close control.

## When a patch no longer applies

After a new native release, or a change to the demos: `scripts/prebid_demos.sh <platform> native` puts the app, as it is
on the native SDK, in `build/prebid-demos/<platform>`. Copy it, migrate the copy with the plugin, build it, then write
the patch from the two folders, leaving out build output and `Package.resolved`:

```bash
git diff --no-index --src-prefix=a/ --dst-prefix=b/ before/ after/ > tests/prebid-demos/ios.patch
```

and strip the folder names from the paths so they start at the demo's root, as in the patches here.
