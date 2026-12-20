---
name: migrate-to-prebid-kmp
description: Moves an Android or iOS app from Prebid's native SDKs (prebid-mobile-android, prebid-mobile-ios) to Prebid Mobile KMP. Use when replacing a native Prebid SDK in an app, or asking what a native Prebid name becomes in KMP.
---

# Migrate an app to Prebid Mobile KMP

Prebid Mobile KMP keeps most native names: on Android they are members of the same classes, on iOS the `PrebidMobile` Swift module gives them. A migration is therefore mostly a dependency swap plus a short list of names, and that list is computed, not guessed: `scripts/scan_prebid_usage.py` reads the app and reports each place to change, from `reference/api-map.json` (generated from the SDK's compiled API and its migration guide).

Paths below are relative to this skill's base directory.

## Steps

1. **Scan.** Run `python3 scripts/scan_prebid_usage.py <app root>` (add `--json` for machine-readable output). It lists, with file and line: dependencies to replace, requirements the app must meet, Android imports whose package differs, and native names KMP doesn't have, each with what to write instead. Done when you have the report and know which platforms the app has.

2. **Swap the dependencies and meet the requirements.** Apply every row of *Dependencies to replace* and *Requirements to meet*; `reference/installation.md` has the full setup.
   - Android: the artifacts are `io.github.thanhhaidev:prebid-mobile-kmp*` on Maven Central (`mavenCentral()` among the repositories). Before the first release is published, `./gradlew publishToMavenLocal` in a Prebid Mobile KMP checkout and `mavenLocal()` instead. The OM SDK artifact goes away: it is inside the AAR.
   - iOS: one Swift package, `https://github.com/thanhhaidev/prebid-mobile-kmp`, replaces both native packages (`prebid-mobile-ios-sdk` and `prebid-mobile-ios-adapters`) and every `PrebidMobile*` pod; the products keep their names. In a `Package.swift`, declare it once and name it `prebid-mobile-kmp` in each `.product`. In an Xcode project, edit `project.pbxproj`: keep one `XCRemoteSwiftPackageReference`, set its `repositoryURL` and its requirement to the KMP version as the rows say, point every `XCSwiftPackageProductDependency` of a Prebid product at it, delete the other reference and its entry in the project's `packageReferences`, and delete the Prebid pins from `Package.resolved`.
   - iOS, before the first release is tagged: build the checkout's XCFramework and run its `scripts/fetch_ios_sdks.sh` (`reference/installation.md`, *From source*), then reference the checkout instead of the URL: an `XCLocalSwiftPackageReference` with `relativePath` to the checkout, listed in `packageReferences` and in a `/* Begin XCLocalSwiftPackageReference section */`, with every Prebid product dependency's `package` pointing at it. Product dependencies with no `package` (`GoogleMobileAds`, `AppLovinSDK`) resolve by name: the checkout's package vends both.
   - iOS, nothing to add: through the Swift package Xcode embeds `OMSDK_Prebidorg.framework` and links the adapter classes AdMob and MAX look up by name. Add no *Embed & Sign* entry and no `-ObjC` for them.
   - A requirement row names the line to change: raise `minSdk` or the iOS deployment target as it says, and move Google Mobile Ads or AppLovin from CocoaPods to their Swift packages when the app uses the KMP adapters. A row about the native version the app is on is a reading task: when the app is on an older native release, look through the native release notes up to the version the row names for names that changed in between, then carry on.

   Done when no native Prebid artifact, pod, package or pin remains in the build files and every requirement row is met or, for the native-version row, read.

3. **Rewrite the imports.** Apply each row of *Android imports to rewrite* as given. Done when that table is empty on a re-scan.

4. **Change the names.** For each row of *Native names without the same name in KMP*, write what *Instead* says. A row named `setX` is a Kotlin call of a native Java setter that KMP has as a Kotlin property: write `receiver.prop = value` with the property name *Instead* gives (its case can differ from the setter's: `setContextSubType` → `contextSubtype`), keeping a multi-line argument whole. When *Instead* reads "not in the public API" or "No equivalent", the class was the native SDK's internal one: find what the app used it for in `reference/migration-guide.md`, then in the KMP public API (`org.prebid.mobile` on Android, `PrebidMobile` on iOS), and rewrite the code for that purpose. A name with no equivalent anywhere stays a finding to report to the user, with the file and line, rather than code to invent. Done when every row is changed or reported.

5. **Check behavior.** Read `reference/platform-differences.md` and match each row against the app: a row matters when the app depends on the native behavior it lists (for example, handling `NO_BIDS` vs `SUCCESS` on Android, or a second fetch while one runs). Change the app's code or tell the user, row by row. Done when every row has been checked against the app.

6. **Build.** Compile each platform the app has. Text matching misses some names (a Kotlin property used without its getter, a name passed through a variable), so the compiler is the final list: fix each error with step 4's lookup. The Kotlin errors that are left take these fixes:
   - `Unresolved reference 'setX'` or `'getX'` on a Prebid object: property syntax, with the KMP property whose name matches ignoring case.
   - `Argument type mismatch: actual type is 'T?', but 'T' was expected` on a Prebid call: the native Java parameter took null silently; pass a non-null value (`?.let { }` or a check), not `!!` on something that can be null.
   - A `when` over `ResultCode` or `InitializationStatus` with no `else`: add an `else` branch, because KMP adds `PREVIOUS_FETCH_NOT_COMPLETED` and `SERVER_STATUS_SKIPPED`.
   - Swift, `value of type … has no member 'title'` (or `adSizes`, `adSize`…) in a file that imports `PrebidMobileKMP` alone: import `PrebidMobile`, which gives the native type; the Kotlin member is `__title`.
   - Objective-C, a type error on `reward.count`: it is an `int32_t` in KMP, so write `(double)reward.count` where the code called `doubleValue`. A plugin renderer in Objective-C: rewrite it to the KMP plugin API (`reference/migration-guide.md`, *Objective-C*).

   Done when the app builds on every platform and a re-scan shows no findings except the ones step 4 reported.

## Report

Tell the user what changed (counts per table, requirements included: a raised minSdk or deployment target drops older devices), the findings left for them with file and line, the behavior differences that apply to the app, and that ads were not checked at runtime unless you ran the app against a Prebid Server.
