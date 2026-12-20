package org.prebid.mobile

import kotlin.jvm.JvmOverloads
import kotlin.jvm.JvmStatic
import org.prebid.mobile.internal.LocalCache

/** Winning native bids kept on the device, keyed by the `hb_cache_id_local` targeting value. */
public object CacheManager {
    /** The bid JSON, or null once it expired. */
    @JvmStatic
    public fun get(cacheId: String): String? = LocalCache.get(cacheId)

    @JvmStatic
    public fun isValid(cacheId: String): Boolean = LocalCache.isValid(cacheId)

    /** Keeps [content] for [expSeconds] (5 minutes when null or not positive); returns its cache id. */
    @JvmStatic
    @JvmOverloads
    public fun save(content: String, expSeconds: Long? = null): String = LocalCache.save(content, expSeconds?.toInt())

    /** Makes [cacheId] expire [expSeconds] from now (Android `setExpiry`). */
    @JvmStatic
    public fun setExpiry(cacheId: String, expSeconds: Long) { LocalCache.setExpiry(cacheId, expSeconds) }

    /** Removes every entry. */
    @JvmStatic
    public fun clear() { LocalCache.clear() }
}
