import UIKit
import WebKit
import SafariServices
import PrebidMobile

// Lets prebid-mobile-ios handle each response of benchmarks/golden/responses.json, served by
// benchmarks/golden/response_server.py, and sends the server what the SDK reported. The server keeps the tracking
// requests the SDK made. The scenarios match benchmarks/golden/native-android's ResponseGoldenActivity and
// prebid-mobile-kmp's GoldenResponseTest.

/// How long the SDK may go on tracking once the ad is on screen.
let settleSeconds = 3.0

func post(_ path: String, _ json: [String: Any]) {
    let done = DispatchSemaphore(value: 0)
    var request = URLRequest(url: URL(string: server + path)!)
    request.httpMethod = "POST"
    request.setValue("application/json", forHTTPHeaderField: "Content-Type")
    request.httpBody = try! JSONSerialization.data(withJSONObject: json, options: [.sortedKeys])
    URLSession.shared.dataTask(with: request) { _, _, _ in done.signal() }.resume()
    done.wait()
}

func bidInfo(_ info: BidInfo) -> [String: Any] {
    [
        "resultCode": info.resultCode.rawValue,
        "keywords": info.targetingKeywords ?? NSNull(),
        "exp": info.exp ?? NSNull(),
        "nativeCacheId": info.nativeAdCacheId ?? NSNull(),
        "events": info.events,
    ]
}

/// Reports what a rendering ad unit's delegate saw, and the OM SDK calls, `settle` seconds after it showed the ad or
/// failed.
final class Seen: NSObject, BannerViewDelegate, InterstitialAdUnitDelegate {
    var events: [String] = []
    let done: ([String: Any]) -> Void
    let settle: Double
    init(_ done: @escaping ([String: Any]) -> Void, settle: Double = settleSeconds) { self.done = done; self.settle = settle }

    private var finished = false

    /// Once: an SDK that reports the ad displayed again must not start the next scenario twice.
    func finish() {
        guard !finished else { return events.append("finish again") }
        finished = true
        DispatchQueue.main.asyncAfter(deadline: .now() + settle) { self.done(["events": self.events, "om": takeOmCalls()]) }
    }

    func bannerViewPresentationController() -> UIViewController? { rootController }
    func bannerView(_ bannerView: BannerView, didReceiveAdWithAdSize adSize: CGSize) { events.append("loaded") }
    func bannerViewDidDisplay(_ bannerView: BannerView) { events.append("displayed"); finish() }
    func bannerView(_ bannerView: BannerView, didFailToReceiveAdWith error: Error) { events.append("failed"); finish() }
    func bannerViewWillPresentModal(_ bannerView: BannerView) {
        events.append("clicked")
        DispatchQueue.main.asyncAfter(deadline: .now() + 2) { closeBrowser() }
    }
    func bannerViewDidDismissModal(_ bannerView: BannerView) { events.append("closed") }
    func bannerViewWillLeaveApplication(_ bannerView: BannerView) { events.append("leftApplication") }

    func interstitialDidReceiveAd(_ interstitial: InterstitialRenderingAdUnit) {
        events.append("loaded")
        interstitial.show(from: topController())
    }
    func interstitialDidDisplayAd(_ interstitial: InterstitialRenderingAdUnit) { events.append("displayed"); finish() }
    func interstitial(_ interstitial: InterstitialRenderingAdUnit, didFailToReceiveAdWithError error: Error?) {
        events.append("failed"); finish()
    }
    func interstitialDidClickAd(_ interstitial: InterstitialRenderingAdUnit) {
        events.append("clicked")
        DispatchQueue.main.asyncAfter(deadline: .now() + 2) { closeBrowser() }
    }
    func interstitialDidDismissAd(_ interstitial: InterstitialRenderingAdUnit) { events.append("closed") }
    func interstitialWillLeaveApplication(_ interstitial: InterstitialRenderingAdUnit) { events.append("leftApplication") }
}

final class NativeSeen: NSObject, NativeAdEventDelegate {
    var events: [String] = []
    func adDidLogImpression(ad: NativeAd) { events.append("impression") }
    func adWasClicked(ad: NativeAd) { events.append("clicked") }
    func adDidExpire(ad: NativeAd) { events.append("expired") }
}

var rootController: UIViewController { UIApplication.shared.windows.first!.rootViewController! }

/// The controller on top: an interstitial stays up once shown.
func topController() -> UIViewController {
    var top = rootController
    while let presented = top.presentedViewController { top = presented }
    return top
}

