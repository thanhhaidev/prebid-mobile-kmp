#!/usr/bin/env python3
"""Measure how much of the native Prebid Mobile public API Prebid Mobile KMP covers.

The public API is read from compiled code, not from sources:

  android  javap -public on classes.jar of two AARs (native PrebidMobile-core, KMP prebid-mobile-kmp).
           Packages Prebid leaves out of its own API reference (Dokka `suppress` in
           prebid-mobile-android/PrebidMobile/build.gradle) are left out here too.
  ios      the native SDK's .swiftinterface against the Objective-C header the KMP framework
           exports (with the swift_name attributes Swift sees; members of superclasses count), plus,
           when given, the .swiftinterface of the `PrebidMobile` Swift module (ios/PrebidMobile):
           its type aliases, its extensions of KMP types and the types it declares.
           Types Prebid leaves out of its API reference are compared too (`excluded_types`), outside the summary.

A native type is covered when KMP has a public type with the same fully qualified name, else the same simple name (or a known
rename, see RENAMES). A member is covered when the KMP type has a member with the same name
after dropping get/set/is prefixes and case, so `setTimeoutMillis` matches `timeoutMillis`.

Usage:
  scripts/api_coverage.py android <native.aar> <kmp.aar> [<native java source root>]
  scripts/api_coverage.py ios <native.swiftinterface> <kmp-framework-header.h> [<prebid-mobile-ios root>] [<PrebidMobile.swiftinterface>]
Prints a JSON report.
"""
import json
import re
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

# Prebid's Dokka config suppresses these packages from the documented API.
ANDROID_SUPPRESSED = re.compile(
    r"^org\.prebid\.mobile\.(addendum|configuration|http|tasksmanager|rendering|eventhandlers\.utils|eventhandlers\.global)(\.|$)"
)
# Same type, other name in KMP (see website/docs/parity.mdx).
RENAMES = {
    "org.prebid.mobile.api.rendering.InterstitialAdUnit": "InterstitialRenderingAdUnit",
    "org.prebid.mobile.api.data.AdFormat": "AdUnitFormat",
    "EVENT_TRACKING_METHOD": "TrackingMethod",
    "NativeImage$Type": "ImageType",
    "NativeData$Type": "DataType",
    "Prebid": "PrebidMobile",
    "Targeting": "TargetingParams",
    "InstreamVideoAdUnit": "InStreamVideoAdUnit",
    "NativeRequest": "NativeAdUnit",
    "NativeAd": "PrebidNativeAd",
}
OBJECT_MEMBERS = {"equals", "hashcode", "tostring", "values", "valueof", "entries", "ordinal", "name", "compareto",
                  "clone", "finalize", "getclass", "describecontents", "writetoparcel", "init", "deinit", "hash",
                  "isequal", "description", "debugdescription", "copy", "encode", "new", "alloc", "allocwithzone",
                  "companion", "shared", "instance"}


def tkey(name: str) -> str:
    return name.replace("_", "").lower()


def norm(name: str) -> str:
    n = name.split("$")[0]
    while True:
        m = re.match(r"^(get|set|is|has)(?=[A-Z])", n)
        if not m:
            break
        n = n[m.end():]
    return n.replace("_", "").lower()


# ---------- Android ----------

def javap_api(aar: Path):
    with tempfile.TemporaryDirectory() as tmp:
        jar = Path(tmp) / "classes.jar"
        with zipfile.ZipFile(aar) as z, open(jar, "wb") as out:
            out.write(z.read("classes.jar"))
        with zipfile.ZipFile(jar) as z:
            names = [n[:-6].replace("/", ".") for n in z.namelist()
                     if n.endswith(".class") and not re.search(r"\$\d|\$\$|WhenMappings|module-info", n)]
        out = subprocess.run(["javap", "-public", "-cp", str(jar), *names], capture_output=True, text=True).stdout
    types = {}
    supers = {}
    abstract = set()
    current = None
    for line in out.splitlines():
        m = re.match(r"^(?:public )?(?:abstract |final |static |sealed )*(?:class|interface|enum|@interface) ([\w.$]+)", line)
        if m and line.startswith("public"):
            fq = m.group(1)
            current = fq
            types[fq] = set()
            supers[fq] = re.findall(r"[\w.$]+", re.sub(r"<[^<>]*>", "", re.sub(r"<[^<>]*>", "", line.split(fq, 1)[1])).replace("extends", " ").replace("implements", " ").replace("{", " "))
            if " abstract " in f" {line} ":
                abstract.add(fq)
            continue
        if m:
            current = None
            continue
        if current and line.strip().startswith("public"):
            mm = re.search(r"([\w$]+)\(", line)
            if mm:
                name = mm.group(1)
            else:
                fm = re.search(r"([\w$]+);$", line.strip())
                if not fm:
                    continue
                name = fm.group(1)
            simple = current.split(".")[-1].split("$")[-1]
            if name == current or name.split(".")[-1] == simple:
                continue  # constructor
            types[current].add(name)
    # members inherited from supertypes in the same jar
    def flat(fq, seen=()):
        out = set(types.get(fq, ()))
        for sup in supers.get(fq, ()):
            if sup in types and sup not in seen:
                out |= flat(sup, seen + (fq,))
        return out
    flattened = {fq: flat(fq) for fq in types}
    return flattened, supers, abstract


