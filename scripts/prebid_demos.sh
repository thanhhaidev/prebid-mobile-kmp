#!/usr/bin/env bash
# Builds Prebid's own demo apps migrated to Prebid Mobile KMP: PrebidDemoKotlin on Android (android), PrebidNextGenDemo
# on Android with the GMA Next-Gen SDK (nextgen), the Swift package project of PrebidDemo on iOS (ios) and its
# Objective-C app PrebidDemoObjectiveC (objc), and Prebid's internal test apps, PrebidInternalTestApp on Android
# (internal) and InternalTestApp on iOS (ios-internal), at the native
# release PREBID_MOBILE_VERSION names. The migration is the patches in tests/prebid-demos, made with the
# prebid-kmp-migration plugin. API coverage compares names; this compiles real app code against the SDK, so it catches a wrong type, a missing optional or a missing overload.
#
# Usage: scripts/prebid_demos.sh android|nextgen|internal|ios|objc|ios-internal [setup] [scan] [build]   (no step: all three, in that order)
#   setup  copies the demo from a checkout of the native repository at that tag and applies the patch
#   native the same without the patch: the app on the native SDK, to migrate again when the patch no longer applies
#   scan   runs the plugin's scanner on the result: nothing may be left (ios leaves the Objective-C app to objc)
#   build  Android: publishes the SDK to Maven local, then assembles the demo. iOS: builds the demo against this
#          checkout's Swift package (build the XCFramework and run scripts/fetch_ios_sdks.sh first). objc: builds the
#          Swift package, then compiles every .m of the app against its modules (the app's target is only in the
#          CocoaPods project); Google IMA comes from the ios build, which resolves it
#
# PREBID_SOURCES   a folder with android/ and ios/ checkouts of the native repositories at that tag; default:
#                  build/prebid-demos/src, cloned when missing
# GRADLE_ARGS      extra Gradle arguments (--offline)
# XCODEBUILD_ARGS  extra xcodebuild arguments (-skipPackageUpdates)
set -euo pipefail
cd "$(dirname "$0")/.."
PLATFORM=${1:?usage: $0 android|nextgen|internal|ios|objc|ios-internal [setup] [scan] [build]}
shift
if [ $# -eq 0 ]; then STEPS=(setup scan build); else STEPS=("$@"); fi
VERSION=$(sed -n 's/^PREBID_MOBILE_VERSION=//p' gradle.properties)
KMP_VERSION=$(sed -n 's/^VERSION_NAME=//p' gradle.properties)
OUT=build/prebid-demos
SRC=${PREBID_SOURCES:-$OUT/src}
PATCHES=tests/prebid-demos

checkout() {
  local dir=$SRC/$1
  if [ ! -d "$dir" ]; then
    git clone --quiet --depth 1 --branch "$VERSION" "https://github.com/prebid/prebid-mobile-$1.git" "$dir"
  fi
  echo "$dir"
}

# The Android demo of each platform name.
android_demo() {
  case $PLATFORM in nextgen) echo PrebidNextGenDemo ;; internal) echo PrebidInternalTestApp ;; *) echo PrebidDemoKotlin ;; esac
}

setup_android() {
  local src app=$OUT/$PLATFORM demo patched=${1:-yes}
  demo=$(android_demo)
  src=$(checkout android)
  rm -rf "$app" && mkdir -p "$app"
  cp -R "$src"/build.gradle "$src"/settings.gradle "$src"/gradle.properties "$src"/gradlew "$src"/gradle "$app"/
  cp -R "$src/Example/$demo" "$app"/
  # First as an app outside Prebid's repository would have it: the demo alone, on that release's native artifacts.
  python3 - "$app" "$demo" "$VERSION" <<'EOF'
import re, sys
from pathlib import Path
app, demo, version = Path(sys.argv[1]), sys.argv[2], sys.argv[3]
settings = app / "settings.gradle"
lines = settings.read_text().splitlines(keepends=True)
settings.write_text("".join(l for l in lines if not re.match(rf"\s*(include ':(?!{demo}')|project\(':)", l)))
build = app / demo / "build.gradle"
artifacts = {"PrebidMobile": "", "PrebidMobile-gamEventHandlers": "-gam-event-handlers",
             "PrebidMobile-admobAdapters": "-admob-adapters", "PrebidMobile-maxAdapters": "-max-adapters",
             "PrebidMobile-nextGenEventHandlers": "-next-gen-event-handlers"}
text = build.read_text()
for project, suffix in artifacts.items():
    text = re.sub(rf"^\s*implementation project\(':{project}'\)",
                  f'    implementation "org.prebid:prebid-mobile-sdk{suffix}:{version}"', text, flags=re.M)
assert "project(':" not in text, f"Prebid modules left in {build}"
build.write_text(text)
EOF
  [ "$patched" = yes ] || return 0
  patch -s -p1 -d "$app" < "$PATCHES/$PLATFORM.patch"
  # The patch names the KMP version it was made with; build against this checkout's.
  perl -pi -e "s/(io\.github\.thanhhaidev:prebid-mobile-kmp[\w-]*):[^\"']+/\$1:$KMP_VERSION/g" "$app/$demo/build.gradle"
}

