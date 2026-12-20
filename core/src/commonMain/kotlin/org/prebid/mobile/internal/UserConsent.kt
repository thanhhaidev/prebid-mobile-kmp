package org.prebid.mobile.internal

import org.prebid.mobile.TargetingParams

/** Privacy signals: [TargetingParams] overrides first, then the IAB keys a CMP stored. */
internal class UserConsent(internal val store: KeyValueStore?) {
    val subjectToGdpr: Boolean?
        get() = TargetingParams.subjectToGDPR ?: store?.getInt(IAB_TCF_GDPR_APPLIES)?.let { it == 1 }
            ?: store?.getString(IAB_TCF_GDPR_APPLIES)?.toIntOrNull()?.let { it == 1 }

    val gdprConsent: String? get() = TargetingParams.gdprConsentString ?: store?.getString(IAB_TCF_TC_STRING)

    val purposeConsents: String? get() = TargetingParams.purposeConsents ?: store?.getString(IAB_TCF_PURPOSE_CONSENTS)

    /** TCF purposes allowed by legitimate interest, as '0'/'1' (no `TargetingParams` override, as natively). */
    val purposeLegitimateInterests: String? get() = store?.getString(IAB_TCF_PURPOSE_LEGITIMATE_INTERESTS)

    val usPrivacy: String? get() = store?.getString(IAB_US_PRIVACY)

    val gppString: String? get() = store?.getString(IAB_GPP_STRING)

    val gppSid: String? get() = store?.getString(IAB_GPP_SID)

    val subjectToCoppa: Boolean? get() = TargetingParams.subjectToCOPPA

    /** Purpose 1 consent, or null when no CMP or override says. Like `TargetingParams.getDeviceAccessConsent` on Android. */
    val deviceAccessConsent: Boolean? get() = purposeConsents?.firstOrNull()?.let { it == '1' }

    /** Whether device identifiers may be read. Same rules as `UserConsentManager.canAccessDeviceData` on Android. */
    fun canAccessDeviceData(): Boolean {
        val gdprApplies = subjectToGdpr
        if (TargetingParams.trustGDPRApplies && gdprApplies == false) return true
        // Purpose 1: "store and/or access information on a device".
        val deviceAccessConsent = purposeConsents?.firstOrNull()?.let { it == '1' }
        if (deviceAccessConsent == null && gdprApplies != true) return true
        return deviceAccessConsent == true
    }

    companion object {
        const val IAB_TCF_GDPR_APPLIES = "IABTCF_gdprApplies"
        const val IAB_TCF_TC_STRING = "IABTCF_TCString"
        const val IAB_TCF_PURPOSE_CONSENTS = "IABTCF_PurposeConsents"
        const val IAB_TCF_PURPOSE_LEGITIMATE_INTERESTS = "IABTCF_PurposeLegitimateInterests"
        const val IAB_US_PRIVACY = "IABUSPrivacy_String"
        const val IAB_GPP_STRING = "IABGPP_HDR_GppString"
        const val IAB_GPP_SID = "IABGPP_GppSID"
    }
}