def compare(native, kmp, simple_of, pretty_of=None):
    kmp_by_simple = {}
    for fq, members in kmp.items():
        kmp_by_simple.setdefault(tkey(simple_of(fq)), set()).update(norm(n) for n in members)
    rows = []
    for fq in sorted(native):
        simple = (pretty_of or simple_of)(fq)
        members = {norm(n): n for n in native[fq] if norm(n) not in OBJECT_MEMBERS and not n.startswith(("access$", "_"))}
        members = {k: v.split("$")[-1] for k, v in members.items()}
        if fq in kmp:
            # The same fully qualified name: compare with that type alone.
            have = {norm(n) for n in kmp[fq]}
            missing = sorted(v for k, v in members.items() if k not in have)
            rows.append({"type": simple, "kmp": simple_of(fq), "members": len(members), "covered": len(members) - len(missing), "missing": missing})
            continue
        target = RENAMES.get(fq) or RENAMES.get(simple) or RENAMES.get(simple_of(fq)) or simple_of(fq)
        if tkey(target) not in kmp_by_simple:
            rows.append({"type": simple, "kmp": None, "members": len(members), "covered": 0, "missing": sorted(members.values())})
            continue
        have = kmp_by_simple[tkey(target)]
        missing = sorted(v for k, v in members.items() if k not in have)
        rows.append({"type": simple, "kmp": target, "members": len(members), "covered": len(members) - len(missing), "missing": missing})
    return rows


def summarize(rows):
    types = len(rows)
    types_cov = sum(1 for r in rows if r["kmp"])
    members = sum(r["members"] for r in rows)
    members_cov = sum(r["covered"] for r in rows)
    return {
        "types": types, "types_covered": types_cov, "types_percent": round(100 * types_cov / types, 1),
        "members": members, "members_covered": members_cov, "members_percent": round(100 * members_cov / members, 1),
    }


def marked_internal(src_root: Path, fq: str) -> bool:
    """True when the class's own Javadoc in the native sources starts with "Internal"."""
    outer = fq.split("$")[0]
    path = src_root / (outer.replace(".", "/") + ".java")
    if not path.exists():
        return False
    src = path.read_text(errors="ignore")
    simple = fq.split(".")[-1].split("$")[-1]
    m = re.search(r"/\*\*((?:(?!\*/).)*)\*/\s*(?:@\w+(?:\([^)]*\))?\s*)*public[^{;]*\b(?:class|interface|enum)\s+" + re.escape(simple) + r"\b", src, re.S)
    if not m:
        return False
    first = re.sub(r"^[\s*]+", "", m.group(1))
    return first.lower().startswith("internal")


def android(native_aar, kmp_aar, native_src=None):
    nat, nat_supers, nat_abstract = javap_api(Path(native_aar))
    pkg = lambda fq: fq.split("$")[0].rsplit(".", 1)[0]
    documented = {fq: m for fq, m in nat.items() if fq.startswith("org.prebid.mobile") and not ANDROID_SUPPRESSED.match(pkg(fq))}
    excluded = {}
    for fq in list(documented):
        simple = fq.split(".")[-1]
        if simple == "BuildConfig":
            excluded[fq] = "generated build constants"
        elif native_src and marked_internal(Path(native_src), fq):
            excluded[fq] = "Javadoc starts with \"Internal\""
        elif fq in nat_abstract and any(fq in nat_supers.get(o, ()) for o in documented) and RENAMES.get(fq) is None:
            excluded[fq] = "abstract base class; its members are counted on the subclasses"
    native = {fq: m for fq, m in documented.items() if fq not in excluded}
    kmp_all, _, _ = javap_api(Path(kmp_aar))
    kmp = {fq: m for fq, m in kmp_all.items() if ".internal." not in fq}
    simple = lambda fq: fq.split(".")[-1].split("$")[-1]
    pretty = lambda fq: fq.split(".")[-1].replace("$", ".")
    rows = compare(native, kmp, simple, pretty)
    return {"summary": summarize(rows), "excluded": {k.split(".")[-1].replace("$", "."): v for k, v in sorted(excluded.items())}, "types": rows}


