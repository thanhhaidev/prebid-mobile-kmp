<!-- Generated from website/docs/platform-differences.mdx by scripts/build_migration_plugin_data.py. -->

# Differences from the native SDKs

Android and iOS behave the same way in this SDK, because the logic is shared. Where Prebid's two native SDKs disagreed, the port picked one behavior; where a native feature isn't ported, it says so. Everything is listed here; a dash means the native behavior isn't compared.

## Behavior

| Topic | Prebid Mobile KMP | Native SDKs |
| --- | --- | --- |
| SDK named in the bid request | `displaymanager` and `app.ext.prebid.source` `prebid-mobile`, with the Prebid Mobile version; also `app.ext.prebid.kmp.version`, the KMP version | `prebid-mobile` and the version, without `kmp` |
| Response with bids but no winning `hb_pb` / `hb_bidder` | `SUCCESS` with the bids' keywords | Same |
| Response with no bids | `NO_BIDS` on both | iOS: `NO_BIDS`; Android: `SUCCESS` |
| Prebid Server error whose body isn't JSON | `PREBID_SERVER_ERROR` (`prebidServerError`) | Android: as KMP; iOS: `prebidInternalSDKError` |
| Native win notice | `nurl` and `ext.prebid.events.win` when `PrebidNativeAd.create` reads the ad from the cache, so only once the ad server picked Prebid | iOS: as KMP; Android: `nurl` when `fetchDemand` ends, win event only through mediation |
| Native impression | `burl`, `ext.prebid.events.imp` and the impression trackers; `onAdImpression` once | iOS: as KMP; Android: no `burl`, and `onAdImpression` once per tracker URL |
| VAST `complete` | Sent once | iOS: as KMP; Android: sent twice |
| Click on an interstitial video | A tap on the video: VAST `click`, `onAdClicked`, and the video pauses while the click-through browser is open | Android: as KMP; iOS: only its Learn More button opens the click-through |
| VAST `close` and `closeLinear` | Both, a URL listed under both once, when a video interstitial closes, also when it closes itself at the end | iOS: as KMP; Android: `close` only when an end card closes |
| Click-through of a rendered ad | A web page opens in the in-app browser (Android: the SDK's web view screen; iOS: `SFSafariViewController`), any other link outside the app; a banner reports `onAdClosed` when the browser closes, by its button or Back | Android: as KMP, but Back closes its browser without `onAdClosed`; iOS: as KMP for web pages, other links aren't opened |
| The ad server's own ad in a `BannerView` (GAM won) | `onAdLoaded`, then on Android `onAdDisplayed`; no Prebid tracking | As KMP on each platform: iOS reports only Prebid's ad as displayed |
| MRAID `expand` and `resize` on a banner | `onAdClicked` when it expands, `onAdClosed` when it collapses; on iOS also when it resizes and comes back, as the native iOS SDK, which shows a resized ad in a modal | iOS: as KMP; Android: `resize` reports neither |
| Video end card (VAST companion) | Shown when the video ends, with its `creativeView` tracking; a tap sends its click tracking and `onAdClicked`.<br />The win, `burl` and impression notices went out once, with the video.<br />The video's OM session goes on over it | iOS: sends the win, `burl` and impression notices again for the end card, and reports it to OM again.<br />Android: sends the impression notice again, VAST `close` when the end card appears, and no `creativeView` |
| Open Measurement, video | `start`, `loaded` (VAST properties), full-screen player state, media start, then the impression | iOS: as KMP; Android: not compared, its OM calls can't be recorded |
| Keywords of a previous request on a `MutableMap` ad object | Only Prebid's keys are removed | Android clears the whole map |
| Android advertising id (`device.ifa`) | Sent when the app has `play-services-ads-identifier`, alone or through the Google Mobile Ads SDK ([Installation](./installation#android)) | The SDK brings that library |
| Android `initializeSdk` | The listener is called after the server status check; the user agent and the advertising id are read in the background, and the user agent is saved for the next launch | The listener waits for them too |
| iOS `device.ua` | Built from the OS version | Read from a `WKWebView` |
| `device.geo` | `lat`, `lon`, `type`, and `country` (alpha-2, or alpha-3 with `geoCountryFormat`) from the SIM, the network or the locale on Android, the locale on iOS | Android also asks the geocoder; iOS sends no country |
| Interstitial impression tracker | Watches whatever screen the app shows next, and still fires only for the winning `hb_cache_id` | iOS matches GAM's private view controller class names |
| `PrebidNativeAd.unregisterView()` | Also removes the tap handling it added | Keeps it |
| OM partner name | `Prebid` on both | Android `Prebid`, iOS `Prebidorg` |
| OM JS | 1.4.1 on both | Android ships 1.3.5 |
| Video | Reported non-skippable and standalone; platform player (`MediaPlayer`, `AVPlayer`) | Android uses ExoPlayer |
| Banner video | Plays muted while half of it is on screen, pauses otherwise; on iOS, **Watch Again** in the middle at the end of a video without an end card | iOS: as KMP; Android: no Watch Again |
| End of an interstitial video | The close button shows, on both platforms; `isAutoCloseOnCompletionEnabled = true` closes the ad, `false` shows Watch Again | Android: as KMP; iOS: closes the ad by default |
| SDK buttons | Prebid's images on both platforms (iOS's set: the close image is also Android's); no button during the skip delay; the speaker shows the current sound, crossed out when muted | Android: ⏭ and the speaker are Material icons, and the speaker shows what a tap does |
| Video countdown ring | On for rewarded ads on iOS; `isVideoProgressIndicatorVisible` turns it on or off on both | iOS only |
| Rewarded HTML timers | Count only while the ad is on screen | — |
| Interstitial layout | Creative at its own size, centered, scaled down to fit, again after a rotation; close button in the safe area | — |
| StoreKit page that fails to load | Closed, so it doesn't cover the ad | Stays open, empty |
| Mediation banner off screen | Doesn't refresh | Android MAX utils logged and refreshed |
| Ad server failures in adapters | `ResultCode.THIRD_PARTY` | — |
| GMA Next-Gen rewarded ad, reward earned | `onUserEarnedReward`, then `onAdClosed` once when the ad closes, as with GAM | Android reports the ad closed when the reward is earned, and again when it closes |
| A second fetch on a full-screen or native mediation ad unit while one runs | iOS: ends at once with `PREVIOUS_FETCH_NOT_COMPLETED` (`prebidSDKMisusePreviousFetchNotCompletedYet`), the running fetch goes on; Android: the new fetch replaces the running one | iOS: as KMP; Android: the running request answers the new listener |
| `shouldDisableStatusCheck` | iOS: `SERVER_STATUS_SKIPPED` (`serverStatusSkipped`); Android: `SUCCEEDED` | The same |
| Swift mediation `fetchDemand(completion:)` | The auction's own `ResultCode` | The same |

## API shape

| Topic | Prebid Mobile KMP | Native SDKs |
| --- | --- | --- |
| Adapter interfaces | One set on both platforms, Android's: `BannerEventHandler`, `PrebidMediationDelegate` with `setResponseToLocalExtras(responseId, keywords)` | iOS: `setUpAdObject(with:)`, `cleanUpAdObject()`, `getAdView()` |
| Mediation response id | Made by the SDK; when 20 bids wait for their adapter, the oldest is dropped | Prebid Server's |
| Plugin renderers | Get a `PluginBid` (markup, price, size, whole bid JSON); `PluginEventListener` on both | Get a `BidResponse` |
| `AdViewUtils.findPrebidCreativeSize` | Reads `hb_size`; the app resizes the GAM view | Android also fixes the web view's zoom |
| MRAID 3 `MRAID_ENV` | `sdk` and `sdkVersion` as each native SDK; `coppa` on both platforms; `ifa` only when consent lets the bid request send it | iOS: with `coppa`; Android: without |
| MRAID `supports` | True where the feature works:<br />`calendar` with a calendar app (Android) or from iOS 17.<br />`storePicture` from Android 10 (before, with the storage permission), or when the iOS app declares `NSPhotoLibraryAddUsageDescription` | Android: both always true.<br />iOS: both false |
| MRAID `setOrientationProperties` | On an expanded ad or an interstitial, `forceOrientation` turns the screen and holds it; `allowOrientationChange: false` holds it as it is. The app gets its orientation back when the ad closes.<br />Android: not turned when that would recreate the activity under an expanded ad.<br />iOS: within the app's orientations | Android: turns the activity even when that loses the ad; holds a landscape screen as "user".<br />iOS: asks for `forceOrientation` in a way iOS 16 and later ignore; never holds it; ignores `allowOrientationChange` |
| MRAID `createCalendarEvent` and `storePicture` | Calendar: the calendar app's or the system's screen to add the event; `UNTIL` as an RFC 5545 time.<br />Picture: "Save image?", then the Pictures folder or the photo library.<br />A refusal is an MRAID `error` event | Android: as KMP, but a refusal sends no error, a picture needs the storage permission (never granted from Android 13), and `UNTIL` is in milliseconds.<br />iOS: both refused with an `error` event |
| MRAID `resize` with `allowOffscreen` that puts the close area off screen | Refused with an `error` event, as MRAID requires: the ad can always be closed | iOS: as KMP; Android: resizes, and moves its close button back on screen |
| MRAID `playVideo(url)` | The platform's full-screen player over the ad: Android's `VideoView` with a close button, iOS's `AVPlayerViewController` in a screen with the SDK's close button, as the native iOS player. `onAdClicked` when it opens and, on iOS, `onAdClosed` when it closes; the ad's state doesn't change | iOS: downloads the whole video first; when the player closes, the ad's state becomes `hidden` unless it was expanded.<br />Android: expands the ad, then plays the video in a screen only Back closes |
| MRAID two-part `expand(url)` | Loads the URL in the second web view | Android first follows its redirects and plays a video URL with `playVideo` instead |
| MRAID 3 `getLocation()` without a location | -1 and an `error` event | iOS: the string "-1" and an `error` event; Android: -1 |
| MRAID 3 `exposureChange` | Exposure as a percentage, the visible rectangle and each covering view, in dp / points from the ad's top left | Android: visible rectangle of size 0 |
| MRAID 3 `audioVolumeChange` | The media volume from the start, on both platforms | iOS: as KMP; Android: null until the volume changes, and when the ad leaves the screen |
| `imp.secure` | 1, except for video on Android | iOS: always 1; Android: not for video |
| Full-screen video `plcmt` | 3 (interstitial) in both APIs | iOS: both APIs; Android: rendering API only |
| Native request `plcmtcnt`, `aurlsupport`, `durlsupport` | Sent as set | iOS: sent, with defaults when not set; Android: left out |
| Native request `ver` | In `imp.native` and in the native request | iOS: in `imp.native` only |
| Stored bid responses | In `ext.prebid` and in each `imp.ext.prebid`, where Prebid Server reads them | Android: both; iOS: `ext.prebid` only |
| Original API `RewardedVideoAdUnit` | Rewarded (`rwdd`, `is_rewarded_inventory`), banner or video | Android: as KMP; iOS: an interstitial video, not marked rewarded |
| `PrebidAdUnit` banner sizes | The banner's own | iOS also adds the video size |
| Rendering full-screen requests | Linear video; no `includeformat` | Android: as KMP; iOS: no `linearity`, `includeformat` |
| Swift types | `import PrebidMobile`: the iOS SDK's names over Kotlin types; `import PrebidMobileKMP`: Kotlin shapes (`PrebidMobile.shared`, `KotlinBoolean`, `companion`, as in `Signals.Api.companion.VPAID_1`) | Swift-native |

## Not played, as in the native SDKs

- VPAID and other non-video media files: neither native SDK plays them either (Android's `supports('vpaid')` is
  false), and KMP picks a video media file the platform's player plays, as they do.
