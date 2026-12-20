#!/usr/bin/env python3
"""Lists what an app must change to move from the native Prebid Mobile SDKs to Prebid Mobile KMP.

Usage: scan_prebid_usage.py APP_ROOT [--json]

Reads the app's sources (Kotlin, Java, Swift, Objective-C) and build files (Gradle, version catalogs, Podfile,
Package.swift, Xcode projects) and reports, with file and line:
  - dependencies on the native SDKs, and what replaces them (with the version entries and Swift package pins);
  - requirements the app must meet: minSdk, iOS deployment target, ad SDKs linked twice, the native version it uses;
  - Android imports whose package differs in KMP;
  - native names KMP doesn't have or spells differently, with what to write instead (reference/api-map.json);
  - Kotlin calls of a native Java setter that is a Kotlin property in KMP.
Names are matched as text, so a finding is a place to look at; the compiler has the last word.
"""
import json
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
API = json.loads((HERE.parent / "reference/api-map.json").read_text())
SKIP_DIRS = {".git", ".gradle", ".idea", "build", "Pods", "DerivedData", "node_modules", ".build", "Carthage", ".swiftpm"}
ANDROID_SOURCES = {".kt", ".kts", ".java"}
IOS_SOURCES = {".swift", ".m", ".mm", ".h"}
GRADLE = {".gradle", ".kts", ".toml"}

REQ = API["requirements"]
# Type names Google Mobile Ads 12+ declares as well as the native Prebid SDK.
GMA_NAMES = {"AdFormat", "AdSize", "BannerView", "InitializationStatus", "InterstitialAd", "NativeAd", "NativeAdDelegate",
             "RewardedAd"}
VERSION = REQ["kmp_version"]
MATCHED = REQ["prebid_mobile_version"]
# The KMP artifact for each native one: the same name with `kmp` for `sdk`, group io.github.thanhhaidev
# (Maven Central; before the first release, mavenLocal or the Gradle project of the same name, see installation.md).
KMP = "io.github.thanhhaidev:prebid-mobile-kmp"
ANDROID_ARTIFACTS = {
    "prebid-mobile-sdk-core": f"{KMP}:{VERSION}",
    "prebid-mobile-sdk-open-measurement": "nothing: the OM SDK is inside the prebid-mobile-kmp AAR",
    "prebid-mobile-sdk-gam-event-handlers": f"{KMP}-gam-event-handlers:{VERSION}",
    "prebid-mobile-sdk-admob-adapters": f"{KMP}-admob-adapters:{VERSION}",
    "prebid-mobile-sdk-max-adapters": f"{KMP}-max-adapters:{VERSION}",
    "prebid-mobile-sdk-next-gen-event-handlers": f"{KMP}-next-gen-event-handlers:{VERSION}",
    "prebid-mobile-sdk": f"{KMP}:{VERSION}",
}
# The native repository's own Gradle modules, for an app built beside it (as Prebid's demo apps are).
ANDROID_MODULES = {
    "PrebidMobile": ANDROID_ARTIFACTS["prebid-mobile-sdk"],
    "PrebidMobile-core": ANDROID_ARTIFACTS["prebid-mobile-sdk-core"],
    "PrebidMobile-gamEventHandlers": ANDROID_ARTIFACTS["prebid-mobile-sdk-gam-event-handlers"],
    "PrebidMobile-nextGenEventHandlers": ANDROID_ARTIFACTS["prebid-mobile-sdk-next-gen-event-handlers"],
    "PrebidMobile-admobAdapters": ANDROID_ARTIFACTS["prebid-mobile-sdk-admob-adapters"],
    "PrebidMobile-maxAdapters": ANDROID_ARTIFACTS["prebid-mobile-sdk-max-adapters"],
    "omsdk-android": ANDROID_ARTIFACTS["prebid-mobile-sdk-open-measurement"],
}
KMP_PACKAGE_URL = "https://github.com/thanhhaidev/prebid-mobile-kmp"
# One KMP package replaces the native core and adapters packages; the products keep their names.
IOS_PACKAGES = {
    "prebid-mobile-ios-sdk": "the Prebid Mobile KMP Swift package, product PrebidMobile",
    "prebid-mobile-ios-adapters": "the Prebid Mobile KMP Swift package, products PrebidMobileGAMEventHandlers / PrebidMobileAdMobAdapters / PrebidMobileMAXAdapters",
    "prebid-mobile-ios": "the Prebid Mobile KMP Swift package",
}
PACKAGE_DECLARATION = f'.package(url: "{KMP_PACKAGE_URL}", from: "{VERSION}"), once for the core and the adapters'
PODS = re.compile(r"""pod\s+['"](PrebidMobile\w*)['"]""")
VENDOR_PODS = {"Google-Mobile-Ads-SDK": "Google Mobile Ads", "AppLovinSDK": "AppLovin"}
IOS_ADAPTER_MODULES = ("PrebidMobileGAMEventHandlers", "PrebidMobileAdMobAdapters", "PrebidMobileMAXAdapters")


