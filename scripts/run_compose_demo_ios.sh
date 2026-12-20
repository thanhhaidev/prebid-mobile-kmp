#!/usr/bin/env bash
# Builds samples/compose-demo for the iOS simulator: the shared Compose screen as the static PrebidComposeDemo
# framework, hosted by samples/compose-demo/iosApp, into a .app without an Xcode project, and prints its path.
# Usage: scripts/run_compose_demo_ios.sh, then `xcrun simctl install booted <app>` and
# `xcrun simctl launch booted org.prebid.kmp.composedemo`.
set -euo pipefail
cd "$(dirname "$0")/.."
./gradlew -q :samples:compose-demo:linkDebugFrameworkIosSimulatorArm64
TARGET=arm64-apple-ios15.0-simulator
FW=samples/compose-demo/build/bin/iosSimulatorArm64/debugFramework
OMSDK=third_party/omsdk/ios/OMSDK_Prebidorg.xcframework/ios-arm64_x86_64-simulator
OUT=build/compose-demo-ios
APP=$OUT/PrebidComposeDemo.app
rm -rf "$OUT" && mkdir -p "$APP/Frameworks"

xcrun -sdk iphonesimulator swiftc -target "$TARGET" -parse-as-library -module-name ComposeDemoApp -F "$FW" -F "$OMSDK" \
  -framework PrebidComposeDemo -framework OMSDK_Prebidorg \
  -Xlinker -rpath -Xlinker @executable_path/Frameworks \
  samples/compose-demo/iosApp/*.swift -o "$APP/PrebidComposeDemo"

cp -R "$OMSDK/OMSDK_Prebidorg.framework" "$APP/Frameworks/"
codesign --force --sign - "$APP/Frameworks/OMSDK_Prebidorg.framework" >/dev/null 2>&1 || true
cat > "$APP/Info.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
  <key>CFBundleIdentifier</key><string>org.prebid.kmp.composedemo</string>
  <key>CFBundleExecutable</key><string>PrebidComposeDemo</string>
  <key>CFBundleName</key><string>Prebid Compose</string>
  <key>CFBundleDisplayName</key><string>Prebid Compose</string>
  <key>CFBundlePackageType</key><string>APPL</string>
  <key>CFBundleShortVersionString</key><string>1.0</string>
  <key>CFBundleVersion</key><string>1</string>
  <key>MinimumOSVersion</key><string>15.0</string>
  <key>UILaunchScreen</key><dict/>
  <key>UIDeviceFamily</key><array><integer>1</integer></array>
  <key>UISupportedInterfaceOrientations</key><array><string>UIInterfaceOrientationPortrait</string></array>
  <!-- Compose Multiplatform draws with Metal at the display's refresh rate. -->
  <key>CADisableMinimumFrameDurationOnPhone</key><true/>
</dict></plist>
PLIST
codesign --force --sign - "$APP" >/dev/null 2>&1 || true
echo "$APP"
