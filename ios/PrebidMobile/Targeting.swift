import Foundation

// iOS `Targeting` names. `Targeting.shared` is `TargetingParams.shared`.

extension TargetingParams {
    /// OpenRTB JSON merged into every request (`globalOrtbConfig`).
    @objc public func setGlobalORTBConfig(_ ortbConfig: String?) { globalOrtbConfig = ortbConfig }
    @objc public func getGlobalORTBConfig() -> String? { globalOrtbConfig }

    /// Overrides `IABTCF_gdprApplies`.
    public var subjectToGDPR: Bool? {
        get { __subjectToGDPR?.boolValue }
        set { __subjectToGDPR = newValue.map { KotlinBoolean(bool: $0) } }
    }

    public var subjectToCOPPA: Bool? {
        get { __subjectToCOPPA?.boolValue }
        set { __subjectToCOPPA = newValue.map { KotlinBoolean(bool: $0) } }
    }

    /// `subjectToCOPPA` as a number, 1 or 0.
    @objc public var coppa: NSNumber? {
        get { subjectToCOPPA.map { NSNumber(value: $0 ? 1 : 0) } }
        set { subjectToCOPPA = newValue.map { $0.intValue == 1 } }
    }

    /// TCF consent for purpose `index` (0 is purpose 1); nil when unknown.
    public func getPurposeConsent(index: Int) -> Bool? {
        __getPurposeConsentIndex(Int32(index))?.boolValue
    }

    /// Purpose 1 consent ("store and/or access information on a device"); nil when unknown.
    public func getDeviceAccessConsent() -> Bool? { __getDeviceAccessConsent()?.boolValue }

    @objc public func getDeviceAccessConsentObjc() -> NSNumber? { getDeviceAccessConsent().map { NSNumber(value: $0) } }

    @objc public var storeURL: String? {
        get { storeUrl }
        set { storeUrl = newValue }
    }

    /// Decimals kept in the user's coordinates.
    @objc public var locationPrecision: NSNumber? {
        get { locationDecimalPrecision.map { NSNumber(value: $0.intValue) } }
        set { locationDecimalPrecision = newValue.map { KotlinInt(int: $0.int32Value) } }
    }

    @objc public func setLatitude(_ latitude: Double, longitude: Double) {
        setUserLatLng(latitude: KotlinDouble(double: latitude), longitude: KotlinDouble(double: longitude))
    }

    @objc public func addAppExtData(key: String, value: String) { addExtData(key: key, value: value) }

    @objc public func updateAppExtData(key: String, value: Set<String>) { updateExtData(key: key, values: value) }

    @objc public func removeAppExtData(for key: String) { removeExtData(key: key) }

    @objc public func clearAppExtData() { clearExtData() }

    @objc public func getAppExtData() -> [String: [String]] { extDataDictionary.mapValues { Array($0) } }

    @objc public func addExternalUserId(_ externalUserId: ExternalUserId) { addExternalUserId(externalUserId: externalUserId) }

    @objc public func removeExternalUserId(_ source: String) { removeExternalUserId(source: source) }

    @objc public func addAppKeyword(_ newElement: String) { addAppKeyword(keyword: newElement) }

    @objc public func addAppKeywords(_ newElements: Set<String>) { addAppKeywords(keywords: newElements) }

    @objc public func removeAppKeyword(_ element: String) { removeAppKeyword(keyword: element) }

    @objc public func addUserKeyword(_ newElement: String) { addUserKeyword(keyword: newElement) }

    @objc public func addUserKeywords(_ newElements: Set<String>) { addUserKeywords(keywords: newElements) }

    @objc public func removeUserKeyword(_ element: String) { removeUserKeyword(keyword: element) }

    @objc public func addBidderToAccessControlList(_ bidderName: String) { addBidderToAccessControlList(bidderName: bidderName) }

    @objc public func removeBidderFromAccessControlList(_ bidderName: String) { removeBidderFromAccessControlList(bidderName: bidderName) }
}

extension ExternalUserId {
    @objc public convenience init(source: String, uids: [UserUniqueID], ext: [String: Any]? = nil) {
        self.init(source: source, uniqueIds: uids)
        self.ext = ext
    }

    @objc public var uids: [UserUniqueID] { uniqueIds }
}

extension ExternalUserId.UniqueId {
    @objc public convenience init(uniqueId: String, aType: NSNumber, ext: [String: Any]? = nil) {
        self.init(id: uniqueId, atype: aType.int32Value)
        self.ext = ext
    }

    @objc public var uniqueId: String { id }

    @objc public var aType: NSNumber { NSNumber(value: atype) }
}
