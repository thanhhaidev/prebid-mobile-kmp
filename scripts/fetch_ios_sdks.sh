#!/usr/bin/env bash
# Downloads the Google Mobile Ads and AppLovin xcframeworks the iOS adapters compile against into third_party/ios-sdks
# (see its README), checks their SHA-256 and unpacks them. Does nothing for an SDK already there. They are the
# vendors' own downloads, under their terms, so they are fetched rather than kept in the repository.
set -euo pipefail
cd "$(dirname "$0")/../third_party/ios-sdks"

fetch() { # <folder> <framework> <url> <sha256>
  local folder=$1 framework=$2 url=$3 sha=$4 zip
  if [ -d "$folder/$framework" ]; then echo "$framework: already there"; return; fi
  mkdir -p "$folder-dl" "$folder"
  zip="$folder-dl/$(basename "$url")"
  [ -f "$zip" ] || curl -fsSL --retry 3 -o "$zip" "$url"
  echo "$sha  $zip" | shasum -a 256 -c -
  unzip -q -o "$zip" -d "$folder"
  [ -d "$folder/$framework" ] || { echo "$framework not in $zip" >&2; exit 1; }
}

fetch gma GoogleMobileAds.xcframework \
  https://dl.google.com/googleadmobadssdk/9721b8258709181c/googlemobileadsios-spm-13.13.0.zip \
  9721b8258709181c07ccb886f1acb60d2675e56992f70ef0780161ef2cee555b
fetch applovin AppLovinSDK.xcframework \
  https://artifacts.applovin.com/ios/com/applovin/applovin-sdk/AppLovinSDK-13.7.1.xcframework.zip \
  ab8487cd0506da4d9b48c8f38b8e1186937a1308377973eb252f0f4d6bab30c8
