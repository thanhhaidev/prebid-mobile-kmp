# Prebid Mobile KMP: kiến trúc và lộ trình

## Mục tiêu

Thay 2 repo (`prebid-mobile-android` khoảng 54k dòng Java/Kotlin, `prebid-mobile-ios` khoảng 40k dòng Swift)
bằng một codebase Kotlin Multiplatform. Logic chỉ viết một lần; mỗi nền tảng chỉ giữ phần thật sự phụ thuộc OS.

Không thể bỏ hẳn code native: WebView/WKWebView, video player, OM SDK và adapter GAM/AdMob/MAX đều là API
riêng của từng nền tảng. Mục tiêu thực tế là **phần lớn logic dùng chung, lớp native mỏng** và chỉ một repo,
một CI, một lần review cho mỗi thay đổi.

## Hiện trạng

- Bản **1.0.0** khớp Prebid Mobile **3.5.0** trên cả Android và iOS. Code đã xong; **chưa phát hành** lên Maven
  Central và Swift package (xem [Việc tiếp theo](#việc-tiếp-theo)).
- Các phase bên dưới là kế hoạch ban đầu và ghi lại cách làm từng phần; số test trong từng phase là số lúc phase
  đó xong. Những gì làm thêm sau phase 4b (golden test, phần còn lại của MRAID 3.0, in-app browser, dừng quảng cáo
  khi app không active...) nằm trong `CHANGELOG.md`.
- Roadmap công khai: `website/docs/roadmap.mdx`. Danh sách khác biệt đầy đủ: `website/docs/platform-differences.mdx`.

## Kiến trúc

```
                ┌─────────────────────────── commonMain ───────────────────────────┐
 Public API ──▶ │ PrebidMobile · TargetingParams · AdUnit (Banner/Interstitial/...) │
                │ BidFetcher ─▶ BidRequestBuilder (ORTB 2.6) ─▶ HttpTransport ─┐   │
                │ BidResponse (winner/filter) ◀──────────────────────────────────┘   │
                │ TargetingApplication · LocalCache · UserConsent · OrtbMerger       │
                └──────────────┬──────────────────────────────────┬───────────────────┘
                     expect/actual + interface PlatformServices
                ┌──────────────▼─────────────┐   ┌────────────────▼───────────────┐
                │ androidMain                │   │ iosMain                        │
                │ HttpURLConnection          │   │ NSURLSession                   │
                │ Build/DisplayMetrics       │   │ UIDevice/UIScreen/uname        │
                │ AdvertisingIdClient (refl.)│   │ ASIdentifierManager + ATT      │
                │ SharedPreferences (IAB)    │   │ NSUserDefaults (IAB)           │
                │ GAM Request/Builder/Bundle │   │ GAMRequest (KVC), NSDictionary │
                └────────────────────────────┘   │ API closure cho Swift          │
                                                 └────────────────────────────────┘
```

Quyết định chính:

- **Không dùng Ktor.** HTTP là một interface nhỏ có 2 bản cài đặt, để app của publisher không bị xung đột
  phiên bản Ktor/OkHttp. Chỉ phụ thuộc `kotlinx-coroutines-core` và `kotlinx-serialization-json` (không cần plugin).
- **Không link Google Mobile Ads vào core.** Android gọi GAM qua reflection (giống SDK gốc); iOS dùng KVC trên
  `customTargeting`.
- **`PlatformServices` là một interface**, nên test dùng bản giả (fake) và cùng một bộ test chạy trên cả JVM
  lẫn iOS simulator.
- **Giữ package `org.prebid.mobile` và tên class của Android** (`PrebidMobile`, `TargetingParams`, `BannerAdUnit`,
  `ResultCode`...) để publisher Android chuyển sang mà hầu như không phải sửa code.

## Phase 1: đã xong

Original API (header bidding cho GAM hoặc ad server bất kỳ):

- Cấu hình: account, host, stored request/response, custom header, timeout, debug, includewinners/bidderkeys,
  filterOutUncachedBids, EIDs placement, status check khi init.
- Ad unit: Banner (nhiều size, banner+video), Interstitial (min size %), Rewarded, In-stream video, Native
  (asset/event tracker, cache cục bộ `hb_cache_id_local`), auto refresh (giới hạn 30 đến 120 giây).
- Request ORTB 2.6 giống `BasicParameterBuilder`/`AppInfo`/`DeviceInfo`/`UserConsent` của Android, gồm cả
  merge ORTB config (global/imp) có loại bỏ trường nhạy cảm.
- Consent: TCF v2 (gdprApplies, TCString, purpose 1 cho IFA, `trustGDPRApplies`), USP, GPP, COPPA.
- Response: chọn bid thắng theo `hb_pb`/`hb_bidder`/`hb_cache_id`, lọc bid chưa cache và đẩy bid tốt nhất lên,
  map lỗi Prebid Server sang `ResultCode`.
- Test: 25 test trong `commonTest` (khi kết thúc phase 1), pass trên cả Android JVM và iOS simulator, gồm 2 test end-to-end qua network
  stack thật với mock server. Swift API được typecheck với XCFramework.

## Phase 2: đã xong

- `PrebidAdUnit` + `PrebidRequest` (multiformat banner/video/native, interstitial, rewarded), giống
  `MultiformatAdUnitFacade` của Android.
- `BidInfo` có thêm `price`, `currency`, `creativeId`, `adId`, `requestId`, `isTopBidFiltered`; key sự kiện trùng với
  Android (`ext.prebid.events.win`/`imp`).
- SharedID (`pubcid.org`): mỗi phiên một id, chỉ lưu lại giữa các phiên khi có consent purpose 1.
- `ExtendedIdProvider`: id tĩnh, rồi SharedID, rồi provider theo thứ tự đăng ký. Provider không được lặp `source` đã
  có; provider ném lỗi thì bỏ qua (log chỉ ghi tên class của lỗi, không ghi message vì có thể chứa id).
- `shareGeoLocation`: `device.geo` lấy từ vị trí gần nhất, chỉ khi app đã có quyền; SDK không tự bật cập nhật vị trí.
- Timeout động: response đầu tiên có `ext.tmaxrequest` thì timeout thành
  `min(thời gian mạng + tmax + 200, 2000)`, trừ khi publisher đã tự đặt timeout.
- `PrebidEventDelegate.onBidResponse(request, response)`; win notice native (`nurl`, `events.win`) gửi khi `PrebidNativeAd.create` đọc quảng cáo, như iOS.
- 38 test, pass trên Android JVM và iOS simulator (gồm end-to-end qua network stack thật).

Cố ý không port: `ContentObject`/user data (bản gốc đã chuyển sang ORTB config). `device.geo.country` để Prebid
Server tự suy ra.

## Phase 2b: đã xong

- Impression tracker (`activatePrebidImpressionTracker`, `activateInterstitialPrebidImpressionTracker`):
  - Phần chung: chờ web view, đọc `hb_cache_id` trong HTML (regex `hb_cache_id\W+…` của iOS, chịu được HTML bị
    escape kiểu `evaluateJavascript` của Android), chỉ gửi `burl` một lần khi đúng creative thắng và có phần
    hiện trên màn hình. Banner reload sang web view mới thì kiểm tra lại. Bid video thì bỏ qua.
  - Phần native: tìm `WebView`/`WKWebView`, chạy `document.body.innerHTML`, tính phần diện tích đang hiện,
    theo dõi màn hình mới (activity resume / view controller được present).
- `PrebidNativeAd`: đọc bid native từ cache local, title/ảnh/data, `link` và click tracker, `eventtrackers`
  (chỉ image pixel cho impression / viewable) + `imptrackers`, thay macro `${AUCTION_PRICE}` và
  `${AUCTION_PRICE:B64}`, impression khi ≥ 50% hiện trong 1 giây, `onAdExpired` khi cache hết hạn.
- SKAdNetwork (iOS): `imp.ext.skadn` gồm `versions` (theo phiên bản iOS), `sourceapp`
  (`TargetingParams.sourceapp`) và `skadnetids` đọc từ `SKAdNetworkItems` trong Info.plist; chỉ gửi khi có cả
  hai, như `SKAdNetworksParameterBuilder` của iOS.
- XCFramework tự khai báo link WebKit/UIKit/CoreLocation…, app không phải thêm. Đã link thử một binary Swift.
- 51 test chung pass trên Android JVM và iOS simulator, thêm 1 test riêng iOS.

`supportSKOverlay` (SKOverlay của StoreKit cho interstitial) đã làm ở phase 3c.

## Phase 3a: đã xong (rendering HTML + MRAID)

- Request của rendering API: `imp.displaymanager`/`displaymanagerver`, `banner.api` [3,5], không có
  `ext.prebid.cache`. Response không lọc bid chưa cache, vì SDK render thẳng từ `adm`.
- Win notice (như Android): gọi URL cache (`hb_cache_id` rồi `hb_uuid`), `nurl`, `events.win`; bid không có `adm`
  thì lấy markup từ câu trả lời đầu tiên. Impression (như iOS): `burl` và `events.imp` khi creative lần đầu hiện
  trên màn hình.
- MRAID 2.0 (sau này lên 3.0), phần chung: một `mraid.js` dùng cho cả hai nền tảng, state machine (`loading`/`default`/`expanded`/
  `resized`/`hidden`), lệnh `open`/`close`/`expand`/`resize`, kiểm tra luật resize và vùng đóng 50dp,
  sự kiện viewable/size/position. Phần native chỉ còn web view, bridge JS và cách hiển thị expand/resize.
- `BannerView` (refresh 30–120 s, chỉ refresh khi đang hiện và không expand) và `InterstitialRenderingAdUnit`
  (Activity riêng trên Android, view controller full screen trên iOS, nút đóng trong safe area, phím Back).
- Exposure tính phần bị view khác đè lên (như `ViewExposureChecker` của SDK gốc). Lỗi này được phát hiện khi chạy
  demo trên emulator: action bar che banner (edge-to-edge) mà impression vẫn bắn.
- App demo cho cả hai nền tảng (`samples/android-demo`, `samples/ios-rendering-demo`) chạy với mock server. Đã kiểm
  tra tay trên iOS simulator và Android emulator: hiển thị, click, `mraid.close`, expand/thu lại, resize,
  interstitial, các URL win/impression mà server nhận được.
- 68 test chung pass trên Android JVM, 69 trên iOS simulator.

## Phase 3b: đã xong (video VAST và rewarded)

- Parser XML nhỏ viết tay (CDATA, entity, namespace, giới hạn độ sâu), không thêm thư viện. Parser VAST 2–4:
  InLine/Wrapper, Impression, Error, Linear (Duration, `skipoffset`, MediaFiles, TrackingEvents, VideoClicks),
  Companion (HTML/IFrame/Static).
- Resolver: theo wrapper tối đa 5 tầng, gộp impression/tracking/click của wrapper với inline, chọn media file có
  độ phân giải lớn nhất trong các MIME nền tảng phát được, chọn end card (HTML > iframe > static, rồi kích thước).
  Mã lỗi VAST 100/101/301/302/303/402/403/405 gửi tới các URL `<Error>` với macro `[ERRORCODE]`, `[CACHEBUSTING]`.
- Request video của rendering API: mimes theo nền tảng, protocols [2,5], linearity 1, playbackend 1 (interstitial)
  hoặc 2, plcmt 3 và placement 5 cho interstitial, delivery [3]; `VideoParameters` của publisher được ưu tiên.
- `VideoSession` chung: phát khi đang hiện (banner: từ 50 %), dừng khi bị che, tracking start/quartile/progress/
  complete/pause/resume/mute/unmute/skip/closeLinear/click. Logic chạy theo vòng kiểm tra 100 ms nên giống nhau trên
  hai nền tảng; phần native chỉ là player (`MediaPlayer` + `TextureView`, `AVPlayer` + `AVPlayerLayer`).
- `FullScreenSession` chung cho interstitial và rewarded: skip delay (VAST `skipoffset`, không thì `skipDelay`
  mặc định 10 s, tối đa 30 s; video ngắn hơn thì đóng được khi hết), end card sau video hoặc khi skip, luật `rwdd`
  của bid (reward theo playback event/time, HTML theo thời gian hoặc URL sự kiện, `postrewardtime`, `autoclose`).
  Màn hình native chỉ hiển thị web view/player và hai nút (đóng/đếm ngược, âm thanh).
- API mới: `RewardedAdUnit` + `RewardedAdUnitListener.onUserEarnedReward(reward)`, `Reward`;
  `InterstitialRenderingAdUnit(…, adUnitFormats)` với `skipDelay`, `isMuted`, `isSoundButtonVisible`,
  `videoParameters`; `BannerView.adUnitFormats` cho video trong banner (tắt tiếng, nút âm thanh, end card).
- Lỗi tìm được khi chạy trên emulator Android 16: Back không gọi `onBackPressed()` khi target SDK 36 (predictive
  back), hệ thống đóng thẳng activity nên rewarded bị bỏ qua được. Đã chuyển sang `OnBackInvokedCallback`.
- Mock server có thêm các cấu hình VAST (interstitial có end card, wrapper, rewarded có `rwdd`, rewarded HTML,
  video banner) và phát file mp4 có hỗ trợ Range (AVPlayer cần). Đã kiểm tra tay trên iOS simulator và Android
  emulator: phát video, đếm ngược, skip sang end card, click end card, rewarded (reward, nút đóng sau
  `postrewardtime`, Back không đóng sớm), wrapper, banner video dừng khi bị full screen che.
- 84 test chung pass trên Android JVM, 85 trên iOS simulator (16 test mới cho XML/VAST/video/rewarded).

## Phase 3c: đã xong (OM SDK, SKAdNetwork, SKOverlay, plugin renderer)

- OM SDK 1.4.1 của IAB (bản build cho partner `Prebidorg`) nằm trong `third_party/omsdk`: Android là `classes.jar`
  lấy từ AAR của repo Android (AGP đóng gói nó vào `libs/` của AAR), iOS là xcframework động dùng qua cinterop.
  File JS của OM SDK được build task `generateOmsdkJs` biên dịch thành một object Kotlin, dùng chung hai nền tảng.
- Phần chung: interface `OpenMeasurement`/`MeasurementSession`, logic khi nào tạo session, impression, sự kiện media
  nằm trong `DisplaySession`, `VideoSession`, `FullScreenSession`. Phần native chỉ gọi API OM SDK của từng nền tảng.
  - HTML: chèn script OM vào creative, tạo session khi trang tải xong, impression khi creative lên màn hình.
  - Video: session native với các script `<AdVerifications>` của VAST (cả trong `<Extensions>` và từ wrapper),
    sự kiện start/quartile/complete/pause/resume/skip/volume/click, trạng thái fullscreen cho interstitial.
  - Nút đóng và nút âm thanh của SDK là friendly obstruction. `finish()` khi đóng; web view hủy sau 1 s.
  - Request: `banner.api` [3,5,7], `source.ext.omidpn`/`omidpv` mặc định `Prebid` và phiên bản SDK (sau này
    `omidpv` mặc định là phiên bản Prebid Mobile, như native).
- SKAdNetwork khi Prebid tự render (iOS, như SDK gốc): đọc `ext.skadn` của bid; fidelity 0 tạo SKAdImpression
  (start khi hiện, end sau 5 s); fidelity 1 mở trang sản phẩm StoreKit thay cho URL click. Logic chung, phần native
  là `IosStoreKit`.
- `supportSKOverlay` cho interstitial và rewarded: gửi `imp.ext.skadn.skoverlay = 1`; hiện SKOverlay sau `delay`
  (HTML, video không có end card) hoặc `endcarddelay` (end card), vị trí theo `pos`, đóng cùng quảng cáo.
- Plugin renderer (như Android): `PrebidMobilePluginRenderer`, `PrebidMobilePluginRegister`; request gửi
  `ext.prebid.sdk.renderers` khi có plugin hỗ trợ ad unit; bid có `ext.prebid.meta.rendererName/Version` khớp thì
  plugin vẽ (banner hoặc interstitial), plugin trả `null` thì SDK tự render. Viết plugin được bằng cả Kotlin và Swift.
- Kiểm tra trên máy thật (simulator iPhone 17 Pro, emulator Android 16) với mock server:
  - OM SDK chạy thật: trong creative có `omid`/`omidBridge`; OM SDK tải và chạy verification script của VAST trên
    cả hai nền tảng (web view trên Android, JavaScript context không có DOM trên iOS); log không có lỗi OM. Script
    của mock nghe OM service như script của bên đo lường và báo về: video interstitial có một session duy nhất, nhận
    impression, quartile, click trên end card, và kết thúc khi đóng ad, trên cả hai nền tảng.
  - iOS: SKOverlay hiện sau 2 s ở đáy màn hình, click mở StoreKit, đóng quảng cáo thì overlay biến mất. StoreKit báo
    lỗi với chữ ký giả của mock, đúng như mong đợi.
  - Plugin viết bằng Swift và bằng Kotlin vẽ banner; request có `PrebidRenderer@3.5.0+DemoRenderer@1.0` (3.5.0 là `prebidMobileVersion`).
  - Lỗi tìm được khi chạy demo: StoreKit không tải được trang sản phẩm thì để lại màn hình trống che quảng cáo. Giờ
    SDK tự đóng nó.
- App iOS phải link và nhúng `OMSDK_Prebidorg.framework` (framework Kotlin là static). `run_ios_demo.sh` làm mẫu.
  Nay Swift package tự nhúng; chỉ app link XCFramework bằng tay mới phải tự làm.
- 95 test pass trên Android JVM, 96 trên iOS simulator (11 test mới cho OM, SKAdNetwork, SKOverlay, plugin).

Chưa làm trong phase 3, cập nhật sau: in-app browser, MRAID 3, two-part expand và `PluginEventListener` đã làm sau.
VPAID/SIMID không phát, như cả hai SDK native. Vẫn chưa có: VAST `Icon`/AdChoices, video có vị trí (`<Extensions>`).

## Phase 4: đã xong trên Android (adapter GAM, AdMob, MAX)

- Toàn bộ logic quyết định nằm trong `prebid-mobile-kmp`, test chung hai nền tảng:
  - `AdServerBannerEventHandler`, `AdServerInterstitialEventHandler`: logic GAM. Có bid Prebid (giá > 0) thì chờ app
    event `PrebidAppEvent` tối đa 600 ms sau khi GAM tải xong; có event thì Prebid thắng, hết giờ thì quảng cáo của
    GAM thắng. Banner GAM được giữ lại để dùng lần sau, manual impression như SDK gốc. Rewarded của GAM nhận ra line
    item của Prebid qua metadata `AdTitle`.
  - `BannerView`, `InterstitialRenderingAdUnit`, `RewardedAdUnit` nhận event handler: gửi bid cho ad server, Prebid
    thắng thì tự render (gửi win notice lúc đó), ad server thắng thì hiện view/quảng cáo của ad server. Ad server lỗi
    mà có bid Prebid thì render bid Prebid; không có bid thì báo `NO_BIDS` kèm trạng thái của cả hai.
  - Mediation: `MediationBannerAdUnit`, `MediationInterstitialAdUnit`, `MediationRewardedAdUnit` đấu giá rồi để bid
    lại trong `PrebidMediation` theo response id (tối đa 20, sống 1 phút); delegate đưa response id vào extras của
    request AdMob/MAX. Adapter kiểm tra tham số line item khớp keyword rồi lấy bid ra để render.
- Module Android mỏng, giữ tên class của SDK gốc để cấu hình AdMob/MAX cũ vẫn chạy: `prebid-mobile-kmp-gam-event-handlers`
  (`play-services-ads` 25.5), `prebid-mobile-kmp-admob-adapters` (cùng SDK), `prebid-mobile-kmp-max-adapters` (`applovin-sdk` 13.1). Hai module Google cần
  minSdk 24 do `play-services-ads` 25 yêu cầu; core vẫn 23.
- `prebid-mobile-kmp-next-gen-event-handlers`: event handler GAM cho app dùng GMA Next-Gen SDK (`ads-mobile-sdk` 1.2.1,
  minSdk 24), giữ tên class native (`NextGenBannerEventHandler`…). Original API nhận builder request của Next-Gen.
  CI build app `PrebidNextGenDemo` của Prebid đã migrate; đã chạy thật trên emulator (banner, interstitial,
  rewarded, cả khi Prebid thắng lẫn khi GAM thắng, và native In-App của Original API).
- Chạy thật trên emulator Android 16 với server test công khai của Prebid và ad unit của app demo Prebid:
  - GAM banner và interstitial: GAM trả line item Prebid, app event `PrebidAppEvent` đến, Prebid thắng và render.
  - GAM rewarded: GAM trả lỗi nội bộ (mã 0) cho ad unit này nên SDK render bid Prebid; video chạy hết, nhận reward
    `SuperDollars 10`, end card có nút đóng.
  - AdMob banner và interstitial: AdMob gọi đúng `org.prebid.mobile.admob.PrebidBannerAdapter` /
    `PrebidInterstitialAdapter` của bản KMP, quảng cáo hiện, có impression.
  - MAX: chỉ build và compile, chưa chạy thật (ad unit MAX gắn với package của app demo gốc).
- Swift dùng được toàn bộ API mới (typecheck `samples/swift-typecheck/AdServerUsage.swift`): tự viết event handler,
  factory cho `AdServerBannerEventHandler`, delegate mediation, `fetchDemand { }`.
- 108 test pass trên Android JVM, 109 trên iOS simulator (13 test mới).

## Phase 4b: đã xong (adapter iOS)

- Ba module Swift mỏng trong `adapters/ios`, cùng tên module và tên class với SDK iOS gốc, chỉ gọi SDK của bên thứ
  ba; quyết định vẫn do `prebid-mobile-kmp` (framework Kotlin không chia sẻ kiểu với framework Kotlin khác nên adapter iOS
  phải viết bằng Swift):
  - `PrebidMobileGAMEventHandlers`: `GAMBannerEventHandler(adUnitID:validGADAdSizes:)`,
    `GAMInterstitialEventHandler(adUnitID:)`, `GAMRewardedEventHandler(adUnitID:)`, có
    `adManagerRequestConfiguration`. Rewarded nhận line item Prebid qua metadata `AdTitle`, kể cả khi metadata đến
    sau (`adMetadataDidChange`).
  - `PrebidMobileAdMobAdapters`: `PrebidAdMobBannerAdapter`, `PrebidAdMobInterstitialAdapter`,
    `PrebidAdMobRewardedAdapter` và `AdMobMediationBannerUtils/InterstitialUtils/RewardedUtils(gadRequest:)`. Response
    id nằm trong custom event extras của request, keyword của bid nằm trong `keywords`.
  - `PrebidMobileMAXAdapters`: `PrebidMAXMediationAdapter` và `MAXMediationBannerUtils(adView:)`,
    `MAXMediationInterstitialUtils(interstitialAd:)`, `MAXMediationRewardedUtils(rewardedAd:)`.
- `Package.swift` ở gốc repo: target nhị phân cho XCFramework Kotlin, OM SDK, Google Mobile Ads 13.13 và AppLovin
  13.7.1 (bản tải về nằm trong `third_party/ios-sdks`, có SHA-256), cộng ba target Swift. `xcodebuild` build được cho
  cả simulator lẫn thiết bị.
- Chạy thật trên simulator iPhone 17 Pro (iOS 26.4) với server test công khai của Prebid và ad unit của app demo iOS
  của Prebid (lúc đó là `samples/ios-adapters-demo`, nay đã gộp vào app demo mới `samples/ios-demo`):
  - GAM banner và interstitial: log `GAM: Prebid won (app event)`, quảng cáo Prebid hiện, interstitial đóng được.
  - GAM rewarded: GAM trả "No ad to show" (mã 1) nên SDK render bid Prebid; video chạy hết, nhận reward
    `SuperDollars 10`, tự đóng.
  - AdMob banner, interstitial, rewarded: AdMob nạp bằng `PrebidAdMobBannerAdapter` /
    `PrebidAdMobInterstitialAdapter` / `PrebidAdMobRewardedAdapter` của bản KMP, có impression, rewarded trả reward
    của AdMob, đóng bình thường. Không crash.
  - MAX: chỉ build, chưa chạy thật (cần SDK key và ad unit MAX gắn với app).

Chưa làm sau phase 4b, cập nhật sau:

- Native ad qua AdMob/MAX, trên cả hai nền tảng: đã làm (`MediationNativeAdUnit`, xem `website/docs/mediation.mdx`).
- Chạy thật MAX (Android và iOS): vẫn chưa, cần tài khoản MAX (xem phần App demo bên dưới).

## App demo mới: đã xong

App demo của hai nền tảng được viết lại theo PrebidDemoKotlin và PrebidDemoSwift của Prebid. Ví dụ, config id và ad
unit giống của Prebid, chạy với server test công khai `prebid-server-test-j.prebid.org`.

- `samples/android-demo`: dùng widget framework của Android, không thêm thư viện UI. Có 41 ví dụ:
  - GAM Original API: banner, video, multiformat, native in-app/styles, interstitial, rewarded.
  - GAM rendering.
  - In-App: banner, MRAID expand/resize, plugin renderer, extended ID, video, interstitial, rewarded, native.
  - AdMob và MAX.
- `samples/ios-demo`: UIKit, 41 ví dụ tương ứng, build không cần project Xcode bằng `scripts/run_ios_demo_app.sh`.
- Màn hình danh sách: lọc theo kiểu tích hợp và định dạng (app nhớ bộ lọc), tìm theo tên, trạng thái Prebid Server.
- Màn hình ví dụ: quảng cáo, nút Reload/Show, log sự kiện có giờ và màu.
- Settings: auto refresh banner, debug log, GDPR/COPPA/SharedID, phiên bản SDK.
- Mở thẳng một ví dụ:
  - Android: `adb shell am start -n org.prebid.kmp.demo/.ExampleActivity --ei example N`.
  - iOS: `xcrun simctl launch booted org.prebid.kmp.demo -example N`.
- Bỏ `GamDemoActivity`, `AdMobDemoActivity` và `samples/ios-adapters-demo` (app mới đã có). Demo offline với mock
  server vẫn giữ: `DemoActivity` trên Android; `samples/ios-rendering-demo` trên iOS, nay có bundle id riêng
  `org.prebid.kmp.renderingdemo`.
- Đã chạy thật trên emulator Android 16 và simulator iOS 26.4. Mọi ví dụ GAM, In-App và AdMob đều nạp bid Prebid và
  hiển thị. Full-screen hiện sau khi bấm Show, đóng được, rewarded trả reward, native do app vẽ có impression, plugin
  renderer vẽ bid, request có `user.eids` của provider mẫu.
- Lỗi SDK tìm ra khi chạy demo iOS: iOS 26 phủ một `FloatingBarHostingView` trong suốt lên toàn màn hình của
  navigation controller. SDK tính view này là che quảng cáo, nên native không bao giờ có impression và viewability
  của banner sai. Đã sửa `IosViewInspector`: view nền trong suốt chỉ che khi nó tự vẽ (có `layer.contents` hoặc layer
  riêng), nếu không thì xét các view con.
- MAX: Prebid có bid, nhưng MAX trả "No Fill" (204), vì ad unit MAX của Prebid gắn với package/bundle id app demo của
  Prebid. Muốn chạy thật thì cần tài khoản MAX và ad unit cho app này. Không giả package id của Prebid.

## Việc tiếp theo

**Phát hành 1.0.0.** Workflow đã có (`ci.yml`, `release.yml`, `native-releases.yml`). Còn lại:

1. Verify namespace `io.github.thanhhaidev` trên central.sonatype.com.
2. Tạo environment `release` với secrets `CENTRAL_USERNAME`, `CENTRAL_PASSWORD` (user token), `SIGNING_KEY`,
   `SIGNING_PASSWORD` (chi tiết trong `website/docs/contributing.mdx`).
3. Chạy workflow **Release**: SDK, bốn adapter Android và module Compose lên Maven Central, XCFramework và OM SDK lên GitHub
   Release, tag trỏ tới `Package.swift` có binary target.

**Khoảng trống của 1.0.0:**

- MAX chưa chạy thật trong app demo: cần tài khoản MAX và ad unit cho `org.prebid.kmp.demo`.
- Class native SDK public cho nội bộ (`Util` ngoài `generateInstreamUriForGam`, `PrebidRenderer`,
  `VisibilityMonitor`, model ORTB): không port.

**Sau 1.0.0:**

- Theo bản native: `native-releases.yml` mở một issue cho mỗi bản Prebid Mobile mới; mỗi lần khớp bản mới thì ghi
  lại golden request/response từ hai SDK native và ra bản minor (`website/docs/versioning.mdx`).
- Tính năng mới trên core chung, theo thứ tự: ad event stream, remote configuration, bidding (floors, prefetch,
  render decision, timeout thích ứng). Thiết kế trong `website/docs/vision.mdx`.
- **Đã làm: ad event stream** (có trong 1.0.0). `AdEvents` trong `org.prebid.mobile.events`: auction (request,
  response, no bid, timeout, lỗi), quyết định của ad server, load/fail, impression, viewable theo MRC (50% trong 1 s
  với display, 2 s với video), thời gian hiển thị, click, close, reward, tiến trình video, refresh, expiry. Phát từ
  code chung (`BidFetcher`, `BannerController`, `InterstitialController`, `DisplaySession`, `VideoSession`,
  `FullScreenSession`, `CreativeImpressionMonitor`). Id ngẫu nhiên theo session, ad unit, auction; không có device
  id. Tắt khi COPPA, hoặc khi GDPR áp dụng mà purpose 7 của TCF không có consent hay legitimate interest. Listener
  Kotlin/Java/Swift closure, thêm `SharedFlow` cho Kotlin. Test chung trên Android và iOS, test Java và Swift, log
  trong hai app demo. Tài liệu: `website/docs/ad-events.mdx`. Còn lại: collector gửi về endpoint, chính sách SDK
  dựa trên event, event prefetch.
- **Đã làm: tăng phần logic ở KMP** (có trong 1.0.0).
  - Cuối video interstitial: hiện nút đóng trên cả hai nền tảng như Android (iOS gốc tự đóng; đặt
    `isAutoCloseOnCompletionEnabled = true` để giữ cách cũ).
  - `ScreenLayout`, `CloseButtonLabel`, `SoundButtonLabel`, `CountdownRing` trong code chung: vị trí nút
    close/sound/vòng đếm ngược theo safe area và `closeButtonArea`, nút close khi expand, nút mute của banner video.
    Mỗi nền tảng chỉ còn vẽ.
  - Rendering API dùng được từ `commonMain`: `expect class BannerView`, `InterstitialRenderingAdUnit`,
    `RewardedAdUnit` với các member chung; `RenderingAds` để tạo; `adView` cho view cần hiển thị.
  - Nút close, skip, sound dùng đúng ảnh của Prebid (bộ ảnh iOS, ảnh close trùng Android) trên cả hai nền tảng;
    không hiện nút trong lúc chờ skip, video có end card hiện ⏭ như native.
  - Compose Multiplatform: module `prebid-mobile-kmp-compose` với `PrebidBanner`, `rememberPrebidInterstitial`,
    `rememberPrebidRewarded` (trạng thái ad là Compose state); demo `samples/compose-demo` một màn hình cho cả hai
    nền tảng. Cần Compose Multiplatform 1.11.1 trở lên; không có `iosX64` vì Compose không hỗ trợ.
  - Compose native: `rememberPrebidNativeAd` + `PrebidNativeAdBox` (app tự vẽ, SDK đo impression từ layout và
    nhận click qua `performClick`); core thêm `PrebidNativeAd.registerExposure` và `performClick`.
  - UI test Compose (`PrebidComposeUiTest`): chạy trên iOS simulator và Android emulator, CI có job emulator riêng.
  - Còn lại cho 2.0: thống nhất các nhánh `platformIsIos` còn lại, bỏ tên trùng kiểu Java, cân nhắc SKIE.
- Còn để ngỏ: [SKIE](https://skie.touchlab.co) để Swift có enum, closure, `async` tự nhiên thay vì viết tay lớp
  `PrebidMobile` cho mọi API.

## Hành vi khác với SDK gốc

Tóm tắt; danh sách đầy đủ và mới nhất ở `website/docs/platform-differences.mdx`.

1. Có bid nhưng không bid nào mang key thắng (`hb_pb`/`hb_bidder`): trả `SUCCESS` kèm keyword của các bid.
   Không có bid nào: trả `NO_BIDS`. Đây là hành vi của iOS; Android cũ trả `SUCCESS` cả khi không có bid.
2. Ad object kiểu `MutableMap`: chỉ xóa các key do Prebid set ở lần trước, không `clear()` cả map như Android.
3. `device.ua` trên iOS được tạo từ phiên bản OS, không đọc từ `WKWebView`.
4. `imp.clickbrowser` như native: Android 0 (in-app browser là web view của SDK), iOS 1 (`SFSafariViewController`).
   Click của rendering API mở trang web trong in-app browser, link khác mở ngoài app.
5. Impression tracker cho interstitial theo dõi màn hình kế tiếp app hiển thị, không dò theo tên class nội bộ của
   GAM như iOS (`GADFullScreenAdViewController`); vẫn chỉ gửi `burl` khi creative đúng `hb_cache_id` thắng.
6. `PrebidNativeAd.unregisterView()` gỡ luôn xử lý tap đã gắn.
7. MRAID 3.0 như native: `MRAID_ENV`, `exposureChange`, `audioVolumeChange`, `getCurrentAppOrientation`,
   `getLocation`, `unload`; request khai báo MRAID 3 (`banner.api` 6). `useCustomClose` (đã bỏ trong MRAID 3) chỉ còn
   lưu trong expand properties, nút đóng của SDK luôn hiện. Two-part expand (`expand(url)`) mở URL trong web view
   thứ hai toàn màn hình, có `mraid.js` của SDK, ở trạng thái `expanded`; Android native còn theo redirect và gọi
   `playVideo` nếu là video, KMP thì nạp thẳng URL. `playVideo(url)` phát video toàn màn hình trên ad bằng trình
   phát của nền tảng (Android `VideoView`, iOS `AVPlayerViewController`), báo click khi mở và close khi đóng, trạng
   thái của ad giữ nguyên; iOS native đổi sang `hidden` sau đó, Android native expand ad trước.
   `createCalendarEvent` mở màn hình thêm sự kiện (app Lịch trên Android, màn hình New Event của hệ thống trên
   iOS 17 trở lên, không cần quyền lịch); `storePicture` hỏi "Save image?" rồi lưu vào thư mục Pictures hoặc thư
   viện ảnh (iOS cần `NSPhotoLibraryAddUsageDescription`). iOS native từ chối cả hai. `setOrientationProperties`
   xoay và giữ màn hình của ad đang expand hoặc interstitial, trả lại hướng cũ khi ad đóng; trên Android, ad expand
   chỉ xoay khi activity tự xử lý việc xoay (nếu không activity bị dựng lại và mất ad, như native); iOS native xoay
   bằng một khóa mà iOS 16 trở lên bỏ qua.
8. Interstitial hiển thị creative đúng kích thước của nó, ở giữa màn hình (thu nhỏ nếu không vừa).
9. Trên iOS, `BannerView` không phải `UIView` mà có thuộc tính `view`, vì subclass UIKit viết bằng Kotlin không
   dùng được từ Swift.
10. Video phát bằng player của nền tảng (`MediaPlayer`, `AVPlayer`), Android không dùng ExoPlayer. Không phát
    VPAID và các media file không phải video, như cả hai SDK native. Video trong banner phát khi hiện ít nhất 50 %, tắt tiếng.
11. Thời gian `rwdd` của HTML/end card chỉ tính khi quảng cáo đang hiện trên màn hình.
12. Request của rendering API luôn gửi `source.ext.omidpn`/`omidpv` (mặc định `Prebid` và phiên bản Prebid Mobile,
    như native); API gốc chỉ gửi khi app tự set. Partner OM trên iOS cũng là `Prebid` (SDK iOS dùng `Prebidorg`);
    OM JS 1.4.1 trên cả hai nền tảng (SDK Android dùng 1.3.5). Video báo là non-skippable, standalone, như SDK Android.
13. StoreKit không tải được trang sản phẩm thì SDK đóng nó, không để màn hình trống che quảng cáo.
14. Plugin renderer nhận `PluginBid` (markup, giá, kích thước, JSON của bid) thay vì `BidResponse`;
    `PluginEventListener` có trên cả hai nền tảng.
15. Adapter: Android và iOS dùng chung một bộ interface (theo kiểu Android, ví dụ
    `setResponseToLocalExtras(responseId, keywords)`). Ad unit mediation không cần context; response id do SDK tạo,
    không lấy từ Prebid Server; kho bid đầy (20) thì bỏ bid cũ nhất. Lỗi của ad server là `ResultCode.THIRD_PARTY`.
    Banner mediation không nằm trên màn hình thì không refresh (utils MAX của Android chỉ ghi log rồi vẫn refresh).
    Trên iOS, delegate mediation không còn `setUpAdObject(with:)`, `cleanUpAdObject()`, `getAdView()` mà dùng bộ
    interface chung, và ad unit là `MediationBannerAdUnit(configId:adSize:delegate:)` thay cho
    `(configID:size:mediationDelegate:)`; tên class adapter khai trong dashboard AdMob/MAX giữ nguyên.

## Lệnh thường dùng

```bash
./gradlew :prebid-mobile-kmp:testDebugUnitTest :prebid-mobile-kmp:iosSimulatorArm64Test
python3 scripts/mock_pbs.py 18765 build/demo-media/video.mp4   # test end-to-end và app demo (lệnh tạo mp4 ở đầu file)
./gradlew :samples:android-demo:installDebug && adb reverse tcp:18765 tcp:18765
./scripts/run_ios_demo.sh && xcrun simctl install booted build/ios-rendering-demo/PrebidKMPRenderingDemo.app
./gradlew :prebid-mobile-kmp:assemblePrebidMobileKMPReleaseXCFramework
./scripts/swift_typecheck.sh
./gradlew :prebid-mobile-kmp-gam-event-handlers:assembleRelease :prebid-mobile-kmp-admob-adapters:assembleRelease :prebid-mobile-kmp-max-adapters:assembleRelease
adb shell am start -n org.prebid.kmp.demo/.ExampleActivity --ei example 0   # app demo Android, mở ví dụ 0
adb shell am start -n org.prebid.kmp.demo/.DemoActivity                     # demo offline với mock server
xcodebuild -scheme PrebidMobileKMP-Package -destination 'generic/platform=iOS Simulator' build   # adapter iOS
./scripts/run_ios_demo_app.sh && xcrun simctl install booted build/ios-demo/PrebidKMPDemo.app
xcrun simctl launch booted org.prebid.kmp.demo -example 0                    # app demo iOS, mở ví dụ 0
scripts/fetch_ios_sdks.sh                                                    # tải GMA và AppLovin cho adapter iOS
./gradlew publishToMavenLocal                                                # 4 artifact io.github.thanhhaidev vào mavenLocal
```
