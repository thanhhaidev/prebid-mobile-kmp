#!/usr/bin/env python3
"""Compiles the code examples of the docs, so that none of them drifts from the API.

Usage: scripts/check_doc_snippets.py [--lang kotlin,java,swift,objc] [--list]

Every ```kotlin, ```java, ```swift and ```objc block of website/docs/*.mdx and README.md is compiled:

- Kotlin and Java by the Gradle module samples/doc-snippets, against the SDK, the Android adapters, Compose
  Multiplatform and Google's and AppLovin's SDKs. Only Android's basics, `org.prebid.mobile.*` and coroutines are
  imported for them: an example imports the rest, as an app would. Declarations (`class`, `object`, `fun`) stay at the top level, the
  other lines go into a function that receives what an app has at hand: `context`, `activity`, `container` (a
  ViewGroup), `adView` (an AdManagerAdView) and `lifecycleScope`.
- Swift and Objective-C against the Swift package as `xcodebuild -derivedDataPath build/spm-dd` built it (CI's
  "Swift package" step): the `PrebidMobile` module, the adapters, Google Mobile Ads and AppLovin. A Swift example is a
  main.swift that imports `PrebidMobile` and declares `viewController` and `parent` (a UIView); an Objective-C example without a class of its own
  is the body of a function that receives them.

A block is skipped when its title names a Gradle file, or when its meta has `nocheck`. A block whose meta has
`continues` is compiled after the previous block of the same language on the page, as its continuation.
"""
import argparse
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
GENERATED = ROOT / "samples/doc-snippets/build/generated/snippets"
OUT = ROOT / "build/doc-snippets"
DD = ROOT / "build/spm-dd"
PRODUCTS = DD / "Build/Products/Debug-iphonesimulator"
MODULE_MAPS = DD / "Build/Intermediates.noindex/GeneratedModuleMaps-iphonesimulator"
TARGET = "arm64-apple-ios15.0-simulator"

FENCE = re.compile(r"^```(kotlin|java|swift|objc)([^\n]*)\n(.*?)^```", re.M | re.S)

KOTLIN_IMPORTS = """
android.app.Activity
android.content.Context
android.os.Bundle
android.util.Log
android.view.View
android.view.ViewGroup
android.widget.TextView
androidx.compose.foundation.layout.*
androidx.compose.runtime.*
androidx.compose.ui.Modifier
kotlinx.coroutines.*
kotlinx.coroutines.flow.*
org.prebid.kmp.docsnippets.*
org.prebid.mobile.*
""".split()

JAVA_IMPORTS = """
android.app.Activity
android.content.Context
android.os.Bundle
android.util.Log
android.view.ViewGroup
java.util.*
""".split()

DECLARATION = re.compile(
    r"^(@\w+(\([^)]*\))?(\s+|$))*((private|internal|public)\s+)?((data|sealed|abstract|open|enum)\s+)?(object|class|interface|fun)\b")


class Snippet:
    def __init__(self, page, line, lang, meta, body):
        self.page, self.line, self.lang, self.meta, self.body = page, line, lang, meta, body

    @property
    def where(self):
        return f"{self.page.relative_to(ROOT)}:{self.line}"


def snippets():
    pages = sorted((ROOT / "website/docs").glob("*.mdx")) + [ROOT / "README.md"]
    found = []
    for page in pages:
        text = page.read_text()
        previous = {}
        for m in FENCE.finditer(text):
            lang, meta, body = m.group(1), m.group(2), m.group(3)
            line = text.count("\n", 0, m.start()) + 1
            if "nocheck" in meta.split() or re.search(r'title="[^"]*\.gradle', meta):
                continue
            if "continues" in meta.split() and lang in previous:
                body = previous[lang].body + "\n" + body
            snippet = Snippet(page, line, lang, meta, body)
            previous[lang] = snippet
            found.append(snippet)
    return found


def strip_strings(line):
    line = re.sub(r'""".*?"""', '""', line)
    line = re.sub(r'"(\\.|[^"\\])*"', '""', line)
    line = re.sub(r"'(\\.|[^'\\])'", "''", line)
    return re.sub(r"//.*", "", line)


def split_kotlin(body):
    """Imports, top-level declarations, and the other lines, in order."""
    imports, declarations, statements = [], [], []
    depth, current = 0, None
    for line in body.splitlines():
        if depth == 0:
            if line.startswith("import "):
                imports.append(line)
                continue
            current = declarations if DECLARATION.match(line) or re.match(r"^@\w+(\([^)]*\))?\s*$", line) else statements
        current.append(line) if current is not None else statements.append(line)
        clean = strip_strings(line)
        depth += clean.count("{") + clean.count("(") - clean.count("}") - clean.count(")")
        depth = max(depth, 0)
    return imports, declarations, statements


