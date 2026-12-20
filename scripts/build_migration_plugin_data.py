#!/usr/bin/env python3
"""Regenerates the reference data of the prebid-kmp-migration Claude Code plugin from this repository.

Sources (the single sources of truth; the plugin only carries copies):
  - benchmarks/results/api-coverage-{android,ios}.json: native names KMP lacks (scripts/api_coverage.py)
  - website/docs/migration.mdx: what to write instead, per name ("Names that change" tables)
  - website/docs/{migration,platform-differences,installation}.mdx: copied as Markdown for the skill
  - the Kotlin sources: the package of every public Android class, for import rewrites
  - gradle.properties, gradle/libs.versions.toml, the adapters' build files, Package.swift: versions and minimums

Run after changing the public API or those pages:  python3 scripts/build_migration_plugin_data.py
"""
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SKILL = ROOT / "plugins/prebid-kmp-migration/skills/migrate-to-prebid-kmp"
DOCS = ROOT / "website/docs"
KOTLIN_SOURCES = [
    ROOT / "core/src/commonMain/kotlin",
    ROOT / "core/src/androidMain/kotlin",
    *sorted((ROOT / "adapters/android").glob("*/src/main/kotlin")),
]
DECLARATION = re.compile(
    r"^(?:public\s+)?(?:(?:abstract|open|data|sealed|enum|annotation|fun|value|inline|expect|actual)\s+)*"
    r"(?:class|interface|object|typealias)\s+(\w+)", re.M)
NATIVE_ANDROID = ROOT / "_ref/android/PrebidMobile"
DOCS_URL = "https://thanhhaidev.github.io/prebid-mobile-kmp/docs/"
DEFAULT_NOTE = "No equivalent under this name in Prebid Mobile KMP: see reference/migration-guide.md."
INTERNAL_NOTE = ("Not ported: the native SDK makes it public for its own use and leaves it out of its API reference. "
                 "See reference/migration-guide.md.")


def android_classes():
    """Simple name -> packages of the public top-level Kotlin declarations an Android app can import."""
    classes = {}
    for root in KOTLIN_SOURCES:
        for file in root.rglob("*.kt"):
            src = file.read_text()
            package = re.search(r"^package\s+([\w.]+)", src, re.M)
            if not package or ".internal" in package.group(1):
                continue
            for line in src.splitlines():
                if line.startswith(("internal ", "private ", "@file")) or not line or line[0].isspace():
                    continue
                m = DECLARATION.match(line)
                if m:
                    classes.setdefault(m.group(1), set()).add(package.group(1))
    return {name: sorted(pkgs) for name, pkgs in sorted(classes.items())}


def kotlin_members():
    """Names of the public Kotlin `var`s and functions Android code can call. A Kotlin app that called a native Java
    setter (`adUnit.setAutoRefreshInterval(30)`) writes a property here (`adUnit.autoRefreshInterval = 30`), unless
    KMP also has a function of that name."""
    props, funs = set(), {}
    public = r"^(?![^\n]*\b(?:private|internal|protected)\b)[^\n]*?"
    for root in KOTLIN_SOURCES:
        for file in root.rglob("*.kt"):
            if "/internal/" in str(file):
                continue
            src = file.read_text()
            # The class a function belongs to: the last top-level declaration above it, or the extension's receiver.
            tops = [(m.start(), m.group(1)) for m in DECLARATION.finditer(src)]
            for m in re.finditer(public + r"\bvar\s+(\w+)\s*:", src, re.M):
                props.add(m.group(1))
            for m in re.finditer(public + r"\bfun\s+(?:<[^>]*>\s*)?(?:([\w.]+?)(?:<[^>]*>)?\??\.)?(\w+)\s*\(", src, re.M):
                owner = (m.group(1) or "").split(".")[-1] or next((n for pos, n in reversed(tops) if pos < m.start()), "")
                funs.setdefault(m.group(2), set()).add(owner)
    return {"properties": sorted(props), "functions": {k: sorted(v) for k, v in sorted(funs.items())}}