setup_ios() {
  local src app=$OUT/$PLATFORM/PrebidDemo patched=${1:-yes}
  src=$(checkout ios)
  rm -rf "${OUT:?}/$PLATFORM" && mkdir -p "$OUT/$PLATFORM"
  cp -R "$src/Example/PrebidDemo" "$OUT/$PLATFORM"/
  # Not in Prebid's repository; a checkout that resolved packages may have one.
  rm -f "$app/PrebidDemoSPM.xcodeproj/project.xcworkspace/xcshareddata/swiftpm/Package.resolved"
  [ "$patched" = yes ] || return 0
  # ios: the patch points the project at this checkout as a local package, four folders up.
  patch -s -p1 -d "$app" < "$PATCHES/$PLATFORM.patch"
}

setup_ios_internal() {
  local src patched=${1:-yes}
  src=$(checkout ios)
  rm -rf "${OUT:?}/$PLATFORM" && mkdir -p "$OUT/$PLATFORM"
  # Without the folders Xcode keeps per user.
  rsync -a --exclude xcuserdata "$src/InternalTestApp" "$OUT/$PLATFORM"/
  [ "$patched" = yes ] || return 0
  # The patch links the app to this checkout's Swift package, four folders up, instead of the frameworks Prebid's
  # workspace builds.
  patch -s -p1 -d "$OUT/$PLATFORM" < "$PATCHES/$PLATFORM.patch"
}

scan() {
  # objc: the Objective-C app only; the Swift one beside it is ios's.
  local dir=$OUT/$PLATFORM
  [ "$PLATFORM" != objc ] || dir=$OUT/objc/PrebidDemo/PrebidDemoObjectiveC
  python3 plugins/prebid-kmp-migration/skills/migrate-to-prebid-kmp/scripts/scan_prebid_usage.py "$dir" --json \
    > "$OUT/scan-$PLATFORM.json"
  python3 - "$OUT/scan-$PLATFORM.json" "$PLATFORM" <<'EOF'
import json, sys
report = json.load(open(sys.argv[1]))
objc = sys.argv[2] == "objc"
left = [f"{key}: {row['at']}: {row['code']}" for key in ("dependencies", "requirements", "imports_to_rewrite", "names_to_change")
        for row in report[key] if objc or "/PrebidDemoObjectiveC/" not in row["at"]]
print("\n".join(left) or "scan: nothing left to migrate")
sys.exit(1 if left else 0)
EOF
}

build_android() {
  # GRADLE_ARGS unquoted on purpose: one word per argument, none when empty.
  # Only what the demos use. Not the Compose module: on Linux, where the iOS targets are off, its commonMain
  # metadata doesn't compile against the core's (CI's Android job runs this on Linux).
  ./gradlew -q ${GRADLE_ARGS:-} :prebid-mobile-kmp:publishToMavenLocal \
    :prebid-mobile-kmp-gam-event-handlers:publishToMavenLocal :prebid-mobile-kmp-next-gen-event-handlers:publishToMavenLocal \
    :prebid-mobile-kmp-admob-adapters:publishToMavenLocal :prebid-mobile-kmp-max-adapters:publishToMavenLocal
  local demo
  demo=$(android_demo)
  (cd "$OUT/$PLATFORM" && ./gradlew -q ${GRADLE_ARGS:-} ":$demo:assembleDebug")
  echo "built $OUT/$PLATFORM/$demo/build/outputs/apk/debug/$demo-debug.apk"
}

build_ios() {
  [ -d core/build/XCFrameworks/release/PrebidMobileKMP.xcframework ] \
    || { echo "build the XCFramework first: ./gradlew :prebid-mobile-kmp:assemblePrebidMobileKMPReleaseXCFramework" >&2; exit 1; }
  [ -d third_party/ios-sdks/gma/GoogleMobileAds.xcframework ] \
    || { echo "run scripts/fetch_ios_sdks.sh first" >&2; exit 1; }
  xcodebuild -quiet -project "$OUT/ios/PrebidDemo/PrebidDemoSPM.xcodeproj" -scheme PrebidDemoSPM -configuration Debug \
    -destination 'generic/platform=iOS Simulator' -derivedDataPath "$OUT/ios-dd" ${XCODEBUILD_ARGS:-} build
  echo "built $OUT/ios-dd/Build/Products/Debug-iphonesimulator/PrebidDemoSPM.app"
}