def version_key(text):
    """(3, 5, 0) for '3.5.0'; None for anything else (a variable, a range)."""
    m = re.fullmatch(r"v?(\d+)(?:\.(\d+))?(?:\.(\d+))?", text.strip())
    return tuple(int(x or 0) for x in m.groups()) if m else None


def files(root):
    for path in sorted(root.rglob("*")):
        if path.is_file() and not SKIP_DIRS.intersection(path.relative_to(root).parts[:-1]):
            yield path


def read(path):
    try:
        return path.read_text(errors="ignore")
    except OSError:
        return ""


RECEIVER = r"(\w+)\s*(?:\?|!!)?\s*\."


def member_patterns(native_type, member, kotlin):
    """`receiver.member` as written in Java/Swift, and a Java getter's property form in Kotlin (`getFoo()` -> `.foo`);
    group 1 is the receiver. A member named like its type is a constructor: `new Api(7)`, `Signals.Api(7)`."""
    if member == native_type.split(".")[-1]:
        return [re.compile(rf"()\b{re.escape(member)}\s*\(")]
    names = [member]
    m = re.match(r"(get|set|is)([A-Z]\w*)", member)
    if kotlin and m:
        names.append(m.group(2)[0].lower() + m.group(2)[1:])
    return [re.compile(rf"{RECEIVER}{re.escape(n)}\b") for n in names]


def declared_types(text):
    """Variable or parameter name -> the simple name of its declared type, read from declarations: Kotlin
    `val x: T`, `val x = T(...)`, `x: T` parameters, Swift `let x = T(`, Java `T x =`. Enough to tell a Prebid
    object from a GAM or MAX one when both have a method of the same name."""
    types = {}
    patterns = [
        r"\b(?:val|var|let)\s+(\w+)\s*:\s*([A-Z][\w.]*)",
        r"\b(?:val|var|let)\s+(\w+)\s*=\s*(?:new\s+)?([A-Z][\w.]*)\s*[(<]",
        r"[(,]\s*(\w+)\s*:\s*([A-Z][\w.]*)",
        r"\b([A-Z][\w.]*)(?:<[^>;=]*>)?\s+(\w+)\s*[=;,)]",
    ]
    for i, p in enumerate(patterns):
        for m in re.finditer(p, text):
            name, typ = (m.group(2), m.group(1)) if i == 3 else (m.group(1), m.group(2))
            types.setdefault(name, typ.split(".")[-1])
    return types