/// Reads the native ad back from the cache and shows it; [clicks]: taps it once it has been on screen.
func showNative(clicks: Bool, _ done: @escaping ([String: Any]) -> Void) {
    let unit = NativeRequest(configId: "cfg-native", assets: [NativeAssetTitle(length: 90, required: true)])
    keep.append(unit)
    unit.fetchDemand(completionBidInfo: { info in
        DispatchQueue.main.async {
            let seen = NativeSeen()
            if let cacheId = info.nativeAdCacheId, let ad = NativeAd.create(cacheId: cacheId) {
                seen.events.append("created")
                ad.delegate = seen
                let view = UILabel(frame: CGRect(x: 0, y: 100, width: 320, height: 150))
                view.text = "golden native ad"
                rootController.view.subviews.forEach { $0.removeFromSuperview() }
                rootController.view.addSubview(view)
                _ = ad.registerView(view: view, clickableViews: [view])
                keep.append(contentsOf: [ad, view])
                if clicks {
                    // As a tap on the view: the handler of the tap recognizer the SDK added.
                    DispatchQueue.main.asyncAfter(deadline: .now() + 2) { _ = ad.perform(NSSelectorFromString("handleClick")) }
                }
            }
            keep.append(seen)
            DispatchQueue.main.asyncAfter(deadline: .now() + settleSeconds + (clicks ? 2 : 0)) { done(["events": seen.events]) }
        }
    })
}

func interstitial(_ configId: String, formats: Set<AdFormat>, settle: Double, tapVideo: Bool = false,
                  tapEndCard: Bool = false, _ done: @escaping ([String: Any]) -> Void) {
    let seen = Seen(done, settle: settle)
    let unit = InterstitialRenderingAdUnit(configID: configId)
    unit.adFormats = formats
    unit.delegate = seen
    keep.append(contentsOf: [seen, unit])
    unit.loadAd()
    if tapVideo {
        func tapOnceShown() {
            guard seen.events.contains("displayed") else {
                return DispatchQueue.main.asyncAfter(deadline: .now() + 0.2) { tapOnceShown() }
            }
            DispatchQueue.main.asyncAfter(deadline: .now() + 1) { tapLearnMore() }
        }
        tapOnceShown()
    }
    if tapEndCard {
        func tapOnceShown() {
            guard seen.events.contains("displayed") else {
                return DispatchQueue.main.asyncAfter(deadline: .now() + 0.2) { tapOnceShown() }
            }
            // The 4-second video, then its end card on the interstitial's screen.
            DispatchQueue.main.asyncAfter(deadline: .now() + 7) { tapLink(in: topController().view) }
        }
        tapOnceShown()
    }
}

/// A tap on the video's Learn More button: the click-through of an iOS video interstitial.
func tapLearnMore() {
    func button(in view: UIView) -> UIButton? {
        if let button = view as? UIButton, button.title(for: .normal) == "Learn More" { return button }
        for child in view.subviews { if let found = button(in: child) { return found } }
        return nil
    }
    let windows = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.flatMap(\.windows)
    guard let learnMore = windows.lazy.compactMap({ button(in: $0) }).first else { return print("GOLDEN no Learn More button") }
    learnMore.sendActions(for: .touchUpInside)
}

func fetch(_ unit: AdUnit, _ done: @escaping ([String: Any]) -> Void) {
    keep.append(unit)
    unit.fetchDemand(completionBidInfo: { done(bidInfo($0)) })
}

/// The click-through browser the SDK opened, closed as its Done button does.
func closeBrowser() {
    guard let safari = topController() as? SFSafariViewController else { return }
    safari.delegate?.safariViewControllerDidFinish?(safari)
    if safari.presentingViewController != nil { safari.dismiss(animated: false) }
}

/// A tap on the ad's link, as a user's: the SDK's web view notes the tap (its tap recognizer's handler), then the
/// link is clicked.
func tapLink(in view: UIView) {
    func webView(in view: UIView) -> WKWebView? {
        if let web = view as? WKWebView { return web }
        for child in view.subviews { if let web = webView(in: child) { return web } }
        return nil
    }
    guard let web = webView(in: view) else { return print("GOLDEN no web view to tap") }
    let record = NSSelectorFromString("recordTapEvent:")
    for case let tap as UITapGestureRecognizer in web.gestureRecognizers ?? [] {
        if let owner = tap.delegate as? NSObject, owner.responds(to: record) { _ = owner.perform(record, with: tap) }
    }
    web.evaluateJavaScript("document.getElementById('golden-link').click()")
}

/// The SDK's full-screen video player of MRAID playVideo, closed with its close button 2 seconds after it shows.
func closeVideoOnceShown(tries: Int = 60) {
    guard tries > 0 else { return print("GOLDEN no video player to close") }
    guard let modal = topController() as? NSObject, NSStringFromClass(type(of: modal)).contains("ModalViewController") else {
        return DispatchQueue.main.asyncAfter(deadline: .now() + 0.25) { closeVideoOnceShown(tries: tries - 1) }
    }
    DispatchQueue.main.asyncAfter(deadline: .now() + 2) { _ = modal.perform(NSSelectorFromString("closeButtonTapped")) }
}