def renames(text):
    """Native qualified name -> KMP qualified name, from the rows that pair them one to one, in order."""
    pairs = {}
    for line in text.splitlines():
        cells = [c.strip() for c in line.strip().strip("|").split("|")]
        if len(cells) != 2 or cells[1].startswith("Not "):
            continue
        native, kmp = (re.findall(r"`([A-Z]\w*(?:\.\w+)+)`", c) for c in cells)
        if native and len(native) == len(kmp):
            pairs.update(zip(native, kmp))
    return pairs


def native_android_packages():
    """Every package of the native Android SDK and its adapters, public or not: an app import from one of them is an
    SDK import, anything else under org.prebid.mobile (a demo app's own package) is the app's."""
    if not NATIVE_ANDROID.is_dir():
        raise SystemExit(f"{NATIVE_ANDROID} missing: clone prebid/prebid-mobile-android at PREBID_MOBILE_VERSION into _ref/android")
    packages = set()
    for file in NATIVE_ANDROID.rglob("src/main/java/**/*"):
        if file.suffix in (".java", ".kt"):
            m = re.search(r"^package\s+([\w.]+)", file.read_text(errors="ignore"), re.M)
            if m:
                packages.add(m.group(1))
    return sorted(packages)


def section(text, heading):
    """The body of a `## heading` section of a page."""
    m = re.search(rf"^## {re.escape(heading)}\n(.*?)(?=^## |\Z)", text, re.M | re.S)
    return m.group(1) if m else ""


def table_notes(text):
    """Native identifier -> the KMP column of its row, from the tables of a section."""
    notes = {}
    for line in text.splitlines():
        cells = [c.strip() for c in line.strip().strip("|").split("|")]
        if len(cells) != 2 or set(cells[0]) <= {"-", " "} or cells[0] == "Native":
            continue
        for code in re.findall(r"`([^`]+)`", cells[0]):
            for ident in re.findall(r"[A-Za-z_][\w.]*", code):
                parts = ident.split(".")
                notes.setdefault(ident, cells[1])
                notes.setdefault(parts[-1], cells[1])
                if len(parts) >= 2:
                    notes.setdefault(".".join(parts[-2:]), cells[1])
    return notes


def class_notes(notes):
    """The row's note for each class a row names, alone or with a member (`NativeAdProvider.getNativeAd(extras)`)."""
    out = {}
    for ident, note in sorted(notes.items(), key=lambda kv: kv[0].count(".")):
        head = ident.split(".")[0]
        if head[:1].isupper():
            out.setdefault(head, note)
    return dict(sorted(out.items()))


def platform_map(platform, notes, shared_notes, section_text):
    coverage = json.loads((ROOT / f"benchmarks/results/api-coverage-{platform}.json").read_text())

    def note(*keys, default=DEFAULT_NOTE):
        for key in keys:
            for table in (notes, shared_notes):
                if key in table:
                    return table[key]
        return default

    missing_types, missing_members = {}, {}
    # The types the native SDK leaves out of its API reference come too: apps use some of them (`Log`, `ImageHelper`).
    rows = [(r, DEFAULT_NOTE) for r in coverage["types"]]
    rows += [(r, INTERNAL_NOTE) for r in coverage.get("excluded_types", [])]
    for row, default in rows:
        native = row["type"]
        simple = native.split(".")[-1]
        if row["kmp"] is None:
            missing_types[native] = note(native, simple, default=default)
        elif row["missing"]:
            # A member no row names takes the note of a row that names its type ("the BannerView delegate methods").
            missing_members[native] = {m: note(f"{native}.{m}", f"{simple}.{m}", m, native, simple, default=default)
                                       for m in row["missing"]}
    return {
        "coverage": coverage["summary"],
        # Class names the guide's tables mention, for classes the coverage data doesn't list (the SDK's internal ones).
        "class_notes": class_notes(notes),
        "missing_types": missing_types,
        "missing_members": missing_members,
        "renamed_types": renames(section_text),
    }


