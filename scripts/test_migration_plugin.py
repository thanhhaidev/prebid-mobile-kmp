#!/usr/bin/env python3
"""Tests the prebid-kmp-migration plugin's scanner on a small app written against the native SDKs.

Run: python3 scripts/test_migration_plugin.py
"""
import json
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SCANNER = ROOT / "plugins/prebid-kmp-migration/skills/migrate-to-prebid-kmp/scripts/scan_prebid_usage.py"

APP = {
    "android/app/build.gradle": """
dependencies {
    implementation "org.prebid:prebid-mobile-sdk:3.5.0"
    implementation 'org.prebid:prebid-mobile-sdk-gam-event-handlers:3.5.0'
    implementation "org.prebid:prebid-mobile-sdk-next-gen-event-handlers:3.5.0"
    // implementation "org.prebid:prebid-mobile-sdk-max-adapters:3.5.0"
}
""",
    "android/app/src/main/java/com/example/ads/Ads.java": """
package com.example.ads;

import org.prebid.mobile.BannerAdUnit;
import org.prebid.mobile.Signals;
import org.prebid.mobile.VisibilityMonitor;
import org.prebid.mobile.api.rendering.BannerView;
import org.prebid.mobile.rendering.interstitial.rewarded.Reward;
import com.example.ads.internal.Helper;

class Ads {
    void load(BannerAdUnit unit) {
        unit.getConfiguration();
        Signals.Api api = new Signals.Api(7);
        Signals.Api known = Signals.Api.VPAID_1;
    }
}
""",
    "android/app/src/main/java/org/prebid/mobile/myapp/Screen.kt": """
package org.prebid.mobile.myapp

import org.prebid.mobile.myapp.R
import org.prebid.mobile.NativeEventTracker.EVENT_TRACKING_METHOD
import org.prebid.mobile.rendering.utils.ntv.NativeAdProvider
import org.prebid.mobile.BannerAdUnit
import org.prebid.mobile.NativeDataAsset

fun setUp(unit: BannerAdUnit, data: NativeDataAsset) {
    val methods = listOf(EVENT_TRACKING_METHOD.IMAGE)
    data.dataType = NativeDataAsset.DATA_TYPE.SPONSORED
    unit.setAutoRefreshInterval(30)
    unit.autoRefreshInterval = 30
    android.view.View(null).setOnClickListener(null)
    val context = NativeAdUnit.CONTEXT_TYPE.SOCIAL_CENTRIC
}
""",
    "android/app/src/main/java/com/example/ads/Wild.kt": """
package com.example.ads

import org.prebid.mobile.*

fun monitor() = VisibilityMonitor()
""",
    "ios/Podfile": """
target 'App' do
  pod 'PrebidMobile', '3.4.1'
  # pod 'PrebidMobileMAXAdapters'
end
""",
    "ios/App/Ads.swift": """
import PrebidMobile

final class Ads {
    func setUp(banner: BannerView) {
        Prebid.shared.readsCachedLocationOnStart = true
        let config: NativeMarkupRequestObject? = nil
        banner.willPresentModal()
    }
}
""",
    "ios/App/Native.swift": """
@preconcurrency import PrebidMobile
@preconcurrency import GoogleMobileAds

final class NativeScreen {
    // ImageHelper in a comment is not reported
    var interstitial: InterstitialAd?
    func show(_ url: String) {
        print("ImageHelper")
        ImageHelper.downloadImageAsync(url) { _ in }
    }
}
""",
    "ios/App/Helpers.swift": """
import PrebidMobile
// The app's own helper, under the native SDK's name: not reported.
enum Log { static func error(_ message: String) { print(message) } }
func fail() { Log.error("failed") }
""",
    "ios/App/Other.swift": """
import UIKit
// Not a Prebid file: NativeMarkupRequestObject here is not reported.
let name = "NativeMarkupRequestObject"
""",
}


