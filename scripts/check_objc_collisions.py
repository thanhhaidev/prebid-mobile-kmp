#!/usr/bin/env python3
"""Fails when a Swift module's @objc member has the selector of a Kotlin member of the same class.

The `PrebidMobile` Swift module extends Kotlin classes. An @objc member whose Objective-C selector the Kotlin class
already has replaces Kotlin's method at run time: a getter that reads the Kotlin property then calls itself. Swift
only reports the clash when the Swift names match, so this compares the generated headers.

Usage: scripts/check_objc_collisions.py <PrebidMobileKMP.h> <Swift module -Swift.h>...
"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from objc_coverage import parse  # noqa: E402


def main(kmp_header, *swift_headers):
    kmp = parse(Path(kmp_header))

    def kotlin_members(name):
        out, seen = set(), set()
        while name in kmp and name not in seen:
            seen.add(name)
            out |= kmp[name]["members"]
            name = kmp[name]["super"]
        return out

    clashes = []
    for h in swift_headers:
        for name, t in parse(Path(h)).items():
            if name not in kmp:
                continue
            for kind, sel in sorted(t["members"] & kotlin_members(name)):
                clashes.append(f"{Path(h).name}: {kind}[{name} {sel}]")
    for c in clashes:
        print(c)
    sys.exit(1 if clashes else 0)


if __name__ == "__main__":
    main(*sys.argv[1:])
