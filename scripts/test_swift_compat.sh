#!/usr/bin/env bash
# Builds ios/PrebidMobileTests (runtime checks of the `PrebidMobile` Swift module, from Swift and from Objective-C)
# for the simulator and runs it
# on one: SIMULATOR=<name or UDID>, default "iPhone 17 Pro". Expects the release XCFramework built.
set -euo pipefail
cd "$(dirname "$0")/.."
SLICE=ios-arm64_x86_64-simulator
TARGET=arm64-apple-ios15.0-simulator
FW=core/build/XCFrameworks/release/PrebidMobileKMP.xcframework/$SLICE
OMSDK=third_party/omsdk/ios/OMSDK_Prebidorg.xcframework/$SLICE
OUT=build/swift-compat-tests
rm -rf "$OUT" && mkdir -p "$OUT"
swiftc_sim() { xcrun -sdk iphonesimulator swiftc -target "$TARGET" -F "$FW" -F "$OMSDK" "$@"; }
swiftc_sim -parse-as-library -emit-library -static -module-name PrebidMobile \
  -emit-module -emit-module-path "$OUT/PrebidMobile.swiftmodule" -emit-objc-header-path "$OUT/PrebidMobile-Swift.h" \
  ios/PrebidMobile/*.swift -o "$OUT/libPrebidMobile.a"
# The Objective-C checks: compiled against the module's generated header, called from main.swift.
xcrun -sdk iphonesimulator clang -c -x objective-c -target "$TARGET" -fobjc-arc -fmodules \
  -fmodules-cache-path="$OUT/clang-modules" -Werror=incompatible-pointer-types -F "$FW" -F "$OMSDK" -I "$OUT" \
  ios/PrebidMobileTests/ObjC/ObjCChecks.m -o "$OUT/ObjCChecks.o"
ar rcs "$OUT/libObjCChecks.a" "$OUT/ObjCChecks.o"
swiftc_sim -I "$OUT" -L "$OUT" -lPrebidMobile -lObjCChecks -framework PrebidMobileKMP -framework OMSDK_Prebidorg \
  -import-objc-header ios/PrebidMobileTests/ObjC/ObjCChecks.h -Xlinker -ObjC ios/PrebidMobileTests/main.swift \
  -o "$OUT/compat-tests"
SIMCTL_CHILD_DYLD_FRAMEWORK_PATH="$PWD/$OMSDK" xcrun simctl spawn --standalone "${SIMULATOR:-iPhone 17 Pro}" "$OUT/compat-tests"
