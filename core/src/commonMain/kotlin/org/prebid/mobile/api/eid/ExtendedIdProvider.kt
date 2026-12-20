@file:OptIn(ExperimentalObjCRefinement::class)

package org.prebid.mobile.api.eid

import org.prebid.mobile.*

import org.prebid.mobile.internal.KeyValueStore
import org.prebid.mobile.internal.PrebidLog
import org.prebid.mobile.internal.UserConsent
import kotlin.experimental.ExperimentalObjCRefinement
import kotlin.native.HiddenFromObjC
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * An identity module that adds its IDs to every bid request (`user.eids`), with the native SDKs' shape: Android
 * `getProviderInfo()` and `getExtendedIds()`, iOS `providerInfo` and `getExtendedIds()`.
 */
public interface ExtendedIdProvider {
    /** Name and version: a provider with the same ones can't be registered twice. */
    public val providerInfo: Info

    /**
     * Called before each request. An exception skips this provider for that request; an ID without JSON (no source,
     * no uid) or whose source is already in the request is left out.
     */
    public fun getExtendedIds(): List<ExtendedId>

    /** Called when the provider is registered; an exception refuses the registration. */
    @HiddenFromObjC
    public fun onRegister() {}

    /** Called when the provider is unregistered. */
    @HiddenFromObjC
    public fun onUnregister() {}

    /** Android `ExtendedIdProvider.Info`, iOS `ExtendedIdProviderInfo`. */
    @kotlin.native.ObjCName("ExtendedIdProviderInfo", "ExtendedIdProviderInfo", exact = true)
    public data class Info(public val name: String, public val version: String)
}
