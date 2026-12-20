#!/usr/bin/env python3
"""Opens an issue for each native Prebid Mobile release newer than the one KMP matches.

PREBID_MOBILE_VERSION in gradle.properties is the native release KMP matches. For every non-draft, non-prerelease
release of prebid/prebid-mobile-android and prebid/prebid-mobile-ios above it, this opens one issue (once: an issue
with the same title, open or closed, is enough) holding the release notes, the diff from the matched release
grouped by area, and the checklist for aligning KMP with it.

Environment: GITHUB_TOKEN (issues: write on this repository), GITHUB_REPOSITORY (owner/name, set by Actions).
Usage: scripts/check_native_releases.py [--dry-run]   (--dry-run prints the issues instead of opening them)
Run daily by .github/workflows/native-releases.yml.
"""
import json
import os
import re
import sys
import urllib.error
import urllib.request
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
API = "https://api.github.com"
LABEL = "native-release"
NATIVE = {
    "Android": "prebid/prebid-mobile-android",
    "iOS": "prebid/prebid-mobile-ios",
}
# Where a change in the native repositories lands in KMP, by path prefix (first match wins).
AREAS = [
    ("PrebidMobile/PrebidMobile-core/src/main/java/org/prebid/mobile/api/", "Public API (Android)"),
    ("PrebidMobile/PrebidMobile-core/src/main/java/org/prebid/mobile/rendering/", "Rendering (Android)"),
    ("PrebidMobile/PrebidMobile-core/src/main/", "SDK core (Android)"),
    ("PrebidMobile/PrebidMobile-gamEventHandlers/", "GAM event handlers"),
    ("PrebidMobile/PrebidMobile-admobAdapters/", "AdMob adapters"),
    ("PrebidMobile/PrebidMobile-maxAdapters/", "MAX adapters"),
    ("PrebidMobile/PrebidMobile-nextGenEventHandlers/", "GMA Next-Gen event handlers"),
    ("PrebidMobile/Swift/PrebidMobileRendering/", "Rendering (iOS)"),
    ("PrebidMobile/Swift/", "SDK core (iOS)"),
    ("PrebidMobile/Objc/", "SDK core (iOS, Objective-C)"),
    ("PrebidMobile/Resources/", "Rendering (iOS)"),
    ("EventHandlers/PrebidMobileGAMEventHandlers/", "GAM event handlers"),
    ("EventHandlers/PrebidMobileAdMobAdapters/", "AdMob adapters"),
    ("EventHandlers/PrebidMobileMAXAdapters/", "MAX adapters"),
    ("Example/", "Demo apps"),
    ("InternalTestApp/", "Demo apps"),
]
CHECKLIST = """\
- [ ] Read the release notes and the diff below; note what changes for apps and on the wire.
- [ ] Public API: port new or changed names (`scripts/api_coverage.py`, `website/docs/parity.mdx`).
- [ ] Behavior: port it to shared code in `core/src/commonMain`, platform parts in `androidMain` / `iosMain`, with tests.
- [ ] Bid requests and tracking: re-record the golden files from this release (`scripts/update_golden_requests.sh`,
      `scripts/update_golden_requests_ios.sh`) and review what moved.
- [ ] Adapters: GAM, AdMob and MAX changes in `adapters/android` and `adapters/ios`.
- [ ] Prebid's demo apps: redo `tests/prebid-demos/*.patch` on this release's demos with the migration plugin, so
  `scripts/prebid_demos.sh` builds them (it checks out the release `PREBID_MOBILE_VERSION` names).
- [ ] Docs: `website/docs/platform-differences.mdx` where the platforms now agree or differ, `CHANGELOG.md`.
- [ ] Once Android and iOS are both aligned: set `PREBID_MOBILE_VERSION` in `gradle.properties` and release."""


def request(method, url, body=None):
    """One GitHub API call; JSON in and out. Tests replace this function."""
    headers = {"Accept": "application/vnd.github+json", "X-GitHub-Api-Version": "2022-11-28",
               "User-Agent": "prebid-mobile-kmp-native-releases"}
    token = os.environ.get("GITHUB_TOKEN")
    if token:
        headers["Authorization"] = f"Bearer {token}"
    data = json.dumps(body).encode() if body is not None else None
    if data:
        headers["Content-Type"] = "application/json"
    req = urllib.request.Request(url if url.startswith("http") else API + url, data=data, headers=headers, method=method)
    with urllib.request.urlopen(req, timeout=30) as resp:
        text = resp.read().decode()
        return json.loads(text) if text else None


def version_key(tag):
    """(3, 5, 0) for '3.5.0' or 'v3.5.0'; None for tags that aren't plain versions."""
    m = re.fullmatch(r"v?(\d+)\.(\d+)\.(\d+)", tag.strip())
    return tuple(int(x) for x in m.groups()) if m else None


def matched_version():
    m = re.search(r"^PREBID_MOBILE_VERSION=(\S+)$", (ROOT / "gradle.properties").read_text(), re.M)
    if not m:
        sys.exit("PREBID_MOBILE_VERSION missing from gradle.properties")
    return m.group(1)