def defaults(default_imports, own):
    """The default imports whose simple name the example doesn't import itself (Kotlin rejects the same import twice)."""
    names = {l.split()[-1].split(".")[-1] for l in own}
    return [i for i in default_imports if i.endswith("*") or i.split(".")[-1] not in names]


def package(snippet, index):
    # A trailing underscore keeps page names such as `native` from being Java keywords.
    page = re.sub(r"\W", "_", snippet.page.stem.lower()) + "_"
    return f"snippets.{page}", f"S{index}"


def write_kotlin(snippet, index):
    pkg, name = package(snippet, index)
    imports, declarations, statements = split_kotlin(snippet.body)
    path = GENERATED / pkg.replace(".", "/") / f"{name}.kt"
    path.parent.mkdir(parents=True, exist_ok=True)
    body = "\n".join("    " + s for s in statements)
    path.write_text(
        f"// {snippet.where}\n@file:Suppress(\"UNUSED_VARIABLE\", \"UNUSED_PARAMETER\", \"UNUSED_ANONYMOUS_PARAMETER\")\n"
        f"package {pkg}.{name.lower()}\n\n"
        + "".join(f"import {i}\n" for i in defaults(KOTLIN_IMPORTS, imports)) + "\n".join(imports) + "\n\n"
        + "\n".join(declarations) + "\n\n"
        "private suspend fun snippet(context: android.content.Context, activity: android.app.Activity,\n"
        "    container: android.view.ViewGroup, adView: com.google.android.gms.ads.admanager.AdManagerAdView,\n"
        "    lifecycleScope: kotlinx.coroutines.CoroutineScope) {\n" + body + "\n}\n")
    return path


JAVA_METHOD = re.compile(r"^(public |private |protected |static )*[\w<>\[\], ]+ \w+\([^)]*\)\s*(throws [\w., ]+)?\s*\{$")


def write_java(snippet, index):
    pkg, name = package(snippet, index)
    pkg = f"{pkg}.{name.lower()}"
    lines = snippet.body.splitlines()
    imports = [l for l in lines if l.startswith("import ")]
    rest = [l for l in lines if not l.startswith("import ")]
    header = (f"// {snippet.where}\npackage {pkg};\n\n"
              + "".join(f"import {i};\n" for i in defaults(JAVA_IMPORTS, [l.rstrip(";") for l in imports]))
              + "\n".join(imports) + "\n\n")
    declared = re.search(r"^(public )?(final )?class (\w+)", "\n".join(rest), re.M)
    if declared:
        # A class of the app's own: its own file, named after it.
        name, source = declared.group(3), "\n".join(rest)
    elif any(JAVA_METHOD.match(l) for l in rest):
        # Methods of the app's own: in a class of their own.
        name += "Java"
        source = f"class {name} {{\n" + "\n".join("    " + l for l in rest) + "\n}"
    else:
        name += "Java"
        source = (f"class {name} {{\n    void snippet(android.content.Context context, android.app.Activity activity,\n"
                  "            android.view.ViewGroup container) throws Exception {\n"
                  + "\n".join("        " + l for l in rest) + "\n    }\n}")
    path = GENERATED / pkg.replace(".", "/") / f"{name}.java"
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(header + source + "\n")
    return path


def check_android(found):
    if GENERATED.exists():
        shutil.rmtree(GENERATED)
    where = {}
    for i, s in enumerate(found):
        path = write_kotlin(s, i) if s.lang == "kotlin" else write_java(s, i)
        where[str(path.relative_to(ROOT))] = s.where
    if not where:
        return 0
    result = subprocess.run(
        ["./gradlew", "-q", ":samples:doc-snippets:compileDebugKotlin", ":samples:doc-snippets:compileDebugJavaWithJavac"],
        cwd=ROOT, capture_output=True, text=True)
    if result.returncode == 0:
        print(f"Kotlin and Java: {len(where)} examples compiled")
        return 0
    output = result.stdout + result.stderr
    for path, source in where.items():
        output = output.replace(str(ROOT / path), f"{path} ({source})")
    print(output, file=sys.stderr)
    print("Kotlin and Java examples did not compile", file=sys.stderr)
    return 1


def ensure_package():
    if not (PRODUCTS / "PrebidMobile.swiftmodule").exists():
        subprocess.run(["xcodebuild", "-quiet", "-scheme", "PrebidMobileKMP-Package", "-destination",
                        "generic/platform=iOS Simulator", "-derivedDataPath", str(DD), "build"], cwd=ROOT, check=True)


