# Prebid Mobile KMP

One Kotlin Multiplatform codebase for the Prebid Mobile SDK on Android and iOS, replacing the separate
[prebid-mobile-android](https://github.com/prebid/prebid-mobile-android) and
[prebid-mobile-ios](https://github.com/prebid/prebid-mobile-ios) implementations.

> **Independent project.** Prebid Mobile KMP is not affiliated with, sponsored by or endorsed by Prebid.org, Inc.
> It is derived from Prebid's Apache 2.0 SDKs and compatible with them; "Prebid" is a trademark of Prebid.org, Inc.
> Report problems here, not to Prebid. [NOTICE](NOTICE) has the attributions.

**Status: 1.0.0, matching Prebid Mobile 3.5.0, not yet published.**

- **Every integration of the native SDKs:** the Original API for GAM or any ad server, the Rendering API (HTML with
  MRAID 3.0, VAST video, rewarded ads), GAM event handlers, AdMob and AppLovin MAX mediation, native ads, Open
  Measurement, SKAdNetwork.
- **The native SDKs' names:** Android code keeps its packages and classes. Swift and Objective-C keep
  `import PrebidMobile` and the native classes, so most code compiles unchanged.
- **Written once:** the auction, the rendering rules, VAST, MRAID and tracking are shared Kotlin, tested on both
  platforms.
- **Beyond the native SDKs:** Compose Multiplatform composables and one ad event stream for the app's analytics.

**Documentation: [thanhhaidev.github.io/prebid-mobile-kmp](https://thanhhaidev.github.io/prebid-mobile-kmp/)**
(source in [`website/`](website/README.md)).

## Install

Android, in the module's `build.gradle.kts`:

```kotlin title="build.gradle.kts"
dependencies {
    implementation("io.github.thanhhaidev:prebid-mobile-kmp:1.0.0")
}
```

iOS, with Swift Package Manager: add `https://github.com/thanhhaidev/prebid-mobile-kmp` at 1.0.0 and the
`PrebidMobile` product. The adapters are modules and products of their own:
[Installation](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/installation).

## Show a banner

Android:

```kotlin
import org.prebid.mobile.AdSize
import org.prebid.mobile.PrebidMobile
import org.prebid.mobile.api.rendering.BannerView

// Once, when the app starts (Application.onCreate):
PrebidMobile.prebidServerAccountId = "0689a263-318d-448b-a3d4-b02e8a709d9d"
PrebidMobile.prebidServerHost = "https://prebid-server-test-j.prebid.org/openrtb2/auction"
PrebidMobile.initializeSdk(context) { status -> Log.d("Prebid", "init: $status") }

// In a screen:
val banner = BannerView(activity, "prebid-demo-banner-320-50", AdSize(320, 50))
container.addView(banner)
banner.loadAd()
// onDestroy: banner.destroy()
```

iOS:

```swift
import PrebidMobile

// Once, when the app starts:
Prebid.shared.prebidServerAccountId = "0689a263-318d-448b-a3d4-b02e8a709d9d"
try Prebid.initializeSDK(serverURL: "https://prebid-server-test-j.prebid.org/openrtb2/auction") { status, error in }

// In a view controller:
let banner = BannerView(frame: CGRect(x: 0, y: 0, width: 320, height: 50),
                        configID: "prebid-demo-banner-320-50",
                        adSize: CGSize(width: 320, height: 50))
parent.addSubview(banner)
banner.loadAd()
```

The server and account are Prebid's public test setup. The documentation has the same steps in Java and
Objective-C, with the listener and delegate:
[Getting started](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/).

## Documentation

| | |
| --- | --- |
| [How Prebid works](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/concepts) | Prebid Server, config ids, `hb_*` keywords, the Original and Rendering APIs |
| [Migrating from the native SDKs](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/migration) | What changes, and a Claude Code plugin that does the move |
| [Original API](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/original-api), [Banner](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/banner), [Interstitial & rewarded](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/fullscreen), [Native](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/native) | The ad formats |
| [Google Ad Manager](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/gam), [AdMob & AppLovin MAX](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/mediation) | Ad servers and mediation |
| [Feature parity](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/parity), [Platform differences](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/platform-differences) | What 1.0.0 ports, and where it behaves differently from the native SDKs |
| [Build & test](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/contributing) | The project layout, tests, CI and releases |

## Build and test

Requirements: JDK 17, the Android SDK, Xcode 16 or later.

```bash
./gradlew :prebid-mobile-kmp:testDebugUnitTest :prebid-mobile-kmp:iosSimulatorArm64Test
```

```bash
./gradlew :samples:android-demo:installDebug
```

[Build & test](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/contributing) has the other builds, the iOS demo
apps, the mock Prebid Server and the release steps. [CHANGELOG.md](CHANGELOG.md) has the release notes.

## License

Apache 2.0, like the Prebid Mobile SDKs it is derived from. See [LICENSE](LICENSE) and [NOTICE](NOTICE): the
Prebid Mobile SDKs are Copyright Prebid.org, Inc., and the Open Measurement SDK in `third_party/omsdk` comes under the
IAB Tech Lab's terms, not this license.