# An app on an older native release, with a version catalog, the Swift package and an Xcode project.
APP_SPM = {
    "android/gradle/libs.versions.toml": """
[versions]
prebid = "3.3.0"
android-minSdk = "21"
gma = "24.0.0"

[libraries]
prebid-sdk = { module = "org.prebid:prebid-mobile-sdk", version.ref = "prebid" }
prebid-gam = { group = "org.prebid", name = "prebid-mobile-sdk-gam-event-handlers", version.ref = "prebid" }
gma = { module = "com.google.android.gms:play-services-ads", version.ref = "gma" }
""",
    "android/app/build.gradle.kts": """
android {
    defaultConfig {
        minSdk = 22
        targetSdk = 35
    }
}
dependencies { implementation(libs.prebid.sdk) }
""",
    "ios/Package.swift": """
// swift-tools-version:5.9
import PackageDescription
let package = Package(
    name: "App",
    platforms: [.iOS(.v13)],
    dependencies: [
        .package(url: "https://github.com/prebid/prebid-mobile-ios-sdk", from: "3.5.0"),
        .package(url: "https://github.com/prebid/prebid-mobile-ios-adapters.git", from: "3.5.0"),
    ],
    targets: [.target(name: "App", dependencies: [
        .product(name: "PrebidMobile", package: "prebid-mobile-ios-sdk"),
        .product(name: "PrebidMobileAdMobAdapters", package: "prebid-mobile-ios-adapters"),
    ])]
)
""",
    "ios/App.xcodeproj/project.pbxproj": """
		AA /* XCRemoteSwiftPackageReference "prebid-mobile-ios-sdk" */ = {
			isa = XCRemoteSwiftPackageReference;
			repositoryURL = "https://github.com/prebid/prebid-mobile-ios-sdk";
			requirement = {
				kind = upToNextMajorVersion;
				minimumVersion = 3.4.0;
			};
		};
		BB /* PrebidMobileAdMobAdapters */ = {
			isa = XCSwiftPackageProductDependency;
			productName = PrebidMobileAdMobAdapters;
		};
				IPHONEOS_DEPLOYMENT_TARGET = 14.0;
				IPHONEOS_DEPLOYMENT_TARGET = 16.0;
		CC /* XCRemoteSwiftPackageReference "prebid-mobile-ios-adapters" */ = {
			isa = XCRemoteSwiftPackageReference;
			repositoryURL = "https://github.com/prebid/prebid-mobile-ios-adapters.git";
			requirement = {
				branch = main;
				kind = branch;
			};
		};
""",
    "ios/App.xcodeproj/project.xcworkspace/xcshareddata/swiftpm/Package.resolved": """
{ "pins" : [ { "identity" : "prebid-mobile-ios-sdk", "kind" : "remoteSourceControl",
    "location" : "https://github.com/prebid/prebid-mobile-ios-sdk", "state" : { "version" : "3.4.0" } } ] }
""",
    "ios/Podfile": """
platform :ios, '12.0'
target 'App' do
  pod 'Google-Mobile-Ads-SDK'
end
""",
    "ios/App/Ads.swift": """
import PrebidMobile
import PrebidMobileAdMobAdapters
""",
}


def scan(app):
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        for path, text in app.items():
            (root / path).parent.mkdir(parents=True, exist_ok=True)
            (root / path).write_text(text)
        out = subprocess.run([sys.executable, str(SCANNER), str(root), "--json"], capture_output=True, text=True, check=True)
        markdown = subprocess.run([sys.executable, str(SCANNER), str(root)], capture_output=True, text=True, check=True).stdout
        return json.loads(out.stdout), markdown


def check(condition, message):
    if not condition:
        print("FAIL:", message)
        check.failed += 1
    else:
        print("ok:", message)


check.failed = 0


