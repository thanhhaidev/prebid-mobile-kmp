#!/usr/bin/env python3
"""Measure how much of the native iOS SDK's Objective-C API Prebid Mobile KMP has, under the same names.

An Objective-C app writes class names and selectors, so both are compared exactly:

  native  the Objective-C header the native SDK's Swift sources generate (`swiftc -emit-objc-header`;
          scripts/objc_coverage.sh builds it from a prebid-mobile-ios checkout).
  KMP     every Objective-C header an app sees through the Swift package: the KMP framework's
          (PrebidMobileKMP.h) and the generated headers of the Swift modules (PrebidMobile-Swift.h...).

A native class or protocol is covered when a KMP header declares one with the same Objective-C name. A member is
covered when that KMP type, a superclass or one of its categories has the same selector, class or instance alike
(a property counts as its getter, and its setter unless it is read-only). Members marked unavailable don't count.
Types whose names start with PBM or _ are the native SDK's internals; types in files Prebid's .jazzy.yaml leaves out
of its API reference are reported apart (`excluded_types`), outside the summary.

Usage: scripts/objc_coverage.py <native-Swift.h> <prebid-mobile-ios root> <kmp header.h>...
Prints a JSON report.
"""
import json
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from api_coverage import jazzy_excluded_types  # noqa: E402

UNAVAILABLE = re.compile(r"SWIFT_UNAVAILABLE|NS_UNAVAILABLE|__attribute__\(\(unavailable|API_UNAVAILABLE|SWIFT_DEPRECATED_MSG\(\"-\"")
SKIP_MEMBERS = {"init", "new", "alloc", "copy", "hash", "description", "debugDescription", "isEqual:", "dealloc"}


def strip(src: str) -> str:
    src = re.sub(r"/\*.*?\*/", "", src, flags=re.S)
    src = re.sub(r"//[^\n]*", "", src)
    return src


def selector(decl: str):
    """`- (nonnull instancetype)initWithConfigId:(NSString *)configId size:(CGSize)size X;` -> `initWithConfigId:size:`."""
    rest = decl[1:].strip()
    if rest.startswith("("):
        depth = 0
        for i, ch in enumerate(rest):
            depth += ch == "("
            depth -= ch == ")"
            if depth == 0:
                rest = rest[i + 1:]
                break
    # drop parameter types (balanced parentheses) so only `label:name` pairs remain
    out, depth = [], 0
    for ch in rest:
        if ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
        elif depth == 0:
            out.append(ch)
    rest = "".join(out).strip()
    parts = re.findall(r"(\w*):", rest)
    if parts:
        return "".join(p + ":" for p in parts)
    m = re.match(r"(\w+)", rest)
    return m.group(1) if m else None


def prop_selectors(decl: str):
    attrs = re.match(r"@property\s*\(([^)]*)\)", decl)
    attrs = attrs.group(1) if attrs else ""
    body = re.sub(r"@property\s*(\([^)]*\))?", "", decl)
    body = re.sub(r"__attribute__\(\((?:[^()]|\((?:[^()]|\([^()]*\))*\))*\)\)|SWIFT_\w+(\([^)]*\))?|NS_\w+(\([^)]*\))?|API_\w+(\([^)]*\))?", "", body).strip()
    names = re.findall(r"(\w+)\s*$", body)
    if not names:
        return []
    name = names[0]
    is_class = re.search(r"\bclass\b", attrs) is not None
    getter = re.search(r"getter\s*=\s*(\w+)", attrs)
    setter = re.search(r"setter\s*=\s*(\w+:)", attrs)
    sels = [("+" if is_class else "-", getter.group(1) if getter else name)]
    if not re.search(r"\breadonly\b", attrs):
        sels.append(("+" if is_class else "-", setter.group(1) if setter else "set" + name[0].upper() + name[1:] + ":"))
    return sels


def parse(path: Path):
    """{type: {"kind": "class"|"protocol", "super": name|None, "members": {(+/-, selector)}}}"""
    src = strip(path.read_text(errors="ignore"))
    # forward declarations (`@protocol A;`, `@class B, C;`) would swallow the next declaration
    src = re.sub(r"@(?:protocol|class)\s+[\w\s,<>]+;", "", src)
    types = {}
    for m in re.finditer(r"@(interface|protocol)\s+(\w+)\s*(\(\s*\w*\s*\))?([^\n]*)\n(.*?)@end", src, re.S):
        kind, name, category, head, body = m.groups()
        t = types.setdefault(name, {"kind": "class" if kind == "interface" else "protocol", "super": None, "members": set()})
        sup = re.match(r"\s*:\s*(\w+)", head)
        if kind == "interface" and not category and sup:
            t["super"] = sup.group(1)
        body = re.sub(r"@(required|optional)\b", "", body)
        for stmt in body.split(";"):
            stmt = " ".join(stmt.split())
            if not stmt or UNAVAILABLE.search(stmt):
                continue
            if stmt.startswith("@property"):
                t["members"].update(prop_selectors(stmt))
            elif stmt[:1] in "-+":
                sel = selector(stmt)
                if sel:
                    t["members"].add((stmt[0], sel))
    return types


def flatten(types):
    flat = {}
    for name, t in types.items():
        members, cur, seen = set(t["members"]), t["super"], set()
        while cur and cur in types and cur not in seen:
            seen.add(cur)
            members |= types[cur]["members"]
            cur = types[cur]["super"]
        flat[name] = members
    return flat


def compare(native, native_flat, kmp_flat):
    rows = []
    for name in sorted(native):
        own = {m for m in native[name]["members"] if m[1] not in SKIP_MEMBERS}
        if not own and name not in kmp_flat:
            own = set()
        k = kmp_flat.get(name)
        missing = sorted(f"{s}{sel}" for s, sel in own if k is None or (s, sel) not in k)
        rows.append({"type": name, "kind": native[name]["kind"], "kmp": name if k is not None else None,
                     "members": len(own), "covered": len(own) - len(missing), "missing": missing})
    return rows


def summarize(rows):
    types = len(rows)
    tc = sum(1 for r in rows if r["kmp"])
    members = sum(r["members"] for r in rows)
    mc = sum(r["covered"] for r in rows)
    return {"types": types, "types_covered": tc, "types_percent": round(100 * tc / max(types, 1), 1),
            "members": members, "members_covered": mc, "members_percent": round(100 * mc / max(members, 1), 1)}


def main(native_header, native_root, *kmp_headers):
    # PBM and _: the native SDK's internals; NS, UI...: its categories on system classes
    native = {k: v for k, v in parse(Path(native_header)).items()
              if not k.startswith(("PBM", "_", "NS", "UI", "WK", "SK", "CL", "CA", "AV"))}
    native_flat = flatten(native)
    kmp = {}
    for h in kmp_headers:
        for name, t in parse(Path(h)).items():
            cur = kmp.setdefault(name, {"kind": t["kind"], "super": None, "members": set()})
            cur["members"] |= t["members"]
            cur["super"] = cur["super"] or t["super"]
    kmp_flat = flatten(kmp)
    excluded = {k: v for k, v in jazzy_excluded_types(Path(native_root)).items() if k in native}
    rows = compare({k: v for k, v in native.items() if k not in excluded}, native_flat, kmp_flat)
    excluded_rows = compare({k: native[k] for k in excluded}, native_flat, kmp_flat)
    print(json.dumps({"summary": summarize(rows), "types": rows, "excluded_types": excluded_rows}, indent=1))


if __name__ == "__main__":
    if len(sys.argv) < 4:
        sys.exit(__doc__)
    main(*sys.argv[1:])
