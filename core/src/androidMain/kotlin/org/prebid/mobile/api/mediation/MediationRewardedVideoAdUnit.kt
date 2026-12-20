package org.prebid.mobile.api.mediation

import android.content.Context

/** The Android name of [MediationRewardedAdUnit]. */
public class MediationRewardedVideoAdUnit(context: Context?, configId: String, delegate: PrebidMediationDelegate) :
    MediationRewardedAdUnit(configId, delegate)
