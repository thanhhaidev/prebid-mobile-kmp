// Rendering API demo: banners (HTML and video), interstitials and rewarded ads from the local mock server
// (scripts/mock_pbs.py 18765 video.mp4). Build and run with scripts/run_ios_demo.sh.
import UIKit
@preconcurrency import PrebidMobileKMP

final class Log: BannerViewListener, InterstitialAdUnitListener, RewardedAdUnitListener {
    let name: String
    let label: UILabel
    init(_ name: String, _ label: UILabel) { self.name = name; self.label = label }
    private func add(_ text: String) {
        print("[demo] \(name) \(text)")
        let lines = ((label.text ?? "") + "\n\(name): \(text)").split(separator: "\n").suffix(16)
        label.text = lines.joined(separator: "\n")
    }
    func onAdLoaded() { add("loaded") }
    func onAdDisplayed() { add("displayed") }
    func onAdFailed(error: PrebidAdError) { add("failed \(error.resultCode) \(error.message)") }
    func onAdClicked() { add("clicked") }
    func onAdClosed() { add("closed") }
    func onUserEarnedReward(reward: Reward?) { add("reward \(reward?.type ?? "-") \(reward?.count ?? 0)") }
}

/** A plugin renderer written in Swift: draws the bids made for it ("render-plugin") as a native label. */
final class DemoRenderer: PrebidMobilePluginRenderer {
    let name = "DemoRenderer"
    let version = "1.0"
    let dataJson: String? = "{\"demo\": true}"
    let sendsWinNotice = false

    func isSupportRenderingFor(adUnit: PluginAdUnit) -> Bool { !adUnit.isInterstitial }

    func createBannerView(container: UIView, bid: PluginBid, listener: BannerViewListener) -> UIView? {
        let label = UILabel()
        label.text = "Drawn by DemoRenderer: \(bid.width)x\(bid.height), $\(bid.price?.doubleValue ?? 0)"
        label.textAlignment = .center
        label.font = .boldSystemFont(ofSize: 13)
        label.backgroundColor = UIColor.systemPurple.withAlphaComponent(0.2)
        label.layer.borderColor = UIColor.systemPurple.cgColor
        label.layer.borderWidth = 2
        DispatchQueue.main.async { listener.onAdLoaded(); listener.onAdDisplayed() }
        return label
    }

    func createInterstitialController(context: PlatformContext?, bid: PluginBid, listener: PluginInterstitialListener) -> PluginInterstitialController? { nil }
}

/** A full-screen ad of the demo: interstitial or rewarded, loaded up front and reloaded after it closes. */
final class FullScreenAd {
    let title: String
    let load: () -> Void
    let show: (UIViewController) -> Void
    init(title: String, load: @escaping () -> Void, show: @escaping (UIViewController) -> Void) {
        self.title = title; self.load = load; self.show = show
    }
}

final class DemoViewController: UIViewController {
    var banners: [BannerView] = []
    var ads: [FullScreenAd] = []
    var keep: [AnyObject] = []
    let label = UILabel()

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .systemBackground
        let width = view.bounds.width

        PrebidMobile.shared.prebidServerAccountId = "demo"
        PrebidMobile.shared.prebidServerHost = "http://127.0.0.1:18765/openrtb2/auction"
        PrebidMobile.shared.logLevel = .debug
        PrebidMobile.shared.initializeSdk { status in print("[demo] init \(status)") }
        PrebidMobilePluginRegister.shared.registerPlugin(renderer: DemoRenderer())

        let banner = BannerView(configId: "render-banner", adSize: AdSize(width: 320, height: 50))
        banner.view.frame = CGRect(x: (width - 320) / 2, y: 64, width: 320, height: 50)
        addBanner(banner, "banner")

