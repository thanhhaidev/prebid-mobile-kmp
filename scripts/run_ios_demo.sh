#!/usr/bin/env bash
# Builds samples/ios-rendering-demo, the offline demo against the local mock server, into a simulator .app (no Xcode
# project needed) and prints its path. The demo app with Prebid's examples is scripts/run_ios_demo_app.sh.
# Usage: scripts/run_ios_demo.sh, then `xcrun simctl install booted <app>` (start scripts/mock_pbs.py 18765 first)
set -euo pipefail
cd "$(dirname "$0")/.."
./gradlew -q :prebid-mobile-kmp:assemblePrebidMobileKMPDebugXCFramework
FW=core/build/XCFrameworks/debug/PrebidMobileKMP.xcframework/ios-arm64_x86_64-simulator
APP=build/ios-rendering-demo/PrebidKMPRenderingDemo.app
rm -rf "$APP" && mkdir -p "$APP"
# The OM SDK is a dynamic framework the app links and embeds itself (the Kotlin framework is static).
OMSDK=third_party/omsdk/ios/OMSDK_Prebidorg.xcframework/ios-arm64_x86_64-simulator
xcrun -sdk iphonesimulator swiftc -parse-as-library -target arm64-apple-ios15.0-simulator \
  -F "$FW" -framework PrebidMobileKMP -F "$OMSDK" -framework OMSDK_Prebidorg -Xlinker -rpath -Xlinker @executable_path/Frameworks \
  samples/ios-rendering-demo/DemoApp.swift -o "$APP/PrebidKMPRenderingDemo"
mkdir -p "$APP/Frameworks"
cp -R "$OMSDK/OMSDK_Prebidorg.framework" "$APP/Frameworks/"
codesign --force --sign - "$APP/Frameworks/OMSDK_Prebidorg.framework" >/dev/null 2>&1 || true
cat > "$APP/Info.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
  <key>CFBundleIdentifier</key><string>org.prebid.kmp.renderingdemo</string>
  <key>CFBundleExecutable</key><string>PrebidKMPRenderingDemo</string>
  <key>CFBundleName</key><string>PrebidKMPRenderingDemo</string>
  <key>CFBundlePackageType</key><string>APPL</string>
  <key>CFBundleShortVersionString</key><string>1.0</string>
  <key>CFBundleVersion</key><string>1</string>
  <key>MinimumOSVersion</key><string>15.0</string>
  <key>UILaunchScreen</key><dict/>
  <key>UIDeviceFamily</key><array><integer>1</integer></array>
  <key>NSAppTransportSecurity</key><dict><key>NSAllowsLocalNetworking</key><true/></dict>
  <key>NSPhotoLibraryAddUsageDescription</key><string>Saves the pictures of MRAID storePicture.</string>
</dict></plist>
PLIST
codesign --force --sign - "$APP" >/dev/null 2>&1 || true
echo "$APP"
