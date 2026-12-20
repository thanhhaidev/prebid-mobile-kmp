#!/usr/bin/env bash
# Typechecks samples/swift-typecheck against the simulator slice of the XCFramework, with the `PrebidMobile` Swift
# module (ios/PrebidMobile: the native iOS SDK's names) built first.
set -euo pipefail
cd "$(dirname "$0")/.."
./gradlew -q :prebid-mobile-kmp:assemblePrebidMobileKMPReleaseXCFramework
FW=core/build/XCFrameworks/release/PrebidMobileKMP.xcframework/ios-arm64_x86_64-simulator
OUT=build/swift-typecheck
TARGET=arm64-apple-ios15.0-simulator
mkdir -p "$OUT"
xcrun -sdk iphonesimulator swiftc -target "$TARGET" -F "$FW" -parse-as-library -module-name PrebidMobile \
  -emit-module -emit-module-path "$OUT/PrebidMobile.swiftmodule" ios/PrebidMobile/*.swift
xcrun -sdk iphonesimulator swiftc -typecheck -target "$TARGET" -F "$FW" -I "$OUT" samples/swift-typecheck/*.swift
GMA=$(find third_party/ios-sdks -name GoogleMobileAds.framework -path '*ios-arm64_x86_64-simulator*' 2>/dev/null | head -1)
if [ -n "$GMA" ]; then
  xcrun -sdk iphonesimulator swiftc -typecheck -target "$TARGET" -F "$FW" -F "$(dirname "$GMA")" -I "$OUT" \
    samples/swift-typecheck-gma/*.swift
else
  echo "GoogleMobileAds.xcframework not in third_party/ios-sdks: skipped samples/swift-typecheck-gma"
fi
echo "Swift typecheck OK"