# ---------- iOS ----------

SYSTEM_MODULES = ("Swift.", "Foundation.", "UIKit.", "ObjectiveC.", "CoreGraphics.", "CoreFoundation.", "WebKit.")


def swiftinterface_api(path: Path):
    src = path.read_text(errors="ignore")
    types = {}
    stack = []  # (name, depth, is a protocol)
    depth = 0
    unavailable = False  # `@available(*, unavailable)`: not API, natively either (AdPosition.locked)
    for line in src.splitlines():
        s = line.strip()
        if s.startswith("@available(*, unavailable"):
            unavailable = True
            depth += s.count("{") - s.count("}")
            continue
        # `extension X {` carries no `public` in an interface: its public members are API too
        m = re.match(r"^(?:@[\w()., :\"]+\s+)*(?:(?:public|open)\s+(?:final\s+)?(?:class|struct|enum|protocol|extension)|extension)\s+([\w.]+)", s)
        if m and "{" in s and not m.group(1).startswith(SYSTEM_MODULES):
            name = m.group(1).split(".")[-1]
            types.setdefault(name, set())
            stack.append((name, depth, re.search(r"\bprotocol\s", s) is not None))
        elif stack and depth == stack[-1][1] + 1:
            # A protocol's requirements carry no access level in an interface: they are as public as the protocol.
            access = r"(?:(?:public|open)\s+)?" if stack[-1][2] else r"(?:public|open)\s+"
            mm = re.match(r"^(?:@[\w()., :\"]+\s+)*" + access + r"(?:static\s+|class\s+|override\s+|final\s+|weak\s+|dynamic\s+|nonisolated\s+|convenience\s+|required\s+|optional\s+|@objc\s+)*(?:func|var|let|case)\s+`?(\w+)", s)
            if unavailable:
                pass
            elif mm:
                types[stack[-1][0]].add(mm.group(1))
            elif s.startswith("case "):
                for c in re.findall(r"(\w+)(?:\s*=\s*[^,]+)?", s[5:]):
                    types[stack[-1][0]].add(c)
        unavailable = False
        depth += s.count("{") - s.count("}")
        while stack and depth <= stack[-1][1]:
            stack.pop()
    return types


class _Match:
    """The groups objc_header_api reads: the Swift name, interface or protocol, the Objective-C name, the body."""

    def __init__(self, *groups):
        self.groups_ = groups

    def group(self, i):
        return self.groups_[i - 1]


def objc_header_api(path: Path):
    src = path.read_text(errors="ignore")
    types = {}
    objc_to_swift = {}
    supers = {}
    # The Swift name is the swift_name attribute before the declaration, else the Objective-C name (a class with an
    # exact @ObjCName, `BannerAdUnit`). Categories and forward declarations aren't declarations of a type.
    attrs = r'((?:__attribute__\(\((?:[^()]|\([^()]*\))*\)\)\s*)*)'
    for m in re.finditer(attrs + r'@(interface|protocol)\s+(\w+)(?!\s*\()(?!\s*[;,])(.*?)@end', src, re.S):
        swift = re.search(r'swift_name\("([\w.]+)"\)', m.group(1))
        m = _Match(swift.group(1) if swift else m.group(3), m.group(2), m.group(3), m.group(4))
        name = m.group(1).split(".")[-1]
        members = types.setdefault(name, set())
        body = re.sub(r"/\*.*?\*/", "", m.group(4), flags=re.S)
        objc_to_swift[m.group(3)] = name
        sup = re.match(r"\s*:\s*(\w+)", body)
        if m.group(2) == "interface" and sup:
            supers[name] = sup.group(1)
        # The superclass and protocols come before the first member, with no `;` between them.
        body = re.sub(r"^\s*(?::\s*\w+)?\s*(?:<[^>]*>)?", "", body)
        # A protocol's `@required` / `@optional` would hide the member after it.
        body = re.sub(r"@(?:required|optional)\b", "", body)
        add_members(members, body)
    # categories (Swift-friendly helpers the KMP framework adds, e.g. completion-block variants)
    for m in re.finditer(r"@interface\s+(\w+)\s*\((\w*)\)(.*?)@end", src, re.S):
        name = objc_to_swift.get(m.group(1))
        if name:
            add_members(types.setdefault(name, set()), re.sub(r"/\*.*?\*/", "", m.group(3), flags=re.S))
    # a subclass has its superclasses' members (AdUnit's for BannerAdUnit...), as javap gives on Android
    flat = {}
    for name in types:
        members, cur, seen = set(types[name]), name, set()
        while cur in supers and cur not in seen:
            seen.add(cur)
            cur = objc_to_swift.get(supers[cur])
            if cur is None:
                break
            members |= types.get(cur, set())
        flat[name] = members
    return flat, {name: objc_to_swift.get(sup) for name, sup in supers.items()}


