# Third-party iOS SDKs for the Swift adapters

The binaries the iOS adapters (`adapters/ios`) compile and link against during development. They are the vendors'
own downloads, unpacked; the zips are kept next to them.

| Folder | SDK | Downloaded from | SHA-256 of the zip |
|---|---|---|---|
| `gma/GoogleMobileAds.xcframework` | Google Mobile Ads 13.13.0 (static) | `https://dl.google.com/googleadmobadssdk/9721b8258709181c/googlemobileadsios-spm-13.13.0.zip` (the zip of Google's own Swift package) | `9721b8258709181c07ccb886f1acb60d2675e56992f70ef0780161ef2cee555b` |
| `applovin/AppLovinSDK.xcframework` | AppLovin SDK 13.7.1 (dynamic) | `https://artifacts.applovin.com/ios/com/applovin/applovin-sdk/AppLovinSDK-13.7.1.xcframework.zip` (the zip of AppLovin's own Swift package) | `ab8487cd0506da4d9b48c8f38b8e1186937a1308377973eb252f0f4d6bab30c8` |

Google Mobile Ads 13.13 does not link Google's UserMessagingPlatform, so it is not needed here.

`scripts/fetch_ios_sdks.sh` downloads them, checks the SHA-256 and unpacks them (CI does the same). By hand:

```bash
cd third_party/ios-sdks
mkdir -p gma-dl applovin-dl gma applovin
curl -fsSL -o gma-dl/googlemobileadsios-spm-13.13.0.zip https://dl.google.com/googleadmobadssdk/9721b8258709181c/googlemobileadsios-spm-13.13.0.zip
curl -fsSL -o applovin-dl/AppLovinSDK-13.7.1.xcframework.zip https://artifacts.applovin.com/ios/com/applovin/applovin-sdk/AppLovinSDK-13.7.1.xcframework.zip
shasum -a 256 gma-dl/*.zip applovin-dl/*.zip
unzip -q gma-dl/*.zip -d gma && unzip -q applovin-dl/*.zip -d applovin
```

They are not kept in the repository (`.gitignore`). Apps get these SDKs from Google and AppLovin themselves (their
Swift packages or CocoaPods); a release's `Package.swift` depends on those packages instead of these folders. Both SDKs are under their
vendors' terms, not this repository's license.