def mdx_to_markdown(text):
    """Front matter and MDX components out; what's left reads as Markdown."""
    text = re.sub(r"\A---\n.*?\n---\n", "", text, flags=re.S)
    text = re.sub(r"^import .*\n", "", text, flags=re.M)
    text = re.sub(r'<Step title="([^"]+)">', r"**\1**", text)
    text = re.sub(r"</?Steps>|</Step>", "", text)
    text = re.sub(r'<Only platform="(\w+)"\s*/>', r"(\1 only)", text)
    text = re.sub(r"<Planned\s*/>", "Planned:", text)
    text = re.sub(r"<[A-Z]\w*[^>]*/>", "", text)
    text = re.sub(r"\]\((?:\./|/docs/)([\w-]+)\)", rf"]({DOCS_URL}\1)", text)
    return re.sub(r"\n{3,}", "\n\n", text).strip() + "\n"


def build_value(path, pattern):
    """The first group of a pattern in a build file; the build files are the source of truth."""
    m = re.search(pattern, (ROOT / path).read_text(), re.M)
    if not m:
        raise SystemExit(f"{path}: no match for {pattern}")
    return m.group(1)


def requirements():
    """What an app must meet: the versions it depends on and the minimum platform versions."""
    catalog = "gradle/libs.versions.toml"
    swift = "Package.swift"
    return {
        "kmp_version": build_value("gradle.properties", r"^VERSION_NAME=(\S+)"),
        "prebid_mobile_version": build_value("gradle.properties", r"^PREBID_MOBILE_VERSION=(\S+)"),
        "android": {
            "min_sdk": int(build_value(catalog, r'^android-minSdk\s*=\s*"(\d+)"')),
            # The GAM and AdMob modules need more (play-services-ads 25), Next-Gen too (the Next-Gen SDK); MAX follows the SDK.
            "min_sdk_by_module": {m: int(build_value(f"adapters/android/{d}/build.gradle.kts", r"minSdk\s*=\s*(\d+)"))
                                  for m, d in (("gam-event-handlers", "gam"), ("next-gen-event-handlers", "nextgen"),
                                              ("admob-adapters", "admob"))},
            "play_services_ads": build_value(catalog, r'^play-services-ads\s*=\s*"([^"]+)"'),
            "applovin_sdk": build_value(catalog, r'^applovin-sdk\s*=\s*"([^"]+)"'),
        },
        "ios": {
            "deployment_target": build_value(swift, r"\.iOS\(\.v(\d+)\)"),
            "google_mobile_ads": build_value(swift, r'google-mobile-ads\.git", from: "([^"]+)"'),
            "applovin_sdk": build_value(swift, r'AppLovin-MAX-Swift-Package\.git", from: "([^"]+)"'),
        },
    }


def main():
    migration = (DOCS / "migration.mdx").read_text()
    shared = table_notes(section(migration, "Not ported, on both platforms"))
    for name in ("VisibilityMonitor", "PrebidRenderer"):
        shared.setdefault(name, "Not ported: a class the native SDK makes public for its own use.")
    data = {
        "_generated_by": "scripts/build_migration_plugin_data.py in the Prebid Mobile KMP repository; do not edit",
        "android": {
            **platform_map("android", table_notes(section(migration, "Android")), shared, section(migration, "Android")),
            "kmp_classes": android_classes(),
            "kotlin": kotlin_members(),
            "native_packages": native_android_packages(),
        },
        "ios": platform_map("ios", table_notes(section(migration, "iOS")), shared, section(migration, "iOS")),
        "requirements": requirements(),
    }
    reference = SKILL / "reference"
    reference.mkdir(parents=True, exist_ok=True)
    (reference / "api-map.json").write_text(json.dumps(data, indent=1, sort_keys=True) + "\n")
    for page, name in (("migration", "migration-guide"), ("platform-differences", "platform-differences"),
                       ("installation", "installation")):
        header = f"<!-- Generated from website/docs/{page}.mdx by scripts/build_migration_plugin_data.py. -->\n\n"
        (reference / f"{name}.md").write_text(header + mdx_to_markdown((DOCS / f"{page}.mdx").read_text()))
    a, i = data["android"], data["ios"]
    print(f"android: {len(a['kmp_classes'])} classes, {len(a['missing_types'])} missing types, "
          f"{sum(map(len, a['missing_members'].values()))} missing members")
    print(f"ios: {len(i['missing_types'])} missing types, {sum(map(len, i['missing_members'].values()))} missing members")


if __name__ == "__main__":
    main()