def main():
    report, markdown = scan(APP)

    deps = [d["code"] for d in report["dependencies"]]
    imports = {d["code"]: d["replace_with"] for d in report["imports_to_rewrite"]}
    names = {}
    for row in report["names_to_change"]:
        names.setdefault(row["name"], []).append(row)

    check(len(deps) == 4, f"four live dependencies, commented ones skipped: {deps}")
    check(any("prebid-mobile-kmp-next-gen-event-handlers:" in d["replace_with"] for d in report["dependencies"]
              if "next-gen" in d["code"]), "the Next-Gen event handlers map to prebid-mobile-kmp-next-gen-event-handlers")
    check(any("prebid-mobile-kmp" in d["replace_with"] for d in report["dependencies"]), "the core SDK maps to prebid-mobile-kmp")
    check(any("Swift package" in d["replace_with"] for d in report["dependencies"] if "pod" in d["code"]), "the pod maps to the Swift package")

    check(imports.get("import org.prebid.mobile.rendering.interstitial.rewarded.Reward;") == "import org.prebid.mobile.Reward",
          "Reward's import moves to org.prebid.mobile")
    check("import org.prebid.mobile.api.rendering.BannerView;" not in imports, "an import KMP keeps is left alone")
    check(not any("myapp" in c or "com.example" in c for c in imports), "the app's own packages are left alone")

    check("VisibilityMonitor" in names, "VisibilityMonitor, which KMP doesn't have, is reported")
    check(any(r["at"].endswith("Wild.kt:6") for r in names.get("VisibilityMonitor", [])),
          "a type KMP lacks, used through a wildcard import, is reported")
    check("Signals" not in names, "Signals, which KMP has, is not reported")
    check("Signals.Api.Api" not in names and "Signals.Api.VPAID_1" not in names,
          "neither the Signals.Api constructor nor its constants, which KMP has, are reported")
    check(any(r["at"].endswith("Ads.java:13") for r in names.get("BannerAdUnit.getConfiguration", [])),
          "a member KMP lacks is reported")
    check(imports.get("import org.prebid.mobile.NativeEventTracker.EVENT_TRACKING_METHOD")
          == "import org.prebid.mobile.NativeEventTracker.TrackingMethod", "a renamed nested class's import gets its new name")
    renamed = {r["at"].rsplit(":", 1)[1]: r for r in names.get("NativeEventTracker.EVENT_TRACKING_METHOD", [])}
    check(list(renamed) == ["11"], "a renamed nested class used by its imported simple name is reported")
    check(any(r["at"].endswith("Screen.kt:12") and "DataType" in r["instead"] for r in names.get("NativeDataAsset.DATA_TYPE", [])),
          "a renamed nested class used through its outer class is reported")
    check(any(r["at"].endswith("Screen.kt:16") and "import org.prebid.mobile.NativeParameters" in r["instead"]
              for r in names.get("NativeAdUnit.CONTEXT_TYPE", [])),
          "a nested class another class holds in KMP names the import it needs")
    setters = [r["at"] for rows in names.values() for r in rows if r["name"].startswith("set")]
    check(setters == ["android/app/src/main/java/org/prebid/mobile/myapp/Screen.kt:13"],
          f"only the Kotlin call of a KMP property's setter is reported: {setters}")
    check("PrebidMediation.nativeAd" in names.get("NativeAdProvider", [{}])[0].get("instead", ""),
          "an internal class the guide names gets the guide's replacement")
    check(not any(n.startswith("R") and len(n) == 1 for n in names), "the app's R class is not reported")

    check(any(r["at"].endswith("Ads.swift:6") for r in names.get("Prebid.readsCachedLocationOnStart", [])),
          "an iOS member KMP lacks is reported")
    check(any(r["at"].endswith("Ads.swift:7") for r in names.get("NativeMarkupRequestObject", [])),
          "an iOS type KMP lacks is reported")
    check(any(r["at"].endswith("Ads.swift:8") for r in names.get("BannerView.willPresentModal", [])),
          "an iOS delegate method KMP lacks is reported")
    check(not any("Other.swift" in r["at"] for rows in names.values() for r in rows), "files without import PrebidMobile are skipped")
    check(report["files_using_prebid"]["ios"] == ["ios/App/Ads.swift", "ios/App/Helpers.swift", "ios/App/Native.swift"],
          "only Prebid files are counted")
    check("Log" not in names, "a native name the app declares itself is not reported")
    check([r["at"] for r in names.get("ImageHelper", [])] == ["ios/App/Native.swift:10"],
          "a type the native SDK leaves out of its reference is reported in code, not in comments or strings")
    check("InterstitialAd" not in names, "a name Google Mobile Ads also declares is not reported in a file that imports it")

    check("## Dependencies to replace (4)" in markdown, "the Markdown report has the dependency table")
    check([r["at"] for r in report["requirements"]] == ["ios/Podfile:3"] and "3.4.1 to 3.5.0" in report["requirements"][0]["fix"],
          f"the only requirement is the pod's older native version: {report['requirements']}")

    report, _ = scan({"app/build.gradle": """
dependencies {
    implementation "org.prebid:prebid-mobile-sdk:3.4.1"
    implementation "org.prebid:prebid-mobile-sdk-gam-event-handlers:3.4.1"
}
"""})
    check([r["at"] for r in report["requirements"]] == ["app/build.gradle:3"],
          f"the native version is one requirement per file, not one per artifact: {report['requirements']}")

    req = json.loads((SCANNER.parent.parent / "reference/api-map.json").read_text())["requirements"]
    version = req["kmp_version"]
    report, markdown = scan(APP_SPM)
    deps = {d["at"].split("/")[-1]: d for d in report["dependencies"]}
    fixes = {d["at"]: d["replace_with"] for d in report["dependencies"]}
    needs = {r["at"]: r["fix"] for r in report["requirements"]}

    def fix_at(suffix):
        return next((v for k, v in fixes.items() if k.endswith(suffix)), "")

    def need_at(suffix):
        return next((v for k, v in needs.items() if k.endswith(suffix)), "")

    check(f'prebid = "{version}"' in fix_at("libs.versions.toml:3"), "the catalog's Prebid version entry goes to the KMP version")
    check("gam-event-handlers" in fix_at("libs.versions.toml:9") and fix_at("libs.versions.toml:10") == "",
          "catalog libraries map to the KMP artifacts; other libraries are left alone")
    check("minSdk 24" in need_at("libs.versions.toml:4") and "minSdk 24" in need_at("app/build.gradle.kts:4"),
          "minSdk below what the GAM module needs is reported, in the catalog and the build file")
    check(not any("targetSdk" in r["code"] for r in report["requirements"]), "targetSdk is not a minSdk")
    check("3.3.0" in need_at("libs.versions.toml:3"), "an app on an older native release is told to read the notes up to the matched one")
    check(f'from: "{version}"' in fix_at("Package.swift:8") and "thanhhaidev/prebid-mobile-kmp" in fix_at("Package.swift:9"),
          "both native packages become the KMP package at the KMP version")
    check('package: "prebid-mobile-kmp"' in fix_at("Package.swift:12") and 'package: "prebid-mobile-kmp"' in fix_at("Package.swift:13"),
          "product references name the KMP package")
    check(f"iOS {req['ios']['deployment_target']}" in need_at("Package.swift:6"), "a Swift package platform below iOS 15 is reported")
    check("repositoryURL" in fix_at("project.pbxproj:4") and f"minimumVersion = {version};" in fix_at("project.pbxproj:7"),
          "the Xcode project's package reference and its version requirement are both rewritten")
    check(need_at("project.pbxproj:14") and not need_at("project.pbxproj:15"), "only deployment targets below the minimum are reported")
    check(f"minimumVersion = {version}" in fix_at("project.pbxproj:20"), "a branch requirement becomes a KMP release")
    check("delete this pin" in fix_at("Package.resolved:3"), "the resolved pin of the native package is to be deleted")
    check("12.0" in [r["code"] for r in report["requirements"] if r["at"].endswith("Podfile:2")][0], "the Podfile platform is reported")
    check("Swift package" in need_at("Podfile:4"), "Google Mobile Ads from CocoaPods, next to the KMP adapters, is reported")
    check("## Requirements to meet" in markdown, "the Markdown report has the requirements table")

    print("failed:", check.failed)
    sys.exit(1 if check.failed else 0)


if __name__ == "__main__":
    main()