def check_swift(found):
    ensure_package()
    failed = 0
    for i, s in enumerate(found):
        lines = s.body.splitlines()
        imports = [l for l in lines if re.match(r"(@preconcurrency )?import ", l)]
        rest = [l for l in lines if l not in imports]
        folder = OUT / f"swift{i}"
        folder.mkdir(parents=True, exist_ok=True)
        main = folder / "main.swift"
        # An example with `@main` is the app's entry point: a library file, without the declarations above.
        entry = any(l.startswith("@main") for l in rest)
        prelude = "" if entry else "let viewController = UIViewController()\nlet parent = UIView()\n\n"
        main.write_text(f"// {s.where}\nimport UIKit\nimport PrebidMobile\n" + "\n".join(imports) + "\n\n"
                        + prelude + "\n".join(rest) + "\n")
        result = subprocess.run(
            ["xcrun", "-sdk", "iphonesimulator", "swiftc", "-typecheck", "-swift-version", "5", "-target", TARGET,
             *(["-parse-as-library"] if entry else []),
             "-I", str(PRODUCTS), "-F", str(PRODUCTS), "-F", str(PRODUCTS / "PackageFrameworks"), str(main)],
            capture_output=True, text=True)
        if result.returncode != 0:
            failed += 1
            print(f"Swift example at {s.where}:\n{result.stderr}", file=sys.stderr)
    print(f"Swift: {len(found) - failed} of {len(found)} examples compiled")
    return 1 if failed else 0


def check_objc(found):
    ensure_package()
    sdk = subprocess.run(["xcrun", "--sdk", "iphonesimulator", "--show-sdk-path"], capture_output=True, text=True,
                         check=True).stdout.strip()
    args = ["-fsyntax-only", "-x", "objective-c", "-target", TARGET, "-isysroot", sdk, "-fobjc-arc", "-fmodules",
            f"-fmodules-cache-path={OUT}/clang-modules", "-Werror=incompatible-pointer-types",
            "-F", str(PRODUCTS), "-I", str(MODULE_MAPS)]
    for module in ("PrebidMobile", "PrebidMobileGAMEventHandlers", "PrebidMobileAdMobAdapters", "PrebidMobileMAXAdapters"):
        args.append(f"-fmodule-map-file={MODULE_MAPS / (module + '.modulemap')}")
    failed = 0
    for i, s in enumerate(found):
        lines = s.body.splitlines()
        imports = [l for l in lines if l.startswith(("@import", "#import"))]
        rest = "\n".join(l for l in lines if l not in imports)
        # An @implementation without its @interface is the app's own class, declared in a header the page leaves out.
        for name in re.findall(r"^@implementation (\w+)", rest, re.M):
            if not re.search(rf"^@interface {name}\b", rest, re.M):
                base = "UIResponder <UIApplicationDelegate>" if name.endswith("AppDelegate") else "UIViewController"
                rest = f"@interface {name} : {base}\n@end\n\n" + rest
        if not re.search(r"^@(interface|implementation)", rest, re.M):
            rest = "static void Snippet(UIViewController *viewController, UIView *parent) {\n" + rest + "\n}\n"
        OUT.mkdir(parents=True, exist_ok=True)
        source = OUT / f"objc{i}.m"
        source.write_text(f"// {s.where}\n@import UIKit;\n@import PrebidMobile;\n" + "\n".join(imports) + "\n\n" + rest + "\n")
        result = subprocess.run(["xcrun", "-sdk", "iphonesimulator", "clang", *args, str(source)],
                                capture_output=True, text=True)
        if result.returncode != 0:
            failed += 1
            print(f"Objective-C example at {s.where}:\n{result.stderr}", file=sys.stderr)
    print(f"Objective-C: {len(found) - failed} of {len(found)} examples compiled")
    return 1 if failed else 0


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--lang", default="kotlin,java,swift,objc")
    parser.add_argument("--list", action="store_true", help="list the examples and exit")
    a = parser.parse_args()
    langs = set(a.lang.split(","))
    found = [s for s in snippets() if s.lang in langs]
    if a.list:
        for s in found:
            print(s.lang, s.where)
        return 0
    status = 0
    android = [s for s in found if s.lang in ("kotlin", "java")]
    if android:
        status |= check_android(android)
    for lang, check in (("swift", check_swift), ("objc", check_objc)):
        group = [s for s in found if s.lang == lang]
        if group:
            status |= check(group)
    return status


if __name__ == "__main__":
    sys.exit(main())
