package org.prebid.mobile.api.mediation.listeners

import org.prebid.mobile.api.data.FetchDemandResult

/** Called on the main thread when a mediation ad unit's auction ends (Android `OnFetchCompleteListener`). */
public fun interface OnFetchCompleteListener {
    public fun onComplete(result: FetchDemandResult)
}