        let videoBanner = BannerView(configId: "render-video-banner", adSize: AdSize(width: 300, height: 250))
        videoBanner.adUnitFormats = [AdUnitFormat.video]
        videoBanner.view.frame = CGRect(x: (width - 300) / 2, y: 122, width: 300, height: 250)
        addBanner(videoBanner, "video-banner")

        func interstitial(_ title: String, _ configId: String, _ formats: Set<AdUnitFormat>) -> FullScreenAd {
            let unit = InterstitialRenderingAdUnit(configId: configId, adUnitFormats: formats)
            // The Kotlin framework's own name; the PrebidMobile module has it as skipDelay, as natively.
            unit.__kmpSkipDelay = 5
            unit.isSoundButtonVisible = true
            let log = Log(title, label)
            unit.listener = log
            keep += [unit, log]
            return FullScreenAd(title: title, load: { unit.loadAd() }, show: { unit.show(controller: $0) })
        }
        func skadn() -> FullScreenAd {
            let unit = InterstitialRenderingAdUnit(configId: "render-skadn")
            unit.supportSKOverlay = true
            let log = Log("skadn", label)
            unit.listener = log
            keep += [unit, log]
            return FullScreenAd(title: "skadn", load: { unit.loadAd() }, show: { unit.show(controller: $0) })
        }
        func rewarded(_ title: String, _ configId: String) -> FullScreenAd {
            let unit = RewardedAdUnit(configId: configId)
            unit.isSoundButtonVisible = true
            let log = Log(title, label)
            unit.listener = log
            keep += [unit, log]
            return FullScreenAd(title: title, load: { unit.loadAd() }, show: { unit.show(controller: $0) })
        }
        ads = [
            interstitial("interstitial", "render-interstitial", [AdUnitFormat.banner]),
            interstitial("video-int", "render-video-interstitial", [AdUnitFormat.video]),
            interstitial("wrapper", "render-video-wrapper", [AdUnitFormat.video]),
            rewarded("rewarded", "render-rewarded"),
            rewarded("rewarded-html", "render-rewarded-html"),
            skadn(),
        ]
        let buttonWidth = (width - 40) / 3
        for (i, ad) in ads.enumerated() {
            let button = UIButton(type: .system)
            button.setTitle(ad.title, for: .normal)
            button.tag = i
            button.frame = CGRect(x: 20 + CGFloat(i % 3) * buttonWidth, y: 380 + CGFloat(i / 3) * 40, width: buttonWidth, height: 36)
            button.addTarget(self, action: #selector(showAd(_:)), for: .touchUpInside)
            view.addSubview(button)
            ad.load()
        }

        let plugin = BannerView(configId: "render-plugin", adSize: AdSize(width: 320, height: 50))
        plugin.view.frame = CGRect(x: (width - 320) / 2, y: 462, width: 320, height: 50)
        addBanner(plugin, "plugin")

        label.numberOfLines = 0
        label.font = .monospacedSystemFont(ofSize: 11, weight: .regular)
        label.text = "Prebid KMP rendering demo"
        label.frame = CGRect(x: 16, y: 516, width: width - 32, height: view.bounds.height - 530)
        label.autoresizingMask = [.flexibleWidth]
        view.addSubview(label)
    }

    private func addBanner(_ banner: BannerView, _ name: String) {
        let log = Log(name, label)
        banner.listener = log
        banner.refreshIntervalSeconds = 0
        view.addSubview(banner.view)
        banner.loadAd()
        banners.append(banner)
        keep.append(log)
    }

    @objc func showAd(_ sender: UIButton) {
        let ad = ads[sender.tag]
        ad.show(self)
        // Load the next one for the next tap.
        DispatchQueue.main.asyncAfter(deadline: .now() + 1) { ad.load() }
    }
}

@main
final class AppDelegate: UIResponder, UIApplicationDelegate {
    var window: UIWindow?
    func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        window = UIWindow(frame: UIScreen.main.bounds)
        window?.rootViewController = DemoViewController()
        window?.makeKeyAndVisible()
        return true
    }
}
