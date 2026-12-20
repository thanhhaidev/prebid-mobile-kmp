import UIKit

// iOS `AdViewUtils`: the size of a Prebid creative a GAM banner shows.

private final class FindSizeBridge: NSObject, AdViewUtilsPbFindSizeListener {
    private let success: (CGSize) -> Void
    private let failure: (Error) -> Void
    init(success: @escaping (CGSize) -> Void, failure: @escaping (Error) -> Void) {
        self.success = success
        self.failure = failure
    }
    func success(width: Int32, height: Int32) { success(CGSize(width: CGFloat(width), height: CGFloat(height))) }
    func failure(error: PbFindSizeError) {
        failure(NSError(domain: PrebidErrorDomain, code: Int(error.code), userInfo: [NSLocalizedDescriptionKey: error.description_]))
    }
}

extension AdViewUtils {
    /// The size of the Prebid creative in `adView` (its `hb_size`), to resize the GAM banner to.
    @objc public static func findPrebidCreativeSize(_ adView: UIView, success: @escaping (CGSize) -> Void, failure: @escaping (Error) -> Void) {
        AdViewUtils.shared.findPrebidCreativeSize(adView: adView, listener: FindSizeBridge(success: success, failure: failure))
    }
}
