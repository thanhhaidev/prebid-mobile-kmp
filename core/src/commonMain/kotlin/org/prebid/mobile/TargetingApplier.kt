package org.prebid.mobile

import org.prebid.mobile.internal.TargetingApplication

/**
 * Puts targeting keywords into an ad server request object. Built in: GAM requests (Android and iOS),
 * Android `Bundle`, `MutableMap<String, String>` / `NSMutableDictionary`. Register one for anything else.
 */
public interface TargetingApplier {
    public fun supports(adObject: Any): Boolean

    /**
     * @param keywords null when the request failed: the keys from the last request should only be removed.
     * @param previousKeys keys the SDK set before, to remove first so stale bids never reach the ad server.
     */
    public fun apply(adObject: Any, keywords: Map<String, String>?, previousKeys: Set<String>)
}

public object TargetingAppliers {
    public fun register(applier: TargetingApplier) {
        TargetingApplication.register(applier)
    }

    public fun unregister(applier: TargetingApplier) {
        TargetingApplication.unregister(applier)
    }
}