func banner(_ configId: String, settle: Double = settleSeconds, tap: Bool = false, closeVideo: Bool = false,
            _ done: @escaping ([String: Any]) -> Void) {
    var view: BannerView!
    // Once it reported, the banner stops refreshing and leaves the screen: its next ad would land in the next scenario.
    let seen = Seen({ result in
        view.stopRefresh()
        view.removeFromSuperview()
        done(result)
    }, settle: settle)
    view = BannerView(frame: CGRect(x: 0, y: 100, width: 320, height: 50), configID: configId, adSize: CGSize(width: 320, height: 50))
    view.delegate = seen
    keep.append(contentsOf: [seen, view])
    rootController.view.subviews.forEach { $0.removeFromSuperview() }
    rootController.view.addSubview(view)
    view.loadAd()
    if closeVideo { closeVideoOnceShown() }
    if tap {
        func tapOnceShown() {
            guard seen.events.contains("displayed") else {
                return DispatchQueue.main.asyncAfter(deadline: .now() + 0.2) { tapOnceShown() }
            }
            DispatchQueue.main.asyncAfter(deadline: .now() + 1) { tapLink(in: view) }
        }
        tapOnceShown()
    }
}

let responseScenarios: [(String, (@escaping ([String: Any]) -> Void) -> Void)] = [
    ("banner_win", { fetch(BannerAdUnit(configId: "cfg-banner", size: CGSize(width: 320, height: 50)), $0) }),
    ("bids_without_winner", { fetch(BannerAdUnit(configId: "cfg-banner", size: CGSize(width: 320, height: 50)), $0) }),
    ("no_bids", { fetch(BannerAdUnit(configId: "cfg-banner", size: CGSize(width: 320, height: 50)), $0) }),
    ("no_content", { fetch(BannerAdUnit(configId: "cfg-banner", size: CGSize(width: 320, height: 50)), $0) }),
    ("server_error", { fetch(BannerAdUnit(configId: "cfg-banner", size: CGSize(width: 320, height: 50)), $0) }),
    ("native_win", { fetch(NativeRequest(configId: "cfg-native", assets: [NativeAssetTitle(length: 90, required: true)]), $0) }),
    // The app shows the native ad: read back from the cache, on screen.
    ("native_shown", { showNative(clicks: false, $0) }),
    ("native_click", { showNative(clicks: true, $0) }),
    ("video_win", { fetch(InstreamVideoAdUnit(configId: "cfg-video", size: CGSize(width: 640, height: 480)), $0) }),
    ("rendering_banner", { banner("cfg-rendering-banner", $0) }),
    ("rendering_banner_no_bids", { banner("cfg-rendering-banner-none", $0) }),
    // Prebid Cache: called when the ad is shown, and the markup read from it when the bid has none.
    ("rendering_cache_win", { banner("cfg-rendering-banner", $0) }),
    ("rendering_cached_markup", { banner("cfg-rendering-banner", $0) }),
    // A tap on the creative's link, and the creative's own MRAID calls.
    ("html_click", { banner("cfg-rendering-banner", settle: 5, tap: true, $0) }),
    ("mraid_open", { banner("cfg-rendering-banner", settle: 5, $0) }),
    ("mraid_expand", { banner("cfg-rendering-banner", settle: 6, $0) }),
    ("mraid_resize", { banner("cfg-rendering-banner", settle: 6, $0) }),
    ("mraid_unload", { banner("cfg-rendering-banner", settle: 6, $0) }),
    ("mraid_two_part", { banner("cfg-rendering-banner", settle: 8, $0) }),
    // The creative plays a video full screen; the user closes the player 2 seconds later.
    ("mraid_play_video", { banner("cfg-rendering-banner", settle: 12, closeVideo: true, $0) }),
    // Last: their screens stay on top.
    ("rendering_interstitial", { interstitial("cfg-rendering-interstitial", formats: [.banner], settle: settleSeconds, $0) }),
    // The 4-second video plays to the end: VAST tracking and Open Measurement.
    ("rendering_video_interstitial", { interstitial("cfg-rendering-video", formats: [.video], settle: 8, $0) }),
    // A tap on the video a second in: its click-through opens the SDK's browser, closed 2 seconds later.
    ("video_click", { interstitial("cfg-rendering-video", formats: [.video], settle: 10, tapVideo: true, $0) }),
    // The video plays to the end, then its end card shows; a tap on the end card's link opens its click-through,
    // closed 2 seconds later.
    ("video_end_card", { interstitial("cfg-rendering-video", formats: [.video], settle: 14, tapEndCard: true, $0) }),
]

func runResponses(_ index: Int) {
    guard index < responseScenarios.count else {
        DispatchQueue.global().async { _ = get("/done"); exit(0) }
        return
    }
    let (name, start) = responseScenarios[index]
    DispatchQueue.global().async {
        _ = get("/scenario/\(name)")
        DispatchQueue.main.async {
            _ = takeOmCalls()
            start { result in
                DispatchQueue.global().async {
                    post("/result/\(name)", result)
                    print("GOLDEN \(name)")
                    DispatchQueue.main.async { runResponses(index + 1) }
                }
            }
        }
    }
}
