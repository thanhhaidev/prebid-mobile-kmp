#!/usr/bin/env bash
# Builds samples/ios-demo, the iOS demo app (Prebid's demo examples on the KMP SDK and its Swift adapters), into a
# simulator .app without an Xcode project, and prints its path. The adapters are compiled as their own modules, as the
# Swift package ships them. Needs the Google Mobile Ads and AppLovin xcframeworks in third_party/ios-sdks (see
# third_party/ios-sdks/README.md).
# Usage: scripts/run_ios_demo_app.sh, then `xcrun simctl install booted <app>` and
# `xcrun simctl launch booted org.prebid.kmp.demo` (add `-example N` to open example N directly).
set -euo pipefail
cd "$(dirname "$0")/.."
./gradlew -q :prebid-mobile-kmp:assemblePrebidMobileKMPReleaseXCFramework
SLICE=ios-arm64_x86_64-simulator
TARGET=arm64-apple-ios15.0-simulator
FW=core/build/XCFrameworks/release/PrebidMobileKMP.xcframework/$SLICE
GMA=third_party/ios-sdks/gma/GoogleMobileAds.xcframework/$SLICE
APPLOVIN=third_party/ios-sdks/applovin/AppLovinSDK.xcframework/$SLICE
OMSDK=third_party/omsdk/ios/OMSDK_Prebidorg.xcframework/$SLICE
OUT=build/ios-demo
APP=$OUT/PrebidKMPDemo.app
rm -rf "$OUT" && mkdir -p "$OUT/modules" "$APP/Frameworks"

swiftc_sim() { xcrun -sdk iphonesimulator swiftc -target "$TARGET" -F "$FW" -F "$GMA" -F "$APPLOVIN" -F "$OMSDK" "$@"; }

swiftc_sim -parse-as-library -emit-library -static -module-name PrebidMobile \
  -emit-module -emit-module-path "$OUT/modules/PrebidMobile.swiftmodule" \
  ios/PrebidMobile/*.swift -o "$OUT/libPrebidMobile.a"
for MODULE in PrebidMobileGAMEventHandlers PrebidMobileAdMobAdapters PrebidMobileMAXAdapters; do
  swiftc_sim -parse-as-library -emit-library -static -module-name "$MODULE" \
    -emit-module -emit-module-path "$OUT/modules/$MODULE.swiftmodule" \
    adapters/ios/$MODULE/*.swift -o "$OUT/lib$MODULE.a"
done

# -ObjC keeps the adapter classes AdMob and MAX only find by name (NSClassFromString).
swiftc_sim -parse-as-library -I "$OUT/modules" -L "$OUT" \
  -lPrebidMobile -lPrebidMobileGAMEventHandlers -lPrebidMobileAdMobAdapters -lPrebidMobileMAXAdapters \
  -framework PrebidMobileKMP -framework GoogleMobileAds -framework AppLovinSDK -framework OMSDK_Prebidorg \
  -Xlinker -ObjC -Xlinker -rpath -Xlinker @executable_path/Frameworks \
  samples/ios-demo/*.swift -o "$APP/PrebidKMPDemo"

# Dynamic frameworks go into the app.
for EMBED in "$OMSDK/OMSDK_Prebidorg.framework" "$APPLOVIN/AppLovinSDK.framework"; do
  cp -R "$EMBED" "$APP/Frameworks/"
  codesign --force --sign - "$APP/Frameworks/$(basename "$EMBED")" >/dev/null 2>&1 || true
done
cat > "$APP/Info.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
  <key>CFBundleIdentifier</key><string>org.prebid.kmp.demo</string>
  <key>CFBundleExecutable</key><string>PrebidKMPDemo</string>
  <key>CFBundleName</key><string>Prebid KMP</string>
  <key>CFBundleDisplayName</key><string>Prebid KMP</string>
  <key>CFBundlePackageType</key><string>APPL</string>
  <key>CFBundleShortVersionString</key><string>1.0</string>
  <key>CFBundleVersion</key><string>1</string>
  <key>MinimumOSVersion</key><string>15.0</string>
  <key>UILaunchScreen</key><dict/>
  <key>UIDeviceFamily</key><array><integer>1</integer></array>
  <key>UISupportedInterfaceOrientations</key><array><string>UIInterfaceOrientationPortrait</string></array>
  <!-- The GMA app id of Prebid's iOS demo app. -->
  <key>GADApplicationIdentifier</key><string>ca-app-pub-3384408078236170~9501675642</string>
</dict></plist>
PLIST
codesign --force --sign - "$APP" >/dev/null 2>&1 || true
echo "$APP"
