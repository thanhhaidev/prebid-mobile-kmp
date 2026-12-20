package org.prebid.mobile

import org.prebid.mobile.api.eid.ExtendedId
import org.prebid.mobile.api.eid.eidJson
import org.prebid.mobile.internal.KeyValueStore
import org.prebid.mobile.internal.PrebidLog
import org.prebid.mobile.internal.UserConsent
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Publisher-scoped first-party id (`pubcid.org`), like `SharedId` on Android/iOS. */
internal object SharedId {
    const val STORAGE_KEY = "PB_SharedIdKey"
    const val SOURCE = "pubcid.org"

    private var session: ExternalUserId? = null

    /**
     * Same lifecycle as the native SDKs: one id per app session, persisted (and reused next session)
     * only with purpose 1 consent.
     */
    @OptIn(ExperimentalUuidApi::class)
    fun get(consent: UserConsent): ExternalUserId {
        val store = consent.store
        val persist = consent.deviceAccessConsent == true
        session?.let {
            if (persist) store?.putString(STORAGE_KEY, it.uniqueIds.first().id)
            return it
        }
        val stored = if (persist) store?.getString(STORAGE_KEY) else null
        val id = externalUserId(stored ?: Uuid.random().toString())
        session = id
        if (persist && stored == null) store?.putString(STORAGE_KEY, id.uniqueIds.first().id)
        return id
    }

    fun reset(store: KeyValueStore?) {
        session = null
        store?.putString(STORAGE_KEY, null)
    }

    private fun externalUserId(value: String) = ExternalUserId(SOURCE, listOf(ExternalUserId.UniqueId(value, 1)))
}

/** IDs sent in a request: static ones, then SharedID, then providers (a provider can't repeat a source). */
internal fun collectExtendedIds(consent: UserConsent): List<ExtendedId> {
    val ids = ArrayList<ExtendedId>(TargetingParams.externalUserIds)
    if (TargetingParams.sendSharedId) ids += SharedId.get(consent)
    for (provider in TargetingParams.extendedIdProviders) {
        val name = runCatching { provider.providerInfo.name }.getOrDefault("?")
        val provided = try {
            provider.getExtendedIds()
        } catch (e: Throwable) {
            // By class only: the message can contain the ID.
            PrebidLog.warn("ExtendedIds", "Skipping provider $name: it threw ${e::class.simpleName}")
            continue
        }
        for (id in provided) {
            when {
                id.eidJson() == null -> PrebidLog.warn("ExtendedIds", "Skipping an ID from $name: it has no source or uid")
                ids.any { it.source == id.source } ->
                    PrebidLog.debug("ExtendedIds", "Skipping ${id.source} from $name: already in the request")
                else -> ids += id
            }
        }
    }
    return ids
}
