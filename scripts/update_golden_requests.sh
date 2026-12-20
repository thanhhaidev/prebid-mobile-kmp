#!/usr/bin/env bash
# Records what prebid-mobile-android does for the golden tests: its bid requests (NativeAndroidRequests.kt) and what
# it reports and tracks for each response of benchmarks/golden/responses.json (NativeAndroidResponses.kt), both in
# core/src/commonTest/kotlin/org/prebid/mobile/golden/, with the responses themselves (GoldenResponses.kt).
#
# Usage: scripts/update_golden_requests.sh <prebid-mobile-android checkout, at the Prebid Mobile version KMP matches>
# Needs a running emulator or device (adb). Adds the app in benchmarks/golden/native-android to the checkout as the
# module :golden, builds it with the checkout's Gradle (offline), runs it, and reads the requests it wrote; then runs
# its ResponseGoldenActivity against benchmarks/golden/response_server.py, reached through `adb reverse`, with the
# video and stand-in Prebid Cache of scripts/golden_assets.sh (the app trusts that certificate's root, and only it).
set -euo pipefail

NATIVE=${1:?usage: $0 <prebid-mobile-android checkout>}
ROOT=$(cd "$(dirname "$0")/.." && pwd)
APP_ID=org.prebid.golden.nativesdk
GOLDEN="$ROOT/core/src/commonTest/kotlin/org/prebid/mobile/golden"
OUT="$GOLDEN/NativeAndroidRequests.kt"
PORT=8791

rm -rf "$NATIVE/golden"
cp -R "$ROOT/benchmarks/golden/native-android" "$NATIVE/golden"
ASSETS="$ROOT/build/golden-assets"
rm -rf "$ASSETS" && bash "$ROOT/scripts/golden_assets.sh" "$ASSETS"
mkdir -p "$NATIVE/golden/src/main/res/raw"
cp "$ASSETS/ca.pem" "$NATIVE/golden/src/main/res/raw/golden_ca.pem"
grep -q "include ':golden'" "$NATIVE/settings.gradle" || echo "include ':golden'" >> "$NATIVE/settings.gradle"
(cd "$NATIVE" && ./gradlew --offline -q :golden:assembleDebug)

adb install -r -t "$NATIVE/golden/build/outputs/apk/debug/golden-debug.apk" > /dev/null
adb logcat -c
adb shell am start -W -n "$APP_ID/org.prebid.golden.GoldenActivity" > /dev/null
for _ in $(seq 1 60); do
  adb logcat -d -s Golden:I | grep -q DONE && break
  sleep 1
done
adb logcat -d -s Golden:* | grep -v '^-' || true
adb logcat -d -s Golden:E | grep -q ' E ' && { echo "a scenario failed: see the log above" >&2; exit 1; }

TMP=$(mktemp -d)
adb exec-out run-as "$APP_ID" tar -c -C files golden | tar -x -C "$TMP"
VERSION=$(git -C "$NATIVE" describe --tags --always 2>/dev/null || echo checkout)
python3 "$ROOT/scripts/write_golden_requests.py" "$TMP/golden" "$OUT" nativeAndroidRequests \
  "prebid-mobile-android $VERSION, its bid request for each golden scenario" scripts/update_golden_requests.sh

# Responses: what the SDK reports for each, and the requests it makes after the auction.
adb reverse "tcp:$PORT" "tcp:$PORT" > /dev/null
adb reverse "tcp:$((PORT + 1))" "tcp:$((PORT + 1))" > /dev/null
python3 "$ROOT/benchmarks/golden/response_server.py" "$PORT" "$ROOT/benchmarks/golden/responses.json" "$TMP/responses" \
  "$ASSETS" "$ASSETS/server.pem" "$ASSETS/server.key" &
SERVER=$!
trap 'kill $SERVER 2> /dev/null || true' EXIT
sleep 1
adb shell am force-stop "$APP_ID"
adb logcat -c
adb shell am start -W -n "$APP_ID/org.prebid.golden.ResponseGoldenActivity" > /dev/null
for _ in $(seq 1 300); do kill -0 "$SERVER" 2> /dev/null || break; sleep 1; done
adb shell am force-stop "$APP_ID"
adb reverse --remove "tcp:$PORT" > /dev/null
adb reverse --remove "tcp:$((PORT + 1))" > /dev/null
[ -z "$(ls "$TMP/responses")" ] && { echo "no responses were recorded" >&2; exit 1; }
python3 "$ROOT/scripts/write_golden_requests.py" "$TMP/responses" "$GOLDEN/NativeAndroidResponses.kt" \
  nativeAndroidResponses "prebid-mobile-android $VERSION, what it reports and requests for each golden response" \
  scripts/update_golden_requests.sh
python3 "$ROOT/scripts/write_golden_requests.py" "$ROOT/benchmarks/golden/responses.json" "$GOLDEN/GoldenResponses.kt" \
  goldenResponses "The responses of benchmarks/golden/responses.json" scripts/update_golden_requests.sh
rm -rf "$TMP"
