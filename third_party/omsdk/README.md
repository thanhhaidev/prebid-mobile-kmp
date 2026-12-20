# Open Measurement SDK (Prebid partner build)

IAB Tech Lab's Open Measurement SDK, built for the partner namespace `Prebidorg`, version 1.4.1. These are
the files the native Prebid SDKs ship:

| File | Taken from |
|---|---|
| `android/omsdk-android-1.4.1.jar` | `classes.jar` of `omsdk-android/omsdk-android-1.4.1.aar` in prebid-mobile-android (the AAR holds nothing else but the INTERNET and ACCESS_NETWORK_STATE permissions, which the SDK module `core/` declares) |
| `ios/OMSDK_Prebidorg.xcframework` | `Frameworks/OMSDK_Prebidorg.xcframework` in prebid-mobile-ios (iOS slices only; a dynamic framework) |
| `omsdk-1.4.1.js` | `PrebidMobile/Resources/omsdk.js` in prebid-mobile-ios: the OM SDK JS service injected into HTML creatives. Android's copy is 1.3.5; both platforms use this 1.4.1 one, matching the native libraries. |

The SDK module `core/` compiles `omsdk-1.4.1.js` into Kotlin (`generateOmsdkJs` task). The Android jar is packed into the
AAR. On iOS the Kotlin framework is static, so the app links and embeds `OMSDK_Prebidorg.framework` itself
(see `scripts/run_ios_demo.sh`).

The OM SDK is distributed under the IAB Tech Lab's terms for certified integration partners, not under this
repository's license.
