<!-- Generated from website/docs/installation.mdx by scripts/build_migration_plugin_data.py. -->

# Installation

Every app adds **the SDK**: `prebid-mobile-kmp` on Android, the `PrebidMobile` product on iOS. If Prebid's ads go
through an ad server or a mediation SDK, add **its adapter** as well. Find your setup below, add what its row says, and
skip the parts of this page that aren't about your platform.

:::note[Not published yet]

1.0.0 isn't on Maven Central or tagged yet (see the [roadmap](/docs/roadmap#before-the-first-release)). Until it is,
[build from source](#build-from-source) first. The steps on this page then work the same way, against `mavenLocal()`
on Android and the checkout as a local package on iOS.

:::

## Pick your setup

| Your setup | Android: Gradle artifact | iOS: Swift package products | Then read |
| --- | --- | --- | --- |
| **Prebid only**: no ad server, the SDK renders the ads | `prebid-mobile-kmp` | `PrebidMobile` | [Banner](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/banner), [Interstitial & rewarded](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/fullscreen) |
| **Google Ad Manager**, keeping your own GAM ad objects | `prebid-mobile-kmp` | `PrebidMobile` | [Original API](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/original-api) |
| **Google Ad Manager**, the SDK renders Prebid's winning ads | `prebid-mobile-kmp-gam-event-handlers`, or `prebid-mobile-kmp-next-gen-event-handlers` on the GMA Next-Gen SDK | `PrebidMobile` + `PrebidMobileGAMEventHandlers` | [Google Ad Manager](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/gam) |
| **AdMob** mediation | `prebid-mobile-kmp-admob-adapters` | `PrebidMobile` + `PrebidMobileAdMobAdapters` | [AdMob](./mediation#admob-banner) |
| **AppLovin MAX** mediation | `prebid-mobile-kmp-max-adapters` | `PrebidMobile` + `PrebidMobileMAXAdapters` | [AppLovin MAX](./mediation#applovin-max-banner) |
| **Shared Kotlin code** (Kotlin Multiplatform) | `prebid-mobile-kmp` in `commonMain` | (through your Kotlin framework) | [Shared Kotlin](#kotlin-multiplatform-and-compose-multiplatform) |
| **Compose Multiplatform** | `prebid-mobile-kmp-compose` in `commonMain` | (through your Kotlin framework) | [Compose Multiplatform](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/compose) |

Good to know:

- **An adapter brings the SDK with it.** Writing `prebid-mobile-kmp` next to it as well does no harm.
- **You can combine setups**, such as GAM and AdMob: add both adapters.
- Not sure which setup you are? [Choosing an integration](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/integrations) compares them.

## Requirements

| | |
| --- | --- |
| Android | minSdk 23. minSdk 24 with `prebid-mobile-kmp-gam-event-handlers`, `prebid-mobile-kmp-next-gen-event-handlers` or `prebid-mobile-kmp-admob-adapters`, because Google's ad SDKs need it |
| iOS | iOS 15+ through the Swift package (the XCFramework on its own supports iOS 14+) |
| Building from source | JDK 17, Android SDK (compileSdk 36), Xcode 16+ |
| What the SDK pulls in | Only `kotlinx-coroutines-core` and `kotlinx-serialization-json`. No Ktor or other HTTP library, so it won't clash with your app's versions |

## Android

**1. Add the SDK (every app)**

```kotlin title="app/build.gradle.kts"
dependencies {
    implementation("io.github.thanhhaidev:prebid-mobile-kmp:1.0.0")
}
```

The artifacts are on Maven Central, which new Android projects already list among their repositories. The IAB Open
Measurement SDK is inside this AAR, so there is no separate OM artifact to add.

**Advertising id.** The native SDK brings Google's advertising id library; this one leaves it to the app. Without it, bid
requests carry no `device.ifa`. The Google Mobile Ads SDK already includes it; otherwise add:

```kotlin title="app/build.gradle.kts"
dependencies {
    implementation("com.google.android.gms:play-services-ads-identifier:18.0.1")
}
```

**2. Add your ad server's adapter (if you have one)**

Add the line for your setup, or several lines to combine setups:

```kotlin title="app/build.gradle.kts"
dependencies {
    // Google Ad Manager, with the Google Mobile Ads SDK (play-services-ads)
    implementation("io.github.thanhhaidev:prebid-mobile-kmp-gam-event-handlers:1.0.0")

    // Google Ad Manager, with the GMA Next-Gen SDK (ads-mobile-sdk): use this one instead of the line above
    implementation("io.github.thanhhaidev:prebid-mobile-kmp-next-gen-event-handlers:1.0.0")

    // AdMob mediation
    implementation("io.github.thanhhaidev:prebid-mobile-kmp-admob-adapters:1.0.0")

    // AppLovin MAX mediation
    implementation("io.github.thanhhaidev:prebid-mobile-kmp-max-adapters:1.0.0")
}
```

Keep your app's own dependency on Google's or AppLovin's SDK: your code uses their classes directly, and the adapter
doesn't add them to your app's compile classpath.

The Kotlin packages are the native SDK's (`org.prebid.mobile...`), so your `import` lines stay as they are.

## iOS

**1. Remove the native Prebid packages (if you had them)**

This package replaces both `prebid-mobile-ios-sdk` and `prebid-mobile-ios-adapters`. Remove them from the project first,
or both copies of Prebid end up in the app.

**2. Add the package**

In Xcode: *File > Add Package Dependencies*, enter `https://github.com/thanhhaidev/prebid-mobile-kmp`, and pick
version 1.0.0 or later.

**3. Pick the products for your setup**

| Product | Add it when | Contains |
| --- | --- | --- |
| `PrebidMobile` | Always | The SDK under the native iOS SDK's names (`Prebid`, `Targeting`, `BannerView: UIView`...), and everything in `PrebidMobileKMP` |
| `PrebidMobileGAMEventHandlers` | GAM, with the SDK rendering Prebid's ads | `GAMBannerEventHandler`, `GAMInterstitialEventHandler`, `GAMRewardedEventHandler` |
| `PrebidMobileAdMobAdapters` | AdMob mediation | `PrebidAdMobBannerAdapter`, `…InterstitialAdapter`, `…RewardedAdapter` and their utils |
| `PrebidMobileMAXAdapters` | AppLovin MAX mediation | `PrebidMAXMediationAdapter` and its utils |
| `PrebidMobileKMP` | Rarely: only to use the SDK under its Kotlin names, without `PrebidMobile` | The SDK with its Kotlin names, and `OMSDK_Prebidorg` |

The adapters bring Google Mobile Ads or AppLovin from those vendors' own Swift packages.

That's all. Xcode embeds the OM SDK and links the adapter classes by itself: there is no *Embed & Sign* step and no
`-ObjC` flag to add.

### Import in Swift

```swift
@preconcurrency import PrebidMobile
```

`PrebidMobile` gives the native iOS SDK's names, so code written for prebid-mobile-ios mostly compiles unchanged
([Migrating from the native SDKs](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/migration) lists what differs):

```swift
try Prebid.initializeSDK(serverURL: "https://prebid-server-test-j.prebid.org/openrtb2/auction") { status, error in }
Targeting.shared.subjectToGDPR = true
let banner = BannerView(frame: CGRect(x: 0, y: 0, width: 320, height: 50),
                        configID: "prebid-demo-banner-320-50",
                        adSize: CGSize(width: 320, height: 50))
```

The adapter products keep the native SDK's module names too (`PrebidMobileGAMEventHandlers`...), so their `import`
lines stay as they are. Objective-C keeps `@import PrebidMobile;` and gets the native classes, enums and selectors
([Objective-C](/docs/migration#objective-c)).

<details>
<summary>Kotlin names in Swift, and name clashes with Google Mobile Ads</summary>

`PrebidMobile` also re-exports `PrebidMobileKMP`, so every Kotlin name stays available: objects through `shared`
(`PrebidMobile.shared`, `TargetingParams.shared`), companion members through `companion`, nullable numbers through
`KotlinInt` / `KotlinBoolean`. The examples on this site use the native names; the Kotlin ones are there for code shared with Android.

Where the iOS type differs from the Kotlin one, `PrebidMobile` gives the native type and `PrebidMobileKMP` alone shows
the Kotlin member with two underscores: `BannerParameters.adSizes` is `[CGSize]?` with `PrebidMobile` and
`__kmpAdSizes` (`Set<AdSize>`) without it. The same goes for `VideoParameters.adSize` (`__adSize`), its durations,
bitrates and `linearity` (`SingleContainerInt` with `PrebidMobile`, `__kmpMinDuration`… without), and the
`PrebidNativeAd` strings (`title`, `callToAction`, `sponsoredBy`, `iconUrl`, `imageUrl`: `String?`, nil when the ad
has none; `__title`… without). `Prebid.shared.eventDelegate` takes iOS's `PrebidEventDelegate`; the Kotlin one is
`__kmpEventDelegate`.

Some names clash with Google Mobile Ads 13 (`BannerView`, `AdSize`, `AdFormat`, `NativeAd`, `InitializationStatus`), as
they do with the native SDK. In files that import both, qualify them the same way: `PrebidMobile.BannerView`,
`PrebidMobile.AdSize` (or `GoogleMobileAds.…`).

</details>

## Kotlin Multiplatform and Compose Multiplatform

To show ads from shared Kotlin code, add the SDK to `commonMain`. For Compose Multiplatform, add
`prebid-mobile-kmp-compose` instead, which brings the SDK with it:

```kotlin title="shared/build.gradle.kts"
kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation("io.github.thanhhaidev:prebid-mobile-kmp:1.0.0")
            // or, for Compose Multiplatform:
            // implementation("io.github.thanhhaidev:prebid-mobile-kmp-compose:1.0.0")
        }
        androidMain.dependencies {
            // Android adapters, if your setup has one (see Pick your setup)
            implementation("io.github.thanhhaidev:prebid-mobile-kmp-gam-event-handlers:1.0.0")
        }
    }
}
```

- **iOS targets**: the SDK has `iosArm64`, `iosSimulatorArm64` and `iosX64`. The Compose module has no `iosX64`,
  because Compose Multiplatform doesn't build it.
- **The adapters are Android modules**: they go in `androidMain`, not `commonMain`.
- **The iOS app embeds the OM SDK**: your Kotlin framework contains the SDK, but not the OM SDK, which is a dynamic
  framework. Link and embed `OMSDK_Prebidorg.framework` (*Embed & Sign*), from
  `third_party/omsdk/ios/OMSDK_Prebidorg.xcframework` in this repository.

[From shared Kotlin](./banner#from-shared-kotlin) and [Compose Multiplatform](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/compose) show the code.

## Migrating from the native SDKs

Each native artifact has a counterpart with the same role. Swap the coordinates; the Kotlin packages and Swift modules
keep their names.

| Native artifact (Android) | Prebid Mobile KMP |
| --- | --- |
| `org.prebid:prebid-mobile-sdk` | `io.github.thanhhaidev:prebid-mobile-kmp` |
| `org.prebid:prebid-mobile-sdk-gam-event-handlers` | `io.github.thanhhaidev:prebid-mobile-kmp-gam-event-handlers` |
| `org.prebid:prebid-mobile-sdk-next-gen-event-handlers` | `io.github.thanhhaidev:prebid-mobile-kmp-next-gen-event-handlers` |
| `org.prebid:prebid-mobile-sdk-admob-adapters` | `io.github.thanhhaidev:prebid-mobile-kmp-admob-adapters` |
| `org.prebid:prebid-mobile-sdk-max-adapters` | `io.github.thanhhaidev:prebid-mobile-kmp-max-adapters` |
| `org.prebid:prebid-mobile-sdk-open-measurement` | Remove it: the OM SDK is inside the `prebid-mobile-kmp` AAR |
| (none) | `io.github.thanhhaidev:prebid-mobile-kmp-compose`: [Compose Multiplatform](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/compose) composables |

On iOS, the products and modules have the native SDK's names (`PrebidMobile`, `PrebidMobileGAMEventHandlers`...).
[Migrating from the native SDKs](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/migration) covers the code changes.

## Build from source

Use this until 1.0.0 is published, or to try changes from the repository.

### Android

**1. Publish to your local Maven repository**

```bash
./gradlew publishToMavenLocal
```

This publishes the SDK, the four adapters and the Compose module as `io.github.thanhhaidev:*:1.0.0` (group and
version come from `gradle.properties`; see [Versioning](https://thanhhaidev.github.io/prebid-mobile-kmp/docs/versioning)).

**2. Let your app find them**

Add `mavenLocal()` to your app's repositories, then add the dependencies exactly as in [Android](#android) above.

```kotlin title="settings.gradle.kts"
dependencyResolutionManagement {
    repositories {
        mavenLocal()
        google()
        mavenCentral()
    }
}
```

<details>
<summary>Other ways: build only the AARs, or depend on the Gradle projects</summary>

To build the AARs without publishing them:

```bash
./gradlew :prebid-mobile-kmp:assembleRelease
# adapters, if you use them
./gradlew :prebid-mobile-kmp-gam-event-handlers:assembleRelease :prebid-mobile-kmp-next-gen-event-handlers:assembleRelease :prebid-mobile-kmp-admob-adapters:assembleRelease :prebid-mobile-kmp-max-adapters:assembleRelease
```

In a Gradle build that includes the repository (a composite build, or a module of the same project), depend on the
projects directly:

```kotlin title="app/build.gradle.kts"
dependencies {
    implementation(project(":prebid-mobile-kmp"))
    implementation(project(":prebid-mobile-kmp-gam-event-handlers"))
    implementation(project(":prebid-mobile-kmp-admob-adapters"))
    implementation(project(":prebid-mobile-kmp-max-adapters"))
}
```

</details>

### iOS

Outside a release tag, the repository's `Package.swift` uses the framework your checkout builds, and Google's and
AppLovin's xcframeworks from `third_party/ios-sdks`.

**1. Download the vendors' SDKs**

```bash
scripts/fetch_ios_sdks.sh
```

It downloads Google Mobile Ads and AppLovin into `third_party/ios-sdks` and checks their SHA-256.

**2. Build the XCFramework**

```bash
./gradlew :prebid-mobile-kmp:assemblePrebidMobileKMPReleaseXCFramework
```

The output is `core/build/XCFrameworks/release/PrebidMobileKMP.xcframework`, which `Package.swift` points at.

**3. Add the checkout as a local package**

In Xcode: *File > Add Package Dependencies > Add Local…*, choose the repository folder, and pick the products from the
[table above](#ios).

A project that took the native SDK from its Swift packages keeps its product dependencies: replace the remote package
reference with the local folder (in the project file, an `XCLocalSwiftPackageReference`), and drop the native packages'
pins from `Package.resolved`. The checkout's `Package.swift` also vends `GoogleMobileAds` and `AppLovinSDK` from those
xcframeworks, so a target that depends on them by product name still resolves.

<details>
<summary>Without the Swift package: embed the OM SDK, link with -ObjC</summary>

Through the Swift package (the remote one, or the checkout as a local package), Xcode does both of these. An app that
links `PrebidMobileKMP.xcframework` and compiles the Swift modules itself must:

- link and embed `OMSDK_Prebidorg.framework` (*Embed & Sign*): it is dynamic, and the Kotlin framework is static;
- link with `-ObjC` when the adapters are a static library: AdMob and MAX find adapter classes by name
  (`NSClassFromString`), so classes nothing references would be stripped.

</details>

## Troubleshooting

| Symptom | Cause and fix |
| --- | --- |
| Android: *uses-sdk:minSdkVersion 23 cannot be smaller than version 24* | The GAM, Next-Gen and AdMob adapters need minSdk 24. Raise your app's `minSdk` to 24 |
| Android: classes from `com.google.android.gms.ads` or `com.applovin` not found | Add Google's or AppLovin's SDK to your app yourself (see step 2 under [Android](#android)) |
| iOS: errors about two `PrebidMobile` modules, or duplicate classes | The native `prebid-mobile-ios-sdk` or `prebid-mobile-ios-adapters` package is still there. Remove it |
| iOS: *'BannerView' is ambiguous* | The file imports both `PrebidMobile` and `GoogleMobileAds`. Write `PrebidMobile.BannerView` (or `GoogleMobileAds.BannerView`) |
| iOS, from source: a missing `PrebidMobileKMP.xcframework` or `GoogleMobileAds.xcframework` | Run steps 1 and 2 of [Build from source > iOS](#ios-1) |
| Android: *Duplicate class com.iab.omid.library.prebidorg…* | The app still depends on `org.prebid:prebid-mobile-sdk-open-measurement` (or on the native SDK), directly or through another library. Remove it: the OM SDK is inside the `prebid-mobile-kmp` AAR. To find which library brings it, run `./gradlew :app:dependencies` |
| iOS, Kotlin Multiplatform app: crash on launch, *Library not loaded: @rpath/OMSDK_Prebidorg.framework* | Embed `OMSDK_Prebidorg.framework` in the iOS app (see [Kotlin Multiplatform](#kotlin-multiplatform-and-compose-multiplatform)) |
