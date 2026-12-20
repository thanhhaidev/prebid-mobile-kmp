import UIKit
import Darwin

/// Times BannerAdUnit.fetchDemand against a local Prebid Server stand-in, one call after another.
final class Bench {
    let warmup = 30, runs = 300
    var wall = [Double](repeating: 0, count: 300)
    var i = -30
    var firstCallMs = 0.0, initMs = 0.0, cpuStart = 0.0
    var noBid = 0
    let name: String
    init(name: String) { self.name = name }

    static func now() -> Double { Double(DispatchTime.now().uptimeNanoseconds) / 1e6 }
    static func cpuMs() -> Double {
        var u = rusage(); getrusage(RUSAGE_SELF, &u)
        return Double(u.ru_utime.tv_sec + u.ru_stime.tv_sec) * 1000 + Double(u.ru_utime.tv_usec + u.ru_stime.tv_usec) / 1000
    }

    /// `-gap 2000` as launch arguments: the first request, two seconds after initialization.
    private var gapMs = UserDefaults.standard.integer(forKey: "gap")

    func run(fetch: @escaping (@escaping (Bool) -> Void) -> Void) {
        if gapMs > 0 {
            let delay = gapMs
            gapMs = 0
            DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(delay)) { self.run(fetch: fetch) }
            return
        }
        if i == 0 { cpuStart = Bench.cpuMs() }
        let start = Bench.now()
        fetch { ok in
            DispatchQueue.main.async {
                let ms = Bench.now() - start
                if !ok { self.noBid += 1 }
                if self.i == -self.warmup { self.firstCallMs = ms }
                if self.i >= 0 { self.wall[self.i] = ms }
                self.i += 1
                if self.i < self.runs { self.run(fetch: fetch) } else { self.report() }
            }
        }
    }

    func report() {
        let cpu = Bench.cpuMs() - cpuStart
        let s = wall.sorted()
        func p(_ q: Double) -> Double { s[Int(Double(s.count - 1) * q)] }
        // The ten slowest calls, as [index, ms]: a tail at the start is start-up work, one spread out is the SDK's own.
        let slowest = wall.indices.sorted { wall[$0] > wall[$1] }.prefix(10)
            .map { String(format: "[%d,%.1f]", $0, wall[$0]) }.joined(separator: ",")
        let mean = s.reduce(0, +) / Double(s.count)
        let json = String(format: "{\"sdk\":\"%@\",\"runs\":%d,\"initMs\":%.2f,\"firstCallMs\":%.2f,\"meanMs\":%.3f,\"p50Ms\":%.3f,\"p90Ms\":%.3f,\"p99Ms\":%.3f,\"cpuMsPerCall\":%.3f,\"noBid\":%d,\"slowest\":[%@]}",
                          name, runs, initMs, firstCallMs, mean, p(0.5), p(0.9), p(0.99), cpu / Double(runs), noBid, slowest)
        print("PBBENCH " + json)
        fflush(stdout)
        exit(0)
    }
}

final class AppDelegate: UIResponder, UIApplicationDelegate {
    var window: UIWindow?
    func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        window = UIWindow(frame: UIScreen.main.bounds)
        window?.rootViewController = UIViewController()
        window?.makeKeyAndVisible()
        startBench()
        return true
    }
}
