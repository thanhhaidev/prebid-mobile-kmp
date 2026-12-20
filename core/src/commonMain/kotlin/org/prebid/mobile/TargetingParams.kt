@file:OptIn(ExperimentalObjCRefinement::class)

package org.prebid.mobile

import org.prebid.mobile.internal.UserConsent
import kotlin.experimental.ExperimentalObjCRefinement
import kotlin.jvm.JvmStatic
import kotlin.native.HiddenFromObjC
import kotlin.native.ShouldRefineInSwift

/** Publisher-provided first-party data, privacy signals and identifiers that go into every bid request. */
@kotlin.native.ObjCName("Targeting", "TargetingParams", exact = true)
public object TargetingParams {
    // region Privacy

    /** Overrides `IABTCF_gdprApplies`. Swift: a `Bool?`, from the `PrebidMobile` module. */
    @JvmStatic
    @ShouldRefineInSwift
    public var subjectToGDPR: Boolean? = null

    /** Overrides `IABTCF_TCString`. */
    @JvmStatic
    public var gdprConsentString: String? = null

    /** Overrides `IABTCF_PurposeConsents` (a string of 0/1, purpose 1 first). */
    @JvmStatic
    public var purposeConsents: String? = null

    /** Swift: a `Bool?`, from the `PrebidMobile` module. */
    @JvmStatic
    @ShouldRefineInSwift
    public var subjectToCOPPA: Boolean? = null

    /**
     * When true, a "GDPR doesn't apply" signal alone allows reading device identifiers, whatever
     * purpose 1 consent says. Default false, as in prebid-mobile-android.
     */
    @JvmStatic
    public var trustGDPRApplies: Boolean = false

    // endregion

    // region App

    /** Overrides the app's bundle id / package name in `app.bundle`. */
    @JvmStatic
    public var bundleName: String? = null
    @JvmStatic
    public var storeUrl: String? = null

    /**
     * iOS `forceSdkToChooseWinner` (deprecated there): when true, a response without a winning `hb_pb` /
     * `hb_bidder` is reported as `NO_BIDS` instead of `SUCCESS` with the bids' keywords.
     */
    @JvmStatic
    public var forceSdkToChooseWinner: Boolean = false
    @JvmStatic
    public var domain: String? = null
    @JvmStatic
    public var publisherName: String? = null
    @JvmStatic
    public var omidPartnerName: String? = null
    @JvmStatic
    public var omidPartnerVersion: String? = null

    /** iOS: the app's App Store id, sent with the SKAdNetwork ids of the Info.plist in `imp.ext.skadn`. */
    @JvmStatic
    public var sourceapp: String? = null

    private val extData = LinkedHashMap<String, MutableSet<String>>()

    /** `app.ext.data`. */
    @JvmStatic
    public val extDataDictionary: Map<String, Set<String>> get() = extData.mapValues { it.value.toSet() }

    @JvmStatic
    public fun addExtData(key: String, value: String) {
        extData.getOrPut(key) { LinkedHashSet() }.add(value)
    }

    @JvmStatic
    public fun updateExtData(key: String, values: Set<String>) {
        extData[key] = LinkedHashSet(values)
    }

    @JvmStatic
    public fun removeExtData(key: String) {
        extData.remove(key)
    }

    @JvmStatic
    public fun clearExtData() {
        extData.clear()
    }

    // endregion

    private val appKeywordSet = LinkedHashSet<String>()

    /** `app.keywords`, comma-separated (iOS `Targeting.addAppKeyword`). */
    @JvmStatic
    public val appKeywords: String? get() = appKeywordSet.takeIf { it.isNotEmpty() }?.joinToString(",")

    @JvmStatic
    public fun addAppKeyword(keyword: String) {
        appKeywordSet += keyword
    }

    @JvmStatic
    public fun addAppKeywords(keywords: Set<String>) {
        appKeywordSet += keywords
    }

    @JvmStatic
    public fun removeAppKeyword(keyword: String) {
        appKeywordSet -= keyword
    }

    @JvmStatic
    public fun clearAppKeywords() {
        appKeywordSet.clear()
    }

    // region User

    private val userKeywordSet = LinkedHashSet<String>()

    /** `user.keywords`, comma-separated. */
    @JvmStatic
    public val userKeywords: String? get() = userKeywordSet.takeIf { it.isNotEmpty() }?.joinToString(",")

    @JvmStatic
    public fun addUserKeyword(keyword: String) {
        userKeywordSet += keyword
    }

    @JvmStatic
    public fun addUserKeywords(keywords: Set<String>) {
        userKeywordSet += keywords
    }

    @JvmStatic
    public fun removeUserKeyword(keyword: String) {
        userKeywordSet -= keyword
    }

    @JvmStatic
    public fun clearUserKeywords() {
        userKeywordSet.clear()
    }

    /** `app.content`: what the user is looking at. */
    @JvmStatic
    public var appContent: ContentObject? = null

    private val userDataList = ArrayList<DataObject>()

    /** `user.data`: segments data providers put the user in. */
    @JvmStatic
    public val userData: List<DataObject> get() = userDataList.toList()

    @JvmStatic
    public fun addUserData(dataObject: DataObject) { userDataList.add(dataObject) }

    @JvmStatic
    public fun clearUserData() { userDataList.clear() }

    /** `user.ext`. The SDK adds `eids` and `consent` to a copy, never to this map. */
    @JvmStatic
    public var userExt: Map<String, Any?>? = null