class Report:
    def __init__(self, root):
        self.root = root
        self.dependencies, self.imports, self.missing, self.requirements = [], [], [], []
        self.files_with_prebid = {"android": set(), "ios": set()}
        # Gathered from every build file, Prebid or not, and judged once the whole app is read.
        self.min_sdks, self.deployment_targets, self.vendor_pods, self.native_versions = [], [], [], []
        self.android_artifacts, self.ios_dependency, self.ios_adapters = set(), False, False

    def where(self, path, line_no):
        return f"{path.relative_to(self.root)}:{line_no}"

    def scan(self):
        # Types the app declares itself: a name it took over from the native SDK (its own `ImageHelper`) is its own now.
        self.app_types = set()
        for path in files(self.root):
            if path.suffix in IOS_SOURCES:
                self.app_types.update(re.findall(
                    r"^\s*(?:@\w+\s+)*(?:(?:public|internal|private|fileprivate|open|final)\s+)*"
                    r"(?:class|struct|enum|protocol|actor|typealias)\s+(\w+)|^@(?:interface|protocol)\s+(\w+)\b(?!\s*\()",
                    read(path), re.M))
        self.app_types = {name for pair in self.app_types for name in pair if name}
        for path in files(self.root):
            text = read(path)
            lines = text.splitlines()
            self.platform_minimums(path, lines)
            if "prebid" not in text.lower():
                continue
            if path.suffix in GRADLE or path.name.endswith(".gradle.kts"):
                self.gradle(path, lines)
            if path.name in ("Podfile", "Package.swift", "Package.resolved") or path.suffix == ".pbxproj":
                self.ios_dependencies(path, lines)
            if path.suffix in ANDROID_SOURCES and path.suffix != ".kts":
                self.android_source(path, text, lines)
            if path.suffix in IOS_SOURCES:
                self.ios_source(path, text, lines)
        self.judge_requirements()
        return self

    def platform_minimums(self, path, lines):
        """minSdk and iOS deployment target declarations, and ad SDK pods, wherever they are."""
        gradle = path.suffix in GRADLE or path.name.endswith(".gradle.kts")
        for no, line in enumerate(lines, 1):
            if line.lstrip().startswith(("//", "#")):
                continue
            if gradle:
                m = re.search(r"""\bminSdk(?:Version)?\b[\w-]*\s*(?:=\s*|\(\s*|\s+)["']?(\d+)""", line)
                if m:
                    self.min_sdks.append((self.where(path, no), line.strip(), int(m.group(1))))
            elif path.suffix == ".pbxproj":
                m = re.search(r"IPHONEOS_DEPLOYMENT_TARGET\s*=\s*\"?([\d.]+)", line)
                if m:
                    self.deployment_targets.append((self.where(path, no), line.strip(), m.group(1)))
            elif path.name == "Podfile":
                m = re.search(r"""platform\s+:ios\s*,\s*['"]([\d.]+)""", line)
                if m:
                    self.deployment_targets.append((self.where(path, no), line.strip(), m.group(1)))
                m = re.search(r"""pod\s+['"]([\w-]+)['"]""", line)
                if m and m.group(1) in VENDOR_PODS:
                    self.vendor_pods.append((self.where(path, no), line.strip(), m.group(1)))
            elif path.name == "Package.swift":
                m = re.search(r"""\.iOS\(\s*(?:\.v(\d+)(?:_(\d+))?|"([\d.]+)")""", line)
                if m:
                    version = m.group(3) or ".".join(x for x in m.group(1, 2) if x)
                    self.deployment_targets.append((self.where(path, no), line.strip(), version))

    def requirement(self, at, code, fix):
        self.requirements.append({"at": at, "code": code, "fix": fix})

    def judge_requirements(self):
        if self.android_artifacts:
            modules = {a.replace("prebid-mobile-sdk-", "") for a in self.android_artifacts}
            needed = max([REQ["android"]["min_sdk"]] + [v for m, v in REQ["android"]["min_sdk_by_module"].items() if m in modules])
            for at, code, value in self.min_sdks:
                if value < needed:
                    self.requirement(at, code, f"minSdk {needed} or more: Prebid Mobile KMP needs it (the native SDK allowed {value})")
        if self.ios_dependency or self.files_with_prebid["ios"]:
            needed = REQ["ios"]["deployment_target"]
            for at, code, value in self.deployment_targets:
                if version_key(value) and version_key(value) < version_key(needed):
                    self.requirement(at, code, f"iOS {needed} or later: the Prebid Mobile KMP Swift package needs it")
            if self.ios_adapters:
                for at, code, pod in self.vendor_pods:
                    self.requirement(at, code, f"move {VENDOR_PODS[pod]} to its Swift package: the KMP adapter products depend on it "
                                                "through Swift Package Manager, and the pod would link a second copy")
        seen = set()
        for at, code, version in self.native_versions:
            # One row per file and version, not one per artifact that repeats it.
            if (at.rsplit(":", 1)[0], version) in seen:
                continue
            seen.add((at.rsplit(":", 1)[0], version))
            key = version_key(version)
            if key and key < version_key(MATCHED):
                self.requirement(at, code, f"the app is on native {version}; Prebid Mobile KMP {VERSION} matches native {MATCHED}, and "
                                           f"this scan's name list is against {MATCHED}: also read the native release notes from "
                                           f"{version} to {MATCHED} for names removed or changed in between")
            elif key and key > version_key(MATCHED):
                self.requirement(at, code, f"the app is on native {version}, newer than {MATCHED}, which Prebid Mobile KMP {VERSION} "
                                           "matches: check that the app uses nothing added after it")

    def gradle(self, path, lines):
        version_refs = set()
        for no, line in enumerate(lines, 1):
            if line.lstrip().startswith(("//", "#", "*")):
                continue
            module = re.search(r"""project\(\s*['"]:([\w-]+)['"]""", line)
            if module and module.group(1) in ANDROID_MODULES:
                self.dependencies.append({"at": self.where(path, no), "code": line.strip(), "replace_with": ANDROID_MODULES[module.group(1)]})
                self.android_artifacts.add(next((a for a, r in ANDROID_ARTIFACTS.items() if r == ANDROID_MODULES[module.group(1)]), "prebid-mobile-sdk"))
                continue
            for artifact in sorted(ANDROID_ARTIFACTS, key=len, reverse=True):
                if re.search(rf"org\.prebid[\"':\s,=]+[^\n]*?\b{artifact}\b|\b{artifact}\b", line):
                    self.dependencies.append({"at": self.where(path, no), "code": line.strip(), "replace_with": ANDROID_ARTIFACTS[artifact]})
                    self.android_artifacts.add(artifact)
                    version = re.search(rf"{artifact}:([\w.\-]+)|version\s*=\s*[\"']([\w.\-]+)", line)
                    if version:
                        self.native_versions.append((self.where(path, no), line.strip(), version.group(1) or version.group(2)))
                    ref = re.search(r"""version\.ref\s*=\s*["']([\w.\-]+)""", line)
                    if ref:
                        version_refs.add(ref.group(1))
                    break
        # A version catalog: the [versions] entry the Prebid libraries point at.
        for no, line in enumerate(lines, 1):
            m = re.match(r"""\s*([\w.\-]+)\s*=\s*["']([\w.\-]+)["']""", line)
            if m and m.group(1) in version_refs:
                self.dependencies.append({"at": self.where(path, no), "code": line.strip(),
                                          "replace_with": f'{m.group(1)} = "{VERSION}" (Prebid Mobile KMP\'s own version), if only Prebid uses it'})
                self.native_versions.append((self.where(path, no), line.strip(), m.group(2)))

    def ios_dependencies(self, path, lines):
        prebid_reference = 0  # lines left in a pbxproj package reference to prebid's repository
        for no, line in enumerate(lines, 1):
            if line.lstrip().startswith(("//", "#")):
                continue
            code = line.strip()
            if path.suffix == ".pbxproj":
                if prebid_reference:
                    prebid_reference -= 1
                    m = re.search(r"\b(minimumVersion|version|branch|revision)\s*=\s*\"?([\w.\-/]+)", line)
                    if m:
                        if m.group(1) in ("branch", "revision"):
                            fix = (f"requirement = {{ kind = upToNextMajorVersion; minimumVersion = {VERSION}; }}: "
                                   "a release of the KMP package, not a branch or revision of the native one")
                        else:
                            fix = f"{m.group(1)} = {VERSION}; (Prebid Mobile KMP's own version)"
                            self.native_versions.append((self.where(path, no), code, m.group(2)))
                        self.dependencies.append({"at": self.where(path, no), "code": code, "replace_with": fix})
                        prebid_reference = 0
                    continue
                if re.search(r"productName\s*=\s*(" + "|".join(IOS_ADAPTER_MODULES) + r")\b", line):
                    self.ios_adapters = True
                if "repositoryURL" not in line:
                    continue
            if any(module in line for module in IOS_ADAPTER_MODULES) or "prebid-mobile-ios-adapters" in line:
                self.ios_adapters = True
            pod = PODS.search(line)
            if pod:
                self.ios_dependency = True
                version = re.search(r"""PrebidMobile\w*['"]\s*,\s*['"][~>= ]*([\d.]+)""", line)
                if version:
                    self.native_versions.append((self.where(path, no), code, version.group(1)))
                self.dependencies.append({"at": self.where(path, no), "code": code,
                                          "replace_with": f"the {pod.group(1)} product of the Prebid Mobile KMP Swift package (CocoaPods isn't supported)"})
                continue
            for package in sorted(IOS_PACKAGES, key=len, reverse=True):
                if not (f"/prebid/{package}" in line or f'"{package}"' in line):
                    continue
                self.ios_dependency = True
                at = self.where(path, no)
                if path.name == "Package.resolved":
                    fix = "delete this pin: the package resolves again with the KMP package"
                elif path.suffix == ".pbxproj":
                    fix = (f'repositoryURL = "{KMP_PACKAGE_URL}"; one package reference for the core and the adapters: point every '
                           "XCSwiftPackageProductDependency at it and delete the other reference")
                    prebid_reference = 6
                elif ".package(" in line:
                    fix = PACKAGE_DECLARATION
                    version = re.search(r"""(?:from|exact)\s*:\s*"([\d.]+)"|"([\d.]+)"\s*\.\.\.""", line)
                    if version:
                        self.native_versions.append((at, code, version.group(1) or version.group(2)))
                else:
                    fix = 'package: "prebid-mobile-kmp" (same product name)'
                self.dependencies.append({"at": at, "code": code, "replace_with": f"{fix}; {IOS_PACKAGES[package]}"})
                break

    def android_source(self, path, text, lines):
        api = API["android"]
        kotlin = path.suffix == ".kt"
        uses = False
        for no, line in enumerate(lines, 1):
            m = re.match(r"\s*import\s+(?:static\s+)?((?:org\.prebid\.mobile|com\.applovin\.mediation\.adapters)[\w.]*?)"
                         r"(?:\.(\*))?\s*;?\s*(?:as\s+\w+)?\s*$", line)
            if not m:
                continue
            if not self.sdk_package(m.group(1) if m.group(2) else self.split_import(m.group(1))[0]):
                continue  # the app's own code, in a package under org.prebid.mobile
            uses = True
            self.android_import(path, no, line.strip(), m.group(1), m.group(2) == "*")
        if uses:
            self.files_with_prebid["android"].add(str(path.relative_to(self.root)))
            self.members(path, lines, api, kotlin)
            self.renamed_usages(path, lines, api)
            if re.search(r"^\s*import\s+(?:org\.prebid\.mobile|com\.applovin\.mediation\.adapters)[\w.]*\.\*", text, re.M):
                self.wildcard_usages(path, text, lines, api)
            if kotlin:
                self.kotlin_setters(path, lines, api)

    @staticmethod
    def split_import(name):
        """package, class, nested names: the first capitalised segment is the class."""
        parts = name.split(".")
        idx = next((i for i, p in enumerate(parts) if p[:1].isupper()), len(parts) - 1)
        return ".".join(parts[:idx]), parts[idx], parts[idx + 1:]

    @staticmethod
    def code_lines(lines):
        for no, line in enumerate(lines, 1):
            stripped = line.lstrip()
            if stripped and not stripped.startswith(("import ", "package ", "//", "*", "/*")):
                yield no, line

    def renamed_usages(self, path, lines, api):
        """`NativeDataAsset.DATA_TYPE.SPONSORED`, and `EVENT_TRACKING_METHOD.IMAGE` after importing the nested type."""
        imported = set()
        for m in re.finditer(r"^\s*import\s+([\w.]+)", "\n".join(lines), re.M):
            _, cls, nested = self.split_import(m.group(1))
            imported.add(".".join([cls, *nested[:1]]))
        for native, kmp in api["renamed_types"].items():
            instead = f"`{kmp}` (the entries keep their names)"
            if kmp.split(".")[0] != native.split(".")[0]:
                # Another class holds it in KMP (NativeAdUnit.CONTEXT_TYPE → NativeParameters.ContextType).
                instead += f"; import org.prebid.mobile.{kmp.split('.')[0]}"
            patterns = [re.compile(rf"\b{re.escape(native)}\b")]
            if native in imported:
                patterns.append(re.compile(rf"(?<![\w.]){re.escape(native.split('.')[-1])}\b"))
            for no, line in self.code_lines(lines):
                if any(p.search(line) for p in patterns):
                    self.missing.append({"at": self.where(path, no), "code": line.strip(), "name": native,
                                         "instead": instead})

    def wildcard_usages(self, path, text, lines, api):
        """Types KMP lacks, used through `import org.prebid.mobile.*` rather than a named import."""
        for name, instead in api["missing_types"].items():
            if "." in name or re.search(rf"^\s*import\s+[\w.]+\.{name}\b", text, re.M):
                continue
            for no, line in self.code_lines(lines):
                if re.search(rf"(?<![\w.]){re.escape(name)}\b", line):
                    self.missing.append({"at": self.where(path, no), "code": line.strip(), "name": name, "instead": instead})

    def kotlin_setters(self, path, lines, api):
        """`adUnit.setAutoRefreshInterval(30)`: a Java setter of the native SDK, a Kotlin property in KMP."""
        # Case-insensitive: native `setContextSubType` is KMP's `contextSubtype`.
        props, funs = {p.lower(): p for p in api["kotlin"]["properties"]}, api["kotlin"]["functions"]
        classes = api["kmp_classes"]
        types = declared_types("\n".join(lines))
        for no, line in self.code_lines(lines):
            for m in re.finditer(rf"{RECEIVER}set([A-Z]\w*)\s*\(", line):
                receiver, prop = m.group(1), props.get(m.group(2).lower())
                owner = receiver if receiver in classes else types.get(receiver)
                if owner not in classes:
                    continue  # a GAM, MAX or app object: `adView.setAdSizes(...)`
                # A KMP function of that name on this class (`NativeAdUnit.setContextType`) is called as written.
                if prop and owner not in funs.get(f"set{m.group(2)}", []):
                    self.missing.append({"at": self.where(path, no), "code": line.strip(), "name": f"set{m.group(2)}",
                                         "instead": f"`.{prop} = …`: a Kotlin property in KMP, which Kotlin sets with property syntax"})

    def android_import(self, path, no, code, name, wildcard):
        api = API["android"]
        classes = api["kmp_classes"]
        parts = name.split(".")
        if wildcard:
            packages = {p for pkgs in classes.values() for p in pkgs}
            if self.sdk_package(name) and name not in packages:
                self.imports.append({"at": self.where(path, no), "code": code, "replace_with": "import org.prebid.mobile.*",
                                     "why": f"{name} has no classes in KMP"})
            return
        package, cls, nested = self.split_import(name)
        qualified_native = ".".join([cls, *nested[:1]]) if nested else cls
        if qualified_native in api["missing_types"] or cls in api["missing_types"]:
            key = qualified_native if qualified_native in api["missing_types"] else cls
            self.missing.append({"at": self.where(path, no), "code": code, "name": key, "instead": api["missing_types"][key]})
            return
        if qualified_native in api["renamed_types"]:
            target = api["renamed_types"][qualified_native]
            self.imports.append({"at": self.where(path, no), "code": code, "replace_with": f"import org.prebid.mobile.{target}",
                                 "why": f"{qualified_native} is {target} in KMP"})
            return
        if cls not in classes:
            self.missing.append({"at": self.where(path, no), "code": code, "name": cls, "instead": api["class_notes"].get(
                cls, "an internal class of the native SDK, not in the public API of Prebid Mobile KMP: see reference/migration-guide.md")})
            return
        if package not in classes[cls]:
            target = "org.prebid.mobile" if "org.prebid.mobile" in classes[cls] else classes[cls][0]
            rest = ".".join([cls, *nested])
            self.imports.append({"at": self.where(path, no), "code": code, "replace_with": f"import {target}.{rest}",
                                 "why": f"{cls} is in {target}"})

    @staticmethod
    def sdk_package(package):
        api = API["android"]
        return package in api["native_packages"] or any(package in pkgs for pkgs in api["kmp_classes"].values())

    def ios_source(self, path, text, lines):
        if not re.search(r"^\s*(?:@\w+\s+)*(?:import|@import)\s+PrebidMobile\w*|#import\s+<PrebidMobile", text, re.M):
            return
        if re.search(r"^\s*(?:@\w+\s+)*(?:import|@import)\s+(?:" + "|".join(IOS_ADAPTER_MODULES) + r")\b", text, re.M):
            self.ios_adapters = True
        self.files_with_prebid["ios"].add(str(path.relative_to(self.root)))
        api = API["ios"]
        imports_gma = re.search(r"^\s*(?:@\w+\s+)*import\s+GoogleMobileAds\b", text, re.M)
        for no, line in self.code_lines(lines):
            code = re.sub(r'"(?:\\.|[^"\\])*"', '""', line.split("//")[0])
            for name, instead in api["missing_types"].items():
                if name in self.app_types:
                    continue
                # Google Mobile Ads declares some of the same names: in its files, only `PrebidMobile.Name` is Prebid's.
                pattern = rf"\bPrebidMobile\.{re.escape(name)}\b" if imports_gma and name in GMA_NAMES else rf"\b{re.escape(name)}\b"
                if re.search(pattern, code):
                    self.missing.append({"at": self.where(path, no), "code": line.strip(), "name": name, "instead": instead})
            # The native SDK has no `AdSize`, so in a file that imports Google Mobile Ads the bare name was Google's;
            # KMP declares one too, which makes it ambiguous.
            if imports_gma and re.search(r"(?<![.\w])AdSize\b", code) and "AdSize" not in self.app_types:
                self.missing.append({"at": self.where(path, no), "code": line.strip(), "name": "AdSize",
                                     "instead": "`GoogleMobileAds.AdSize`: KMP also declares `AdSize` (Prebid's is "
                                                "`PrebidMobile.AdSize`); see reference/migration-guide.md"})
        self.members(path, lines, api, kotlin=False)

    def members(self, path, lines, api, kotlin):
        text = "\n".join(lines)
        types = declared_types(text)
        for native_type, members in api["missing_members"].items():
            simple = native_type.split(".")[-1]
            if not re.search(rf"\b{re.escape(simple)}\b", text):
                continue
            # A call on the type itself or on a variable declared with it; Swift's `.shared` reaches the type too.
            receivers = {simple, "shared"} | {name for name, typ in types.items() if typ == simple}
            for member, instead in members.items():
                patterns = member_patterns(native_type, member, kotlin)
                for no, line in self.code_lines(lines):
                    if any(not m.group(1) or m.group(1) in receivers for p in patterns for m in p.finditer(line)):
                        self.missing.append({"at": self.where(path, no), "code": line.strip(),
                                             "name": f"{native_type}.{member}", "instead": instead})

    def as_dict(self):
        return {
            "app": str(self.root),
            "files_using_prebid": {k: sorted(v) for k, v in self.files_with_prebid.items()},
            "dependencies": self.dependencies,
            "requirements": self.requirements,
            "imports_to_rewrite": self.imports,
            "names_to_change": self.missing,
        }

    def markdown(self):
        d = self.as_dict()
        out = [f"# Prebid Mobile KMP migration scan: {self.root.name}", ""]
        out.append(f"Files using Prebid: {len(d['files_using_prebid']['android'])} Android, {len(d['files_using_prebid']['ios'])} iOS. "
                   f"Findings: {len(self.dependencies)} dependencies, {len(self.requirements)} requirements, {len(self.imports)} imports, "
                   f"{len(self.missing)} names.")
        out.append("")

        def table(title, rows, cols):
            out.extend([f"## {title} ({len(rows)})", ""])
            if not rows:
                out.extend(["None.", ""])
                return
            out.append("| " + " | ".join(c for c, _ in cols) + " |")
            out.append("|" + " --- |" * len(cols))
            for r in rows:
                out.append("| " + " | ".join(str(r[k]).replace("|", "\\|") for _, k in cols) + " |")
            out.append("")

        table("Dependencies to replace", self.dependencies, [("Where", "at"), ("Now", "code"), ("Replace with", "replace_with")])
        table("Requirements to meet", self.requirements, [("Where", "at"), ("Now", "code"), ("Change", "fix")])
        table("Android imports to rewrite", self.imports, [("Where", "at"), ("Now", "code"), ("Replace with", "replace_with")])
        table("Native names without the same name in KMP", self.missing, [("Where", "at"), ("Name", "name"), ("Code", "code"), ("Instead", "instead")])
        return "\n".join(out)


def main(argv):
    args = [a for a in argv if not a.startswith("--")]
    if len(args) != 1:
        sys.exit(__doc__)
    root = Path(args[0]).resolve()
    if not root.is_dir():
        sys.exit(f"Not a directory: {root}")
    report = Report(root).scan()
    print(json.dumps(report.as_dict(), indent=1) if "--json" in argv else report.markdown())


if __name__ == "__main__":
    main(sys.argv[1:])
