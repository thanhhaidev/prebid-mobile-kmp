@file:OptIn(ExperimentalObjCRefinement::class)

package org.prebid.mobile.api.original

import org.prebid.mobile.*

import kotlin.jvm.JvmOverloads
import kotlin.experimental.ExperimentalObjCRefinement
import kotlin.native.HiddenFromObjC
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.prebid.mobile.internal.AdFormat
import org.prebid.mobile.internal.AdUnitConfig
import org.prebid.mobile.internal.BidFetcher
import org.prebid.mobile.internal.CreativeImpressionMonitor
import org.prebid.mobile.internal.WeakRef
import org.prebid.mobile.internal.fireAndForget
import org.prebid.mobile.internal.PrebidLog
import org.prebid.mobile.internal.TargetingApplication

public fun interface OnFetchDemandResult {
    public fun onComplete(bidInfo: BidInfo)
}