build_ios_internal() {
  [ -d core/build/XCFrameworks/release/PrebidMobileKMP.xcframework ] \
    || { echo "build the XCFramework first: ./gradlew :prebid-mobile-kmp:assemblePrebidMobileKMPReleaseXCFramework" >&2; exit 1; }
  [ -d third_party/ios-sdks/gma/GoogleMobileAds.xcframework ] \
    || { echo "run scripts/fetch_ios_sdks.sh first" >&2; exit 1; }
  xcodebuild -quiet -project "$OUT/ios-internal/InternalTestApp/InternalTestApp.xcodeproj" -scheme InternalTestApp \
    -configuration Debug -destination 'generic/platform=iOS Simulator' -derivedDataPath "$OUT/ios-internal-dd" \
    ${XCODEBUILD_ARGS:-} build-for-testing
  echo "built $OUT/ios-internal-dd/Build/Products/Debug-iphonesimulator/InternalTestApp.app"
}

build_objc() {
  local sim=ios-arm64_x86_64-simulator dd=$OUT/objc-dd ima app=$OUT/objc/PrebidDemo/PrebidDemoObjectiveC
  [ -d core/build/XCFrameworks/release/PrebidMobileKMP.xcframework ] \
    || { echo "build the XCFramework first: ./gradlew :prebid-mobile-kmp:assemblePrebidMobileKMPReleaseXCFramework" >&2; exit 1; }
  [ -d third_party/ios-sdks/gma/GoogleMobileAds.xcframework ] || { echo "run scripts/fetch_ios_sdks.sh first" >&2; exit 1; }
  ima=$(find "$OUT/ios-dd/SourcePackages/artifacts" -path "*/GoogleInteractiveMediaAds.xcframework/$sim" -maxdepth 4 2>/dev/null | head -1)
  [ -n "$ima" ] || { echo "run scripts/prebid_demos.sh ios build first: it resolves Google IMA" >&2; exit 1; }
  xcodebuild -quiet -scheme PrebidMobileKMP-Package -destination 'generic/platform=iOS Simulator' -derivedDataPath "$dd" \
    ${XCODEBUILD_ARGS:-} build
  # The modules an Objective-C target of the app's own would import: the package's Swift targets, through the module
  # maps xcodebuild generated for them, and the frameworks beside them.
  local maps=$dd/Build/Intermediates.noindex/GeneratedModuleMaps-iphonesimulator sdk args=() failed=0
  sdk=$(xcrun --sdk iphonesimulator --show-sdk-path)
  args=(-fsyntax-only -x objective-c -target arm64-apple-ios15.0-simulator -isysroot "$sdk" -fobjc-arc -fmodules
    -fmodules-cache-path="$dd/clang-modules" -Werror=incompatible-pointer-types
    -F "core/build/XCFrameworks/release/PrebidMobileKMP.xcframework/$sim" -F "third_party/omsdk/ios/OMSDK_Prebidorg.xcframework/$sim"
    -F "third_party/ios-sdks/gma/GoogleMobileAds.xcframework/$sim" -F "third_party/ios-sdks/applovin/AppLovinSDK.xcframework/$sim"
    -F "$ima" -I "$maps")
  for module in PrebidMobile PrebidMobileGAMEventHandlers PrebidMobileAdMobAdapters PrebidMobileMAXAdapters; do
    args+=(-fmodule-map-file="$maps/$module.modulemap")
  done
  while IFS= read -r dir; do args+=(-I "$dir"); done < <(find "$app" -type d)
  while IFS= read -r file; do
    xcrun -sdk iphonesimulator clang "${args[@]}" "$file" || failed=$((failed + 1))
  done < <(find "$app" -name '*.m' | sort)
  [ "$failed" -eq 0 ] || { echo "$failed Objective-C files did not compile" >&2; exit 1; }
  echo "compiled $(find "$app" -name '*.m' | wc -l | tr -d ' ') Objective-C files of $app"
}

for step in "${STEPS[@]}"; do
  case "$PLATFORM:$step" in
    android:setup|nextgen:setup|internal:setup) setup_android ;;
    ios:setup|objc:setup) setup_ios ;;
    android:native|nextgen:native|internal:native) setup_android no ;;
    ios:native|objc:native) setup_ios no ;;
    ios-internal:setup) setup_ios_internal ;;
    ios-internal:native) setup_ios_internal no ;;
    *:scan) scan ;;
    android:build|nextgen:build|internal:build) build_android ;;
    ios:build) build_ios ;;
    objc:build) build_objc ;;
    ios-internal:build) build_ios_internal ;;
    *) echo "unknown platform or step: $PLATFORM $step" >&2; exit 2 ;;
  esac
done
