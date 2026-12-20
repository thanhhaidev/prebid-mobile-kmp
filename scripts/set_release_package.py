#!/usr/bin/env python3
"""Points Package.swift at a release: sets `release` to the version and the checksums of its zips.

Usage: scripts/set_release_package.py <version> <PrebidMobileKMP zip checksum> <OMSDK zip checksum>
Run by .github/workflows/release.yml before it commits and tags the release.
"""
import re
import sys
from pathlib import Path

version, kmp, omsdk = sys.argv[1:4]
for value in (kmp, omsdk):
    if not re.fullmatch(r"[0-9a-f]{64}", value):
        sys.exit(f"not a SHA-256 checksum: {value}")
if not re.fullmatch(r"\d+\.\d+\.\d+(-[0-9A-Za-z.]+)?", version):
    sys.exit(f"not a version: {version}")

path = Path(__file__).resolve().parent.parent / "Package.swift"
text = path.read_text()
pattern = re.compile(r"^let release: \(version: String, kmpChecksum: String, omsdkChecksum: String\)\? = .*$", re.M)
if len(pattern.findall(text)) != 1:
    sys.exit("Package.swift: the `let release` line is missing")
line = (f'let release: (version: String, kmpChecksum: String, omsdkChecksum: String)? = '
        f'(version: "{version}", kmpChecksum: "{kmp}", omsdkChecksum: "{omsdk}")')
path.write_text(pattern.sub(line, text))
print(line)
