# Benchmarks: Prebid Mobile KMP vs the native SDKs

The numbers on the docs page [Benchmark vs native SDKs](../website/docs/benchmark.mdx) come from the files here. Native means `prebid-mobile-android` and `prebid-mobile-ios` at 3.5.0, built from source.

| Path | What it is |
| --- | --- |
| `mock_pbs.py` | Stand-in for Prebid Server: `GET /status`, and `POST /openrtb2/auction` returning the same three-bidder response every time. Listens on `127.0.0.1:8765`. |
| `android/BenchActivity.{native,kmp}.kt` | The Android benchmark: 30 warm-up and 300 timed `BannerAdUnit.fetchDemand` calls, one after another. It logs one JSON line with the tag `PBBENCH`. The two files differ only in the SDK calls. |
| `android/*-build.gradle*`, `android/AndroidManifest.xml` | Module files for the benchmark app in each project (`:bench`). |
| `ios/Bench.swift`, `ios/main.{native,kmp}.swift` | The same benchmark for iOS. It prints `PBBENCH {...}` and exits. |
| `results/android-emulator.jsonl`, `results/ios-simulator.jsonl` | Raw runs, the calls starting right after initialization: 10 cold launches per SDK and platform, alternating. The start-up figures. `slowest` has the ten slowest calls as `[index, ms]`. |
| `results/android-emulator-first-launch.jsonl` | The same after `adb shell pm clear <package>` before each launch: KMP has no saved user agent, as in the first launch after an install. |
| `results/*-gap-2000.jsonl` | The same, the calls starting two seconds after initialization (`--ei gap 2000` with `am start`, `-gap 2000` with `simctl launch`). The steady-state figures. |
| `results/api-coverage-*.json` | Output of `scripts/api_coverage.py`. It lists every native type and member and whether KMP has it. |

## Speed

1. Start the server: `python3 benchmarks/mock_pbs.py 8765`.
2. **Android.** Add a `:bench` application module to each project: a checkout of `prebid-mobile-android` and this repository. Use the module files above and the matching `BenchActivity`.
   - Latency runs use `isMinifyEnabled = false`.
   - Build with `./gradlew :bench:assembleRelease` and install on an emulator. The emulator reaches the server at `10.0.2.2`.
   - Run `adb shell am start -W -n <package>/org.prebid.bench.BenchActivity`, then read the result with `adb logcat -s PBBENCH`.
3. **iOS.** Build the native SDK for the simulator:

   ```bash
   swiftc -target arm64-apple-ios15.0-simulator -O -wmo \
     -module-name PrebidMobile -emit-library -emit-module …
   ```

   Pass every file in `PrebidMobile/Swift` and the OM SDK simulator slice. For KMP, run `./gradlew :prebid-mobile-kmp:linkReleaseFrameworkIosSimulatorArm64`.
   - Compile `Bench.swift` with `main.native.swift` or `main.kmp.swift`, copied as `main.swift`, into an `.app` (`NSAllowsArbitraryLoads`, frameworks in `Frameworks/`), and sign it ad hoc.
   - Run `xcrun simctl launch --console-pty <device> org.prebid.bench.<native|kmp>`.

## Size

- **Android APK growth.** Build both benchmark apps with `isMinifyEnabled = true` and `isShrinkResources = true`. Subtract the size of the same app without the SDK.
- **Android DEX.** Run R8 (`com.android.tools.r8.R8` from build-tools `d8.jar`, `--release --min-api 23`) over each AAR's `classes.jar` and every runtime dependency. Use the AAR's `proguard.txt` plus `-keep public class org.prebid.mobile.** { public protected *; }`.
- **iOS.** Compile the native module as an arm64 device dylib with `-O -wmo`. Link the KMP release framework (static) into a dylib with `-all_load -dead_strip`. Run `strip -x` on both, then compare the raw size and the `gzip -9` size.

## API coverage

```bash
python3 scripts/api_coverage.py android <PrebidMobile-core-release.aar> core/build/outputs/aar/prebid-mobile-kmp-release.aar <prebid-mobile-android>/PrebidMobile/PrebidMobile-core/src/main/java
python3 scripts/api_coverage.py ios <native PrebidMobile.swiftinterface> core/build/XCFrameworks/release/PrebidMobileKMP.xcframework/ios-arm64/PrebidMobileKMP.framework/Headers/PrebidMobileKMP.h <prebid-mobile-ios> <KMP PrebidMobile.swiftinterface>
```

