package org.prebid.mobile.api.plugin

import org.prebid.mobile.internal.callForeignMethod
import org.prebid.mobile.internal.isForeignObject
import kotlin.jvm.JvmField
import org.prebid.mobile.api.eid.ExtendedIdProvider
import org.prebid.mobile.api.rendering.pluginrenderer.PrebidMobilePluginRegister
import org.prebid.mobile.api.rendering.pluginrenderer.PrebidMobilePluginRenderer
import org.prebid.mobile.internal.PrebidLog
import org.prebid.mobile.internal.SimpleLock

/** The identity of a plugin: two plugins with the same name and version are the same plugin. */
@kotlin.native.ObjCName("PrebidPluginInfo", exact = true)
public class PrebidPluginInfo(public val name: String, public val version: String) {
    override fun equals(other: Any?): Boolean = other is PrebidPluginInfo && other.name == name && other.version == version
    override fun hashCode(): Int = name.hashCode() * 31 + version.hashCode()
    override fun toString(): String = if (version.isEmpty()) name else "$name $version"
}

/**
 * The plugins registered for one [PluginCapability] (Android `PluginRegistry`), in the order they were added. A
 * plugin whose identity is already there is refused; one whose `onRegister` throws is not added.
 */
public class PluginRegistry<P : Any> internal constructor(
    public val name: String,
    private val identify: Identify<P>,
    private val capacity: Int,
    private val onRegister: Lifecycle<P>?,
    private val onUnregister: Lifecycle<P>?,
) {
    public fun interface Identify<P> {
        public fun identify(plugin: P): PrebidPluginInfo
    }

    public fun interface Lifecycle<P> {
        public fun call(plugin: P)
    }

    /** A registered plugin: [sequence] grows with each registration. */
    public class Entry<P> internal constructor(public val sequence: Long, public val info: PrebidPluginInfo, public val plugin: P)

    private class Registration<P>(val entry: Entry<P>, var active: Boolean = false)

    private val lock = SimpleLock()
    private val registrations = ArrayList<Registration<P>>()

    private inline fun <T> locked(block: () -> T): T {
        lock.lock()
        try { return block() } finally { lock.unlock() }
    }

    public fun getActive(): List<P> = locked { registrations.filter { it.active }.map { it.entry.plugin } }

    public fun getActiveEntries(): List<Entry<P>> = locked { registrations.filter { it.active }.map { it.entry } }

    public fun add(plugin: P) {
        val info = identify.identify(plugin)
        var full = false
        val registration = locked {
            when {
                indexOf(info) >= 0 -> null
                registrations.size >= capacity -> { full = true; null }
                else -> Registration(Entry(nextSequence(), info, plugin)).also { registrations += it }
            }
        }
        if (registration == null) {
            val reason = if (full) "the capability accepts at most $capacity" else "a plugin with the same identity is already registered"
            return PrebidLog.warn(TAG, "[$name] Plugin $info is not registered: $reason.")
        }
        try {
            onRegister?.call(plugin)
        } catch (e: Exception) {
            locked { registrations.remove(registration) }
            return PrebidLog.error(TAG, "[$name] Plugin $info is not registered: its onRegister threw ${e::class.simpleName}")
        }
        locked { registration.active = true }
        PrebidLog.debug(TAG, "[$name] Plugin $info registered.")
    }

    public fun remove(plugin: P) {
        val info = identify.identify(plugin)
        val removed = locked { indexOf(info).takeIf { it >= 0 }?.let { registrations.removeAt(it) } } ?: return
        callOnUnregister(removed.entry)
        PrebidLog.debug(TAG, "[$name] Plugin $info unregistered.")
    }

    public fun removeAll() {
        val removed = locked { registrations.toList().also { registrations.clear() } }
        removed.forEach { callOnUnregister(it.entry) }
    }

    public fun contains(plugin: P): Boolean {
        val info = identify.identify(plugin)
        return locked { indexOf(info).let { it >= 0 && registrations[it].active } }
    }

    private fun indexOf(info: PrebidPluginInfo) = registrations.indexOfFirst { it.entry.info == info }

    private fun callOnUnregister(entry: Entry<P>) {
        try {
            onUnregister?.call(entry.plugin)
        } catch (e: Exception) {
            PrebidLog.error(TAG, "[$name] onUnregister of ${entry.info} threw ${e::class.simpleName}")
        }
    }

    public companion object {
        public const val UNLIMITED: Int = Int.MAX_VALUE
        private const val TAG = "PluginRegistry"
        private var sequence = 0L
        private val sequenceLock = SimpleLock()

        private fun nextSequence(): Long {
            sequenceLock.lock()
            try { return ++sequence } finally { sequenceLock.unlock() }
        }
    }
}

/** A kind of plugin the SDK accepts (Android `PluginCapability`), for `PrebidMobile.registerPlugin`. */
public class PluginCapability<P : Any> private constructor(private val registry: PluginRegistry<P>) {
    public val name: String get() = registry.name

    public fun getRegistry(): PluginRegistry<P> = registry

    override fun toString(): String = name

    public companion object {
        /** Plugin renderers: the same set as [PrebidMobilePluginRegister]. */
        @JvmField
        public val RENDERER: PluginCapability<PrebidMobilePluginRenderer> = PluginCapability(
            PluginRegistry(
                "renderer",
                { PrebidPluginInfo(it.name, "") },
                PluginRegistry.UNLIMITED,
                { PrebidMobilePluginRegister.put(it) },
                { PrebidMobilePluginRegister.drop(it) },
            )
        )

        /** Identity modules whose IDs go into `user.eids`: the same set as `TargetingParams.extendedIdProviders`. */
        @JvmField
        public val EXTENDED_IDS: PluginCapability<ExtendedIdProvider> = PluginCapability(
            PluginRegistry(
                "extendedIds",
                {
                    val info = it.providerInfo
                    PrebidPluginInfo(info.name, info.version)
                },
                PluginRegistry.UNLIMITED,
                // A Swift provider has them as optional protocol methods (iOS `@objc optional func onRegister()`).
                { if (it.isForeignObject()) it.callForeignMethod("onRegister") else it.onRegister() },
                { if (it.isForeignObject()) it.callForeignMethod("onUnregister") else it.onUnregister() },
            )
        )
    }
}
