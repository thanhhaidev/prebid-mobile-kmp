#!/usr/bin/env bash
# Records what prebid-mobile-ios does for the golden tests: its bid requests (NativeIosRequests.kt) and what it
# reports and tracks for each response of benchmarks/golden/responses.json (NativeIosResponses.kt), both in
# core/src/commonTest/kotlin/org/prebid/mobile/golden/.
#
# Usage: scripts/update_golden_requests_ios.sh <prebid-mobile-ios checkout, at the Prebid Mobile version KMP matches>
# SIMULATOR=<name or UDID>, default "iPhone 17 Pro"; it is booted if it isn't. Builds the checkout's PrebidMobile
# module as a framework with swiftc, links benchmarks/golden/native-ios into an app, and runs it against
# benchmarks/golden/record_requests.py, which keeps each request, then against benchmarks/golden/response_server.py,
# with the video and stand-in Prebid Cache of scripts/golden_assets.sh: the simulator gets that certificate's root
# (whose key is gone) as a trusted root.
set -euo pipefail

NATIVE=${1:?usage: $0 <prebid-mobile-ios checkout>}
ROOT=$(cd "$(dirname "$0")/.." && pwd)
SIM=${SIMULATOR:-iPhone 17 Pro}
PORT=8790
APP_ID=org.prebid.golden.nativesdk
TARGET=arm64-apple-ios15.0-simulator
OMSDK="$NATIVE/Frameworks/OMSDK_Prebidorg.xcframework/ios-arm64_x86_64-simulator"
GOLDEN="$ROOT/core/src/commonTest/kotlin/org/prebid/mobile/golden"
OUT="$GOLDEN/NativeIosRequests.kt"
RESPONSE_PORT=8791
BUILD="$ROOT/build/golden-ios"
APP="$BUILD/Golden.app"
FW="$APP/Frameworks/PrebidMobile.framework"
VERSION=$(grep -m1 'MARKETING_VERSION = ' "$NATIVE/PrebidMobile.xcodeproj/project.pbxproj" | sed 's/.*= \(.*\);/\1/')

rm -rf "$BUILD" && mkdir -p "$FW" "$BUILD/module"
swiftc_sim() { xcrun -sdk iphonesimulator swiftc -target "$TARGET" -F "$OMSDK" "$@"; }

# The SDK as an app gets it: a framework whose Info.plist has the SDK's version, with its resources.
find "$NATIVE/PrebidMobile/Swift" -name '*.swift' -print0 | xargs -0 \
  xcrun -sdk iphonesimulator swiftc -target "$TARGET" -F "$OMSDK" -parse-as-library -emit-library \
    -module-name PrebidMobile -emit-module -emit-module-path "$BUILD/module/PrebidMobile.swiftmodule" \
    -framework OMSDK_Prebidorg -Xlinker -install_name -Xlinker @rpath/PrebidMobile.framework/PrebidMobile \
    -o "$FW/PrebidMobile" 2>&1 | grep -E 'error' || true
test -f "$FW/PrebidMobile" || { echo "the native SDK did not build" >&2; exit 1; }
cp "$NATIVE"/PrebidMobile/Resources/* "$FW/"
cat > "$FW/Info.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
<key>CFBundleIdentifier</key><string>org.prebid.mobile</string>
<key>CFBundleExecutable</key><string>PrebidMobile</string>
<key>CFBundlePackageType</key><string>FMWK</string>
<key>CFBundleShortVersionString</key><string>$VERSION</string>
<key>CFBundleVersion</key><string>1</string>
</dict></plist>
PLIST
cp -R "$OMSDK/OMSDK_Prebidorg.framework" "$APP/Frameworks/"
cp "$ROOT/benchmarks/golden/native-ios/Info.plist" "$APP/"
swiftc_sim -I "$BUILD/module" -F "$APP/Frameworks" -framework PrebidMobile -framework OMSDK_Prebidorg \
  -Xlinker -rpath -Xlinker @executable_path/Frameworks \
  "$ROOT"/benchmarks/golden/native-ios/*.swift -o "$APP/Golden"
codesign --force --sign - --deep "$APP" > /dev/null 2>&1

xcrun simctl boot "$SIM" 2> /dev/null || true
xcrun simctl bootstatus "$SIM" > /dev/null
bash "$ROOT/scripts/golden_assets.sh" "$BUILD/assets"
xcrun simctl keychain "$SIM" add-root-cert "$BUILD/assets/ca.pem"
xcrun simctl uninstall "$SIM" "$APP_ID" 2> /dev/null || true
xcrun simctl install "$SIM" "$APP"

REQUESTS="$BUILD/requests"
python3 "$ROOT/benchmarks/golden/record_requests.py" "$PORT" "$REQUESTS" &
SERVER=$!
trap 'kill $SERVER 2> /dev/null || true' EXIT
sleep 1
SIMCTL_CHILD_GOLDEN_SERVER="http://127.0.0.1:$PORT" \
  xcrun simctl launch --console-pty --terminate-running-process "$SIM" "$APP_ID" | grep --line-buffered GOLDEN || true
wait "$SERVER" || true

COUNT=$(ls "$REQUESTS" | wc -l | tr -d ' ')
[ "$COUNT" -gt 0 ] || { echo "no requests were recorded" >&2; exit 1; }
python3 "$ROOT/scripts/write_golden_requests.py" "$REQUESTS" "$OUT" nativeIosRequests \
  "prebid-mobile-ios $VERSION, its bid request for each golden scenario" scripts/update_golden_requests_ios.sh

# Responses: what the SDK reports for each, and the requests it makes after the auction.
RESPONSES="$BUILD/responses"
python3 "$ROOT/benchmarks/golden/response_server.py" "$RESPONSE_PORT" "$ROOT/benchmarks/golden/responses.json" "$RESPONSES" \
  "$BUILD/assets" "$BUILD/assets/server.pem" "$BUILD/assets/server.key" &
SERVER=$!
sleep 1
SIMCTL_CHILD_GOLDEN_SERVER="http://127.0.0.1:$RESPONSE_PORT" SIMCTL_CHILD_GOLDEN_MODE=responses \
  xcrun simctl launch --console-pty --terminate-running-process "$SIM" "$APP_ID" | grep --line-buffered GOLDEN || true
wait "$SERVER" || true
[ -n "$(ls "$RESPONSES")" ] || { echo "no responses were recorded" >&2; exit 1; }
python3 "$ROOT/scripts/write_golden_requests.py" "$RESPONSES" "$GOLDEN/NativeIosResponses.kt" nativeIosResponses \
  "prebid-mobile-ios $VERSION, what it reports and requests for each golden response" scripts/update_golden_requests_ios.sh