To get a `.swiftinterface`, compile the module with `-enable-library-evolution -emit-module-interface-path …`: the native one from `prebid-mobile-ios`, the KMP one from `ios/PrebidMobile/*.swift` (add `-alias-module-names-in-module-interface`, because the module and one of its types are both called `PrebidMobile`). Leave the last argument out to measure the Kotlin names alone (`results/api-coverage-ios-kmp-names.json`).

## Golden bid requests

Each native SDK sends the bid request of 13 scenarios, and both are recorded:

- `golden/native-android` is an app on prebid-mobile-android that builds each request through the SDK's own request
  path. `scripts/update_golden_requests.sh <prebid-mobile-android checkout>` adds it to the checkout as `:golden`,
  builds it with offline Gradle and runs it on the emulator or device `adb` sees.
- `golden/native-ios/main.swift` sends each request with prebid-mobile-ios to `golden/record_requests.py`, a server
  on 127.0.0.1 that keeps the body under the scenario's name. `scripts/update_golden_requests_ios.sh
  <prebid-mobile-ios checkout>` builds the checkout's `PrebidMobile` module as a framework with `swiftc`, with the
  SDK's version in its Info.plist, and runs the app on a simulator (`SIMULATOR`, default iPhone 17 Pro).

- Then each app lets its SDK handle the responses of `golden/responses.json`, served by `golden/response_server.py`
  (Android: `ResponseGoldenActivity`, through `adb reverse`; iOS: the same app with `GOLDEN_MODE=responses`). The app
  sends what the SDK reported (the `BidInfo`, or the rendering listener's events with the ad on screen), and the
  server keeps every request the SDK made after the auction: win and impression events, `nurl`, `burl`, click
  trackers, VAST tracking. Its https twin stands in for Prebid Cache, and it serves the video;
  `scripts/golden_assets.sh` makes both the video (ffmpeg) and the certificate, signed by a throwaway root whose key
  is deleted at once. The Android app trusts that root through its network security config; the iOS script adds it
  to the simulator's trusted roots. A native ad's click leads to `golden://landing`, which the apps open
  themselves (`LandingActivity`, the iOS app's URL scheme). A rendered ad's click opens the cache server's
  `/landing` page in the SDK's in-app browser, which the apps close 2 seconds later with its own close button
  (Android) or Done action (iOS); the page and its icon aren't recorded. Nor is `/twopart`, the page of an MRAID
  two-part expand, which closes the expanded ad 2 seconds after it got MRAID. On iOS each banner stops refreshing and
  leaves the screen once it reported, so its next ad doesn't land in the next scenario. The video click taps the
  newest `VideoCreativeView` on Android (found with `WindowInspector`, since the SDK shows it in its own window) and
  the Learn More button on iOS, the only control that opens an iOS video's click-through. The player of MRAID
  `playVideo` is closed with Back on Android (it has no close button) and its close button on iOS. The end card's
  link is tapped 7 seconds after the video shows, once the 4-second video ended: in the newest window's web view on
  Android, in the presented screen's web view on iOS. The apps tap a banner's link as a user
  would: a touch on Android, the SDK's tap recognizer then a click on iOS. The iOS app also records the SDK's Open Measurement calls
  (`OmRecorder.swift`, which wraps the `OMIDPrebidorg*` methods).

They write `NativeAndroidRequests.kt`, `NativeAndroidResponses.kt`, `NativeIosRequests.kt`, `NativeIosResponses.kt` and
`GoldenResponses.kt` in `core/src/commonTest/kotlin/org/prebid/mobile/golden/`
(`scripts/write_golden_requests.py`). `GoldenRequestTest` builds the same scenarios with KMP and compares the request
field by field with Android's on the JVM and with iOS's on iOS; `GoldenResponseTest` does the same with the results and
the requests after the auction. The request test leaves out `device`, `app.bundle` / `name` / `ver`
and the random ids. Each difference KMP keeps on purpose is listed in the test with its reason and the scenarios it
applies to. Keep the scenarios of the two apps and of the two tests in step.
