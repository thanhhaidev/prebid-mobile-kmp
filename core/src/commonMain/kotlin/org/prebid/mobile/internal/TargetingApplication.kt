package org.prebid.mobile.internal

import org.prebid.mobile.TargetingApplier

internal object TargetingApplication {
    private val custom = ArrayList<TargetingApplier>()

    /** Every key the SDK put into an ad object, like `Util.reservedKeys` on Android. */
    private val reservedKeys = LinkedHashSet<String>()

    private val builtIn: List<TargetingApplier> by lazy { platformTargetingAppliers() + MutableMapApplier }

    fun register(applier: TargetingApplier) {
        custom += applier
    }

    fun unregister(applier: TargetingApplier) {
        custom -= applier
    }

    private fun find(adObject: Any): TargetingApplier? =
        custom.firstOrNull { it.supports(adObject) } ?: builtIn.firstOrNull { it.supports(adObject) }

    fun supports(adObject: Any): Boolean = find(adObject) != null

    fun apply(adObject: Any, keywords: Map<String, String>?) {
        val applier = find(adObject) ?: return
        applier.apply(adObject, keywords, reservedKeys.toSet())
        keywords?.keys?.let { reservedKeys += it }
    }
}

private object MutableMapApplier : TargetingApplier {
    override fun supports(adObject: Any): Boolean = adObject is MutableMap<*, *>

    @Suppress("UNCHECKED_CAST")
    override fun apply(adObject: Any, keywords: Map<String, String>?, previousKeys: Set<String>) {
        val map = adObject as MutableMap<String, String>
        previousKeys.forEach { map.remove(it) }
        keywords?.let { map.putAll(it) }
    }
}

/** GAM, Bundle, NSMutableDictionary… */
internal expect fun platformTargetingAppliers(): List<TargetingApplier>

/** Puts a native bid's cache id where the mediation SDK's Prebid adapter reads it (Android `Util.saveCacheId`). */
internal expect fun saveNativeCacheId(adObject: Any, cacheId: String)