def new_releases(repo, current):
    releases = request("GET", f"/repos/{repo}/releases?per_page=50") or []
    found = []
    for r in releases:
        key = version_key(r.get("tag_name", ""))
        if r.get("draft") or r.get("prerelease") or key is None or key <= current:
            continue
        found.append(r)
    return sorted(found, key=lambda r: version_key(r["tag_name"]))


def base_tag(repo, current_text):
    """The native tag of the release KMP matches ('3.5.0' or 'v3.5.0')."""
    for tag in (current_text, f"v{current_text}"):
        try:
            request("GET", f"/repos/{repo}/git/ref/tags/{tag}")
            return tag
        except urllib.error.HTTPError:
            continue
    return None


def area_of(path):
    for prefix, area in AREAS:
        if path.startswith(prefix):
            return area
    if re.search(r"(^|/)(test|tests|Tests|androidTest|PrebidMobileTests)/|Test\.(java|kt|swift)$", path):
        return "Tests"
    return "Other"


def diff_section(repo, base, tag):
    if base is None:
        return f"The tag of the release KMP matches wasn't found in {repo}; compare by hand.\n"
    url = f"https://github.com/{repo}/compare/{base}...{tag}"
    try:
        cmp = request("GET", f"/repos/{repo}/compare/{base}...{tag}")
    except urllib.error.HTTPError as e:
        return f"[Diff {base}...{tag}]({url}) (not read: HTTP {e.code}).\n"
    files = cmp.get("files") or []
    lines = [f"[{cmp.get('total_commits', '?')} commits, {len(files)} files changed: {base}...{tag}]({url})"
             + (" (GitHub lists the first 300 files only)" if len(files) >= 300 else ""), ""]
    by_area = {}
    for f in files:
        by_area.setdefault(area_of(f["filename"]), []).append(f)
    counts = Counter({area: len(fs) for area, fs in by_area.items()})
    for area, n in counts.most_common():
        changed = by_area[area]
        lines.append(f"<details><summary><b>{area}</b>: {n} files, "
                     f"+{sum(f.get('additions', 0) for f in changed)} / -{sum(f.get('deletions', 0) for f in changed)}"
                     f"</summary>\n")
        for f in changed[:80]:
            lines.append(f"- `{f['filename']}` ({f.get('status', 'modified')}, "
                         f"+{f.get('additions', 0)} / -{f.get('deletions', 0)})")
        if len(changed) > 80:
            lines.append(f"- … and {len(changed) - 80} more")
        lines.append("\n</details>")
    return "\n".join(lines) + "\n"


def issue_body(platform, repo, release, current_text, base):
    notes = (release.get("body") or "_No release notes._").strip()
    if len(notes) > 20_000:
        notes = notes[:20_000] + "\n\n… (cut: see the release)"
    body = f"""\
Prebid Mobile **{platform} {release['tag_name']}** is out ({release.get('published_at', '')[:10]}). KMP matches
**{current_text}** (`PREBID_MOBILE_VERSION`).

Release: {release['html_url']}

## Checklist

{CHECKLIST}

## Diff from {current_text}

{diff_section(repo, base, release['tag_name'])}
## Release notes

{notes}

---
Opened by `scripts/check_native_releases.py` (`.github/workflows/native-releases.yml`).
"""
    return body[:65_000]


def existing_titles(self_repo):
    titles, page = set(), 1
    while True:
        issues = request("GET", f"/repos/{self_repo}/issues?state=all&labels={LABEL}&per_page=100&page={page}") or []
        titles.update(i["title"] for i in issues)
        if len(issues) < 100:
            return titles
        page += 1


def ensure_labels(self_repo, labels):
    for name, color, description in labels:
        try:
            request("POST", f"/repos/{self_repo}/labels", {"name": name, "color": color, "description": description})
        except urllib.error.HTTPError as e:
            if e.code != 422:  # 422: it exists already
                raise


def main(argv):
    dry_run = "--dry-run" in argv
    current_text = matched_version()
    current = version_key(current_text)
    self_repo = os.environ.get("GITHUB_REPOSITORY")
    if not dry_run and not self_repo:
        sys.exit("GITHUB_REPOSITORY is not set (owner/name of this repository)")

    planned = []
    for platform, repo in NATIVE.items():
        releases = new_releases(repo, current)
        print(f"{repo}: {len(releases)} release(s) newer than {current_text}")
        if not releases:
            continue
        base = base_tag(repo, current_text)
        for release in releases:
            title = f"Align with native {platform} Prebid Mobile {release['tag_name']}"
            planned.append((platform, title, issue_body(platform, repo, release, current_text, base)))

    if dry_run:
        for platform, title, body in planned:
            print(f"\n=== {title} [{LABEL}, {platform.lower()}]\n{body}")
        return 0

    known = existing_titles(self_repo) if planned else set()
    todo = [p for p in planned if p[1] not in known]
    if todo:
        ensure_labels(self_repo, [(LABEL, "5319e7", "A native Prebid Mobile release to align KMP with"),
                                  ("android", "3ddc84", "Android"), ("ios", "0a84ff", "iOS")])
    for platform, title, body in todo:
        issue = request("POST", f"/repos/{self_repo}/issues",
                        {"title": title, "body": body, "labels": [LABEL, platform.lower()]})
        print(f"Opened #{issue['number']}: {title}")
    for platform, title, _ in planned:
        if title in known:
            print(f"Already there: {title}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