    /** `user.geo`. Both or neither. */
    @JvmStatic
    public var userLatitude: Double? = null
    @JvmStatic
    public var userLongitude: Double? = null

    @JvmStatic
    public fun setUserLatLng(latitude: Double?, longitude: Double?) {
        userLatitude = latitude
        userLongitude = longitude
    }

    /** Number of decimals kept in latitude/longitude. Null keeps them all. */
    @JvmStatic
    public var locationDecimalPrecision: Int? = null

    @JvmStatic
    public var externalUserIds: List<ExternalUserId> = emptyList()

    /**
     * Adds the SharedID (`pubcid.org`) to requests. It is kept across sessions only with TCF purpose 1
     * consent. Consult your legal team before turning it on.
     */
    @JvmStatic
    public var sendSharedId: Boolean = false

    /** The SharedID the SDK sends, created on first use. */
    @JvmStatic
    public val sharedId: ExternalUserId
        get() = SharedId.get(UserConsent(PrebidMobile.services?.storage))

    /** Forgets the SharedID, in memory and in storage. */
    @JvmStatic
    public fun resetSharedId() {
        SharedId.reset(PrebidMobile.services?.storage)
    }

    /** The registered providers: `PluginCapability.EXTENDED_IDS`. */
    @JvmStatic
    public val extendedIdProviders: List<ExtendedIdProvider>
        get() = org.prebid.mobile.api.plugin.PluginCapability.EXTENDED_IDS.getRegistry().getActive()

    /** Same as `PrebidMobile.registerPlugin(provider, PluginCapability.EXTENDED_IDS)`. */
    @JvmStatic
    public fun registerExtendedIdProvider(provider: ExtendedIdProvider) {
        org.prebid.mobile.api.plugin.PluginCapability.EXTENDED_IDS.getRegistry().add(provider)
    }

    @JvmStatic
    public fun unregisterExtendedIdProvider(provider: ExtendedIdProvider) {
        org.prebid.mobile.api.plugin.PluginCapability.EXTENDED_IDS.getRegistry().remove(provider)
    }

    // endregion

    // region Auction

    private val accessControl = LinkedHashSet<String>()

    /** `ext.prebid.data.bidders`: bidders allowed to see first-party data. */
    @JvmStatic
    public val accessControlList: Set<String> get() = accessControl.toSet()

    @JvmStatic
    public fun addBidderToAccessControlList(bidderName: String) {
        accessControl += bidderName
    }

    @JvmStatic
    public fun removeBidderFromAccessControlList(bidderName: String) {
        accessControl -= bidderName
    }

    @JvmStatic
    public fun clearAccessControlList() {
        accessControl.clear()
    }

    /** OpenRTB JSON merged into every request. Ad unit configs are merged after it. */
    @JvmStatic
    public var globalOrtbConfig: String? = null

    // endregion

    // region Native SDK names
    // Names of Android `TargetingParams` and iOS `Targeting` that are not properties here.

    /** Adds [externalUserId] to [externalUserIds], replacing the one with the same source. */
    @JvmStatic
    public fun addExternalUserId(externalUserId: ExternalUserId) {
        externalUserIds = externalUserIds.filter { it.source != externalUserId.source } + externalUserId
    }

    @JvmStatic
    public fun removeExternalUserId(source: String) {
        externalUserIds = externalUserIds.filter { it.source != source }
    }

    @JvmStatic
    public fun clearExternalUserIds() {
        externalUserIds = emptyList()
    }

    /** The ids a bid request carries: [externalUserIds], the SharedID if [sendSharedId], then the providers'. */
    @JvmStatic
    public fun getExtendedIds(): List<org.prebid.mobile.api.eid.ExtendedId> = collectExtendedIds(UserConsent(PrebidMobile.services?.storage))

    /** TCF consent for purpose [index] (0 is purpose 1), from [purposeConsents] or the CMP's; null when unknown. */
    @JvmStatic
    @ShouldRefineInSwift
    public fun getPurposeConsent(index: Int): Boolean? =
        UserConsent(PrebidMobile.services?.storage).purposeConsents?.getOrNull(index)?.let { it == '1' }

    /** Purpose 1 consent ("store and/or access information on a device"); null when unknown. */
    @JvmStatic
    @ShouldRefineInSwift
    public fun getDeviceAccessConsent(): Boolean? = getPurposeConsent(0)

    /** Whether the SDK may read device identifiers under the current privacy signals. */
    @JvmStatic
    public fun isAllowedAccessDeviceData(): Boolean = UserConsent(PrebidMobile.services?.storage).canAccessDeviceData()

    @JvmStatic @HiddenFromObjC
    public fun getUserKeywordsSet(): Set<String> = userKeywordSet.toSet()

    // endregion

    internal fun resetForTesting() {
        subjectToGDPR = null; gdprConsentString = null; purposeConsents = null; subjectToCOPPA = null; trustGDPRApplies = false
        bundleName = null; storeUrl = null; domain = null; publisherName = null
        forceSdkToChooseWinner = false
        appKeywordSet.clear()
        omidPartnerName = null; omidPartnerVersion = null
        sourceapp = null
        extData.clear(); userKeywordSet.clear(); userExt = null; appContent = null; userDataList.clear()
        userLatitude = null; userLongitude = null; locationDecimalPrecision = null
        externalUserIds = emptyList(); accessControl.clear(); globalOrtbConfig = null
        sendSharedId = false; org.prebid.mobile.api.plugin.PluginCapability.EXTENDED_IDS.getRegistry().removeAll(); SharedId.reset(null)
    }
}
