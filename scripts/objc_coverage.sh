#!/usr/bin/env bash
# Measures how much of the native iOS SDK's Objective-C API Prebid Mobile KMP has, under the same selectors: the native
# Objective-C headers are generated from a prebid-mobile-ios checkout (swiftc -emit-objc-header), the KMP ones are the
# framework's header and those of the Swift modules (build them first: the XCFramework, scripts/fetch_ios_sdks.sh and
# the Swift package, as CI does). Writes benchmarks/results/api-coverage-ios-objc.json.
#
# Usage: scripts/objc_coverage.sh [<prebid-mobile-ios checkout>]   (default: $PREBID_SOURCES/ios, build/prebid-demos/src/ios)
set -euo pipefail
cd "$(dirname "$0")/.."
NATIVE=${1:-${PREBID_SOURCES:-build/prebid-demos/src}/ios}
[ -d "$NATIVE/PrebidMobile/Swift" ] || { echo "no prebid-mobile-ios checkout at $NATIVE" >&2; exit 1; }
SIM=ios-arm64_x86_64-simulator
MAPS=build/spm-dd/Build/Intermediates.noindex/GeneratedModuleMaps-iphonesimulator
KMP_HEADER=core/build/XCFrameworks/release/PrebidMobileKMP.xcframework/ios-arm64/PrebidMobileKMP.framework/Headers/PrebidMobileKMP.h
[ -f "$KMP_HEADER" ] && [ -f "$MAPS/PrebidMobile-Swift.h" ] \
  || { echo "build the XCFramework and the Swift package (build/spm-dd) first" >&2; exit 1; }
OUT=build/objc-coverage
rm -rf "$OUT" && mkdir -p "$OUT/modules"
swiftc_sim() {
  xcrun -sdk iphonesimulator swiftc -target arm64-apple-ios15.0-simulator -parse-as-library \
    -F "$NATIVE/Frameworks/OMSDK_Prebidorg.xcframework/$SIM" -F "third_party/ios-sdks/gma/GoogleMobileAds.xcframework/$SIM" \
    -F "third_party/ios-sdks/applovin/AppLovinSDK.xcframework/$SIM" -I "$OUT/modules" "$@"
}
# The native SDK, then its adapters, which import it.
# (macOS bash 3.2: no mapfile.)
swift_sources() { sources=(); while IFS= read -r f; do sources+=("$f"); done < <(find "$1" -name '*.swift' | sort); }
swift_sources "$NATIVE/PrebidMobile/Swift"
swiftc_sim -module-name PrebidMobile -emit-module -emit-module-path "$OUT/modules/PrebidMobile.swiftmodule" \
  -emit-objc-header -emit-objc-header-path "$OUT/PrebidMobile-Swift.h" "${sources[@]}"
for adapter in GAMEventHandlers AdMobAdapters MAXAdapters; do
  swift_sources "$NATIVE/EventHandlers/PrebidMobile$adapter"
  swiftc_sim -module-name "PrebidMobile$adapter" -typecheck \
    -emit-objc-header -emit-objc-header-path "$OUT/PrebidMobile$adapter-Swift.h" "${sources[@]}"
done

python3 scripts/objc_coverage.py "$OUT/PrebidMobile-Swift.h" "$NATIVE" "$KMP_HEADER" "$MAPS/PrebidMobile-Swift.h" \
  > "$OUT/sdk.json"
for adapter in GAMEventHandlers AdMobAdapters MAXAdapters; do
  python3 scripts/objc_coverage.py "$OUT/PrebidMobile$adapter-Swift.h" "$NATIVE" "$MAPS/PrebidMobile$adapter-Swift.h" \
    "$KMP_HEADER" "$MAPS/PrebidMobile-Swift.h" > "$OUT/$adapter.json"
done
python3 - "$OUT" <<'EOF'
import json, sys
from pathlib import Path
out = Path(sys.argv[1])
report = {"sdk": json.loads((out / "sdk.json").read_text())}
for adapter in ("GAMEventHandlers", "AdMobAdapters", "MAXAdapters"):
    report[adapter] = json.loads((out / f"{adapter}.json").read_text())
Path("benchmarks/results/api-coverage-ios-objc.json").write_text(json.dumps(report, indent=1) + "\n")
for name, part in report.items():
    print(name, part["summary"])
EOF
