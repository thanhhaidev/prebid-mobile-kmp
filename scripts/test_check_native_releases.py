#!/usr/bin/env python3
"""Tests scripts/check_native_releases.py against fake GitHub API responses (no network)."""

import importlib.util, json, sys, urllib.error
from pathlib import Path
spec = importlib.util.spec_from_file_location("cnr", Path(__file__).resolve().parent / "check_native_releases.py"); m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m)
calls = []
existing = {"Align with native Android Prebid Mobile 3.6.0"}
def fake(method, url, body=None):
    calls.append((method, url, body))
    if "/releases" in url:
        if "android" in url:
            return [{"tag_name": "3.6.0", "html_url": "https://x/a360", "body": "## Fixes\n- a", "published_at": "2026-12-01T00:00:00Z"},
                    {"tag_name": "3.7.0", "html_url": "https://x/a370", "body": "notes 3.7", "published_at": "2026-12-15T00:00:00Z"},
                    {"tag_name": "3.8.0-beta", "prerelease": True}, {"tag_name": "3.9.0", "draft": True},
                    {"tag_name": "3.5.0"}, {"tag_name": "3.4.2"}]
        return [{"tag_name": "3.5.0"}, {"tag_name": "nightly"}, {"tag_name": "3.6.1", "html_url": "https://x/i361", "body": None, "published_at": "2026-12-10T00:00:00Z"}]
    if "/git/ref/tags/" in url:
        if url.endswith("/3.5.0"): return {}
        raise urllib.error.HTTPError(url, 404, "nf", {}, None)
    if "/compare/" in url:
        if "android" in url:
            return {"total_commits": 12, "files": [
                {"filename": "PrebidMobile/PrebidMobile-core/src/main/java/org/prebid/mobile/api/rendering/BannerView.java", "additions": 5, "deletions": 1},
                {"filename": "PrebidMobile/PrebidMobile-core/src/main/java/org/prebid/mobile/rendering/x.java", "additions": 2},
                {"filename": "PrebidMobile/PrebidMobile-core/src/test/java/org/prebid/mobile/FooTest.java", "additions": 9},
                {"filename": "PrebidMobile/PrebidMobile-maxAdapters/src/main/A.java", "status": "added"}]}
        return {"total_commits": 3, "files": [{"filename": "EventHandlers/PrebidMobileGAMEventHandlers/G.swift"}, {"filename": "PrebidMobile/Swift/PrebidMobileRendering/R.swift"}, {"filename": "README.md"}]}
    if "/issues?" in url:
        return [{"title": t} for t in existing]
    if url.endswith("/labels"):
        if body["name"] == "android": raise urllib.error.HTTPError(url, 422, "exists", {}, None)
        return {}
    if url.endswith("/issues") and method == "POST":
        return {"number": 40 + len([c for c in calls if c[1].endswith('/issues') and c[0] == 'POST'])}
    raise AssertionError(url)
m.request = fake
import os; os.environ["GITHUB_REPOSITORY"] = "me/prebid-mobile-kmp"
failures = 0
def check(c, what):
    global failures
    print(("ok   " if c else "FAIL ") + what); failures += (not c)
assert m.main([]) == 0
posts = [c for c in calls if c[0] == "POST" and c[1].endswith("/issues")]
titles = [c[2]["title"] for c in posts]
check(titles == ["Align with native Android Prebid Mobile 3.7.0", "Align with native iOS Prebid Mobile 3.6.1"], f"opens new releases only, oldest first: {titles}")
check(all(c[2]["labels"][0] == "native-release" for c in posts) and posts[1][2]["labels"][1] == "ios", "labels")
a = posts[0][2]["body"]
check("3.5.0...3.7.0" in a and "12 commits, 4 files" in a, "compare link from the matched tag")
check("Public API (Android)" in a and "Rendering (Android)" in a and "Tests" in a and "MAX adapters" in a, "files grouped by area")
check("- [ ] Once Android and iOS are both aligned" in a and "notes 3.7" in a, "checklist and release notes")
i = posts[1][2]["body"]
check("GAM event handlers" in i and "Rendering (iOS)" in i and "_No release notes._" in i, "iOS areas, empty notes")
check(not any("3.8.0" in t or "3.9.0" in t or "3.6.0" in t for t in titles), "skips prerelease, draft, already opened")
calls.clear(); existing |= set(titles)
m.main([]); check(not [c for c in calls if c[0] == "POST"], "second run opens nothing")
calls.clear(); m.main(["--dry-run"]); check(not [c for c in calls if c[0] == "POST"] and not [c for c in calls if "/issues?" in c[1]], "dry run writes nothing")
check(m.version_key("v3.10.2") == (3, 10, 2) and m.version_key("3.10.2") > m.version_key("3.9.9") and m.version_key("3.6.0-rc1") is None, "version order")
print("failed", failures); sys.exit(failures)