def swift_module_api(path: Path, kmp, supers):
    """Adds the `PrebidMobile` Swift module to the KMP API: extensions add members to the KMP type and its subclasses
    (`supers`: the superclass of each KMP type), its own types replace KMP types of the same name (they shadow them),
    type aliases give KMP types their iOS names."""
    src = path.read_text(errors="ignore")
    declared = set(re.findall(r"^(?:@[^\n]*?\s)?(?:public|open)\s+(?:final\s+)?(?:class|struct|enum|protocol)\s+(\w+)", src, re.M))
    module = swiftinterface_api(path)
    extensions = {name: members for name, members in module.items() if name not in declared}
    for name in set(kmp) | set(extensions):
        cur, seen = name, set()
        while cur and cur not in seen:
            seen.add(cur)
            kmp.setdefault(name, set()).update(extensions.get(cur, set()))
            cur = supers.get(cur)
    kmp.update({name: set(members) for name, members in module.items() if name in declared})
    # Top level (`Prebid = PrebidMobile`) and in extensions (`Signals.Api = SignalsApi`: Kotlin's nested classes
    # have flat Swift names, the module nests them again).
    for alias, target in re.findall(r"^\s*public typealias (\w+) = (?:PrebidMobileKMP\.)?([\w.]+)\s*$", src, re.M):
        kmp[alias] = set(kmp.get(target.split(".")[-1], set())) | kmp.get(alias, set())
    return kmp


def add_members(members, body):
        for stmt in body.split(";"):
            stmt = stmt.strip()
            if not stmt.startswith(("@property", "-", "+")):
                continue
            sw = re.search(r'swift_name\("(\w+)', stmt)
            if sw:
                if sw.group(1) != "init":
                    members.add(sw.group(1))
            elif stmt.startswith("@property"):
                private = "swift_private" in stmt  # NS_REFINED_FOR_SWIFT: Swift sees `__name`
                name = re.findall(r"(\w+)\s*$", re.sub(r"__attribute__\(\(.*?\)\)", "", stmt).strip())[0]
                members.add("__" + name if private else name)


def jazzy_excluded_types(ios_root: Path):
    """Types declared in files Prebid's .jazzy.yaml leaves out of its iOS API reference."""
    import fnmatch
    cfg = (ios_root / ".jazzy.yaml").read_text()
    globs = re.findall(r"^\s*-\s+(PrebidMobile/\S+)", cfg, re.M)
    out = {}
    for p in (ios_root / "PrebidMobile/Swift").rglob("*.swift"):
        rel = str(p.relative_to(ios_root))
        if not any(fnmatch.fnmatch(rel, g) for g in globs):
            continue
        for m in re.finditer(r"^\s*(?:@[\w()]+\s+)*(?:public|open)\s+(?:final\s+)?(?:class|struct|enum|protocol)\s+(\w+)", p.read_text(errors="ignore"), re.M):
            out[m.group(1)] = "left out of Prebid's API reference (.jazzy.yaml)"
    return out


def ios(native_iface, kmp_header, native_root=None, swift_module=None):
    native = swiftinterface_api(Path(native_iface))
    native = {k: v for k, v in native.items() if not k.startswith(("PBM", "_")) and v}
    excluded = jazzy_excluded_types(Path(native_root)) if native_root else {}
    excluded = {k: v for k, v in excluded.items() if k in native}
    kmp, supers = objc_header_api(Path(kmp_header))
    if swift_module:
        kmp = swift_module_api(Path(swift_module), kmp, supers)
    rows = compare({k: v for k, v in native.items() if k not in excluded}, kmp, lambda n: n)
    # Out of the summary, but compared too: apps use some of them (Prebid's own demo uses `Bid`, `Utils`, `Log`).
    excluded_rows = compare({k: native[k] for k in excluded}, kmp, lambda n: n)
    return {"summary": summarize(rows), "excluded": dict(sorted(excluded.items())), "types": rows,
            "excluded_types": excluded_rows}


if __name__ == "__main__":
    mode = sys.argv[1]
    report = android(*sys.argv[2:5]) if mode == "android" else ios(*sys.argv[2:6])
    print(json.dumps(report, indent=1))
