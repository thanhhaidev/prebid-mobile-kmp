@file:OptIn(ExperimentalObjCRefinement::class)

package org.prebid.mobile.api.rendering.pluginrenderer

import org.prebid.mobile.internal.isForeignObject
import org.prebid.mobile.*

import kotlin.experimental.ExperimentalObjCRefinement
import kotlin.native.HiddenFromObjC
import org.prebid.mobile.internal.AdFormat
import org.prebid.mobile.internal.AdUnitConfig
import org.prebid.mobile.internal.PrebidLog

/**
 * A renderer that draws some winning bids of the rendering API in place of the SDK (Android
 * `PrebidMobilePluginRenderer`, iOS `PrebidMobilePluginRenderer`). The request lists the registered renderers that
 * support the ad unit in `ext.prebid.sdk.renderers`; a bid whose `ext.prebid.meta.rendererName` and
 * `rendererVersion` name one of them is given to it. [isSupportRenderingFor] may be called on any thread, the other
 * members on the main thread.
 */
@kotlin.native.ObjCName("PrebidMobilePluginRenderer", exact = true)
public interface PrebidMobilePluginRenderer {
    public val name: String
    public val version: String

    /** Sent as the renderer's `data` in the request: a JSON object, or null. */
    public val dataJson: String?

    /**
     * True when the renderer sends the bid's win notice itself (`nurl`, `ext.prebid.events.win`, the Prebid Cache
     * URLs). Otherwise the SDK sends it before handing over the bid.
     */
    public val sendsWinNotice: Boolean

    public fun isSupportRenderingFor(adUnit: PluginAdUnit): Boolean

    /**
     * The view showing [bid] in a `BannerView`; [container] is the banner view (on Android its context makes views).
     * Report the ad's events to [listener]. Null: the SDK renders the bid itself.
     */
    public fun createBannerView(container: PlatformView, bid: PluginBid, listener: BannerViewListener): PlatformView?

    /**
     * A full-screen ad for [bid] of an `InterstitialRenderingAdUnit` or `RewardedAdUnit`. Report its events to
     * [listener], `onAdLoaded` once it can be shown. [context]: the ad unit's context on Android, null on iOS.
     * Null: the SDK renders the bid itself.
     */
    public fun createInterstitialController(
        context: PlatformContext?,
        bid: PluginBid,
        listener: PluginInterstitialListener,
    ): PluginInterstitialController?

    /**
     * An ad unit's app-side listener for this renderer's own events ([PluginEventListener.pluginRendererName] is
     * [name]): keep it under [listenerKey], the ad unit's [PluginAdUnit.fingerprint], until [unregisterEventListener].
     * Android `PrebidMobilePluginRenderer.registerEventListener`; on iOS see [PluginEventSupport].
     */
    @HiddenFromObjC
    public fun registerEventListener(pluginEventListener: PluginEventListener, listenerKey: String) {}

    @HiddenFromObjC
    public fun unregisterEventListener(listenerKey: String) {}
}

/**
 * The app's listener for a plugin renderer's own events (Android `PluginEventListener`): the plugin defines the
 * events, in a sub-interface the app implements. It reaches the plugin named [pluginRendererName] through
 * `setPluginEventListener` of the ad unit.
 */
public interface PluginEventListener {
    public val pluginRendererName: String
}

/**
 * The iOS form of [PrebidMobilePluginRenderer.registerEventListener]: a plugin renderer that also conforms to this
 * receives the ad units' [PluginEventListener]s (iOS `registerEventDelegate(pluginEventDelegate:adUnitConfigFingerprint:)`).
 */
public interface PluginEventSupport {
    public fun registerEventDelegate(pluginEventDelegate: PluginEventListener, adUnitConfigFingerprint: String)
    public fun unregisterEventDelegate(adUnitConfigFingerprint: String)
}

/** The ad unit asking for a renderer. */
@kotlin.native.ObjCName("PluginAdUnit", exact = true)
public class PluginAdUnit internal constructor(
    public val configId: String,
    public val formats: Set<AdUnitFormat>,
    public val isInterstitial: Boolean,
    public val isRewarded: Boolean,
    /** The banner's size; empty for full-screen ads. */
    public val sizes: List<AdSize>,
    /** Names the ad unit, as the key of its [PluginEventListener]. */
    public val fingerprint: String = "",
)

/** A winning bid a plugin renderer draws. */
@kotlin.native.ObjCName("PluginBid", exact = true)
public class PluginBid internal constructor(
    public val adUnit: PluginAdUnit,
    /** The creative markup: the bid's `adm`, or what its win notice returned when it had none. */
    public val adm: String?,
    public val price: Double?,
    public val width: Int,
    public val height: Int,
    /** The whole `seatbid[].bid[]` object. */
    public val bidJson: String,
)

/** Events of a plugin's full-screen ad. */
@kotlin.native.ObjCName("PluginInterstitialListener", exact = true)
public interface PluginInterstitialListener {
    public fun onAdLoaded()
    public fun onAdDisplayed()
    public fun onAdFailed(error: PrebidAdError)
    public fun onAdClicked()
    public fun onAdClosed()

    /** Rewarded ad units only. */
    public fun onUserEarnedReward(reward: Reward?)
}

/** A plugin's full-screen ad. */
@kotlin.native.ObjCName("PluginInterstitialController", exact = true)
public interface PluginInterstitialController {
    /** [presenter]: the iOS view controller to present from; null on Android. */
    public fun show(presenter: Any?)
    public fun destroy()
}

/** The registered plugin renderers (Android and iOS `PrebidMobilePluginRegister`). */
public object PrebidMobilePluginRegister {
    /** The name the SDK's own renderer goes by in requests and bid metadata. */
    public const val PREBID_MOBILE_RENDERER_NAME: String = "PrebidRenderer"

    private val plugins = LinkedHashMap<String, PrebidMobilePluginRenderer>()

    private val registry get() = org.prebid.mobile.api.plugin.PluginCapability.RENDERER.getRegistry()

    /**
     * Registers [renderer]; one with the same name is replaced. The SDK's own name can't be taken. Same as
     * `PrebidMobile.registerPlugin(renderer, PluginCapability.RENDERER)`, except for the replacement.
     */
    public fun registerPlugin(renderer: PrebidMobilePluginRenderer) {
        plugins[renderer.name]?.let {
            PrebidLog.debug("PluginRegister", "Replacing the plugin ${renderer.name}.")
            registry.remove(it)
        }
        registry.add(renderer)
    }

    public fun unregisterPlugin(renderer: PrebidMobilePluginRenderer) {
        registry.remove(renderer)
    }

    /** The registry's `onRegister`: refuses the SDK's own name. */
    internal fun put(renderer: PrebidMobilePluginRenderer) {
        if (renderer.name == PREBID_MOBILE_RENDERER_NAME) {
            throw IllegalArgumentException("$PREBID_MOBILE_RENDERER_NAME is the SDK's own renderer")
        }
        plugins[renderer.name] = renderer
    }

    internal fun drop(renderer: PrebidMobilePluginRenderer) {
        plugins.remove(renderer.name)
    }

    public fun containsPlugin(renderer: PrebidMobilePluginRenderer): Boolean = plugins.containsKey(renderer.name)
    public fun containsPlugin(name: String): Boolean = name == PREBID_MOBILE_RENDERER_NAME || plugins.containsKey(name)

    /** Removes every registered plugin. */
    public fun unregisterAllPlugins(): Unit = registry.removeAll()

    internal fun clear() = registry.removeAll()

    /** Gives [listener] to the registered plugin it names, under the ad unit's [fingerprint]. */
    public fun registerEventListener(listener: PluginEventListener, fingerprint: String) {
        val plugin = plugins[listener.pluginRendererName]
            ?: return PrebidLog.debug("PluginRegister", "No plugin named ${listener.pluginRendererName} for the event listener.")
        pluginCallSafe(plugin.name) {
            if (plugin is PluginEventSupport) plugin.registerEventDelegate(listener, fingerprint)
            else if (!plugin.isForeignObject()) plugin.registerEventListener(listener, fingerprint)
        }
    }

    /** Takes the event listeners of the ad unit with [fingerprint] back from every plugin. */
    public fun unregisterEventListener(fingerprint: String) {
        plugins.values.forEach { plugin ->
            pluginCallSafe(plugin.name) {
                if (plugin is PluginEventSupport) plugin.unregisterEventDelegate(fingerprint)
                else if (!plugin.isForeignObject()) plugin.unregisterEventListener(fingerprint)
            }
        }
    }

    private inline fun pluginCallSafe(name: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            PrebidLog.error("PluginRegister", "$name failed: ${e.message}")
        }
    }

    /** The plugins that render for [config], in the order they were registered. */
    internal fun renderersFor(config: AdUnitConfig): List<PrebidMobilePluginRenderer> {
        val adUnit = config.pluginAdUnit()
        return plugins.values.filter { renderer ->
            runCatching { renderer.isSupportRenderingFor(adUnit) }.getOrElse {
                PrebidLog.error("PluginRegister", "${renderer.name}.isSupportRenderingFor failed: ${it.message}")
                false
            }
        }
    }

    /** The plugin the winning bid asks for by name and version, if it is registered and supports [config]. */
    internal fun preferredRenderer(config: AdUnitConfig, name: String?, version: String?): PrebidMobilePluginRenderer? {
        if (name.isNullOrEmpty() || name == PREBID_MOBILE_RENDERER_NAME) return null
        val renderer = renderersFor(config).firstOrNull { it.name == name } ?: return null
        if (renderer.version != version) {
            PrebidLog.warn("PluginRegister", "The bid asks for $name $version but ${renderer.version} is registered: the SDK renders it.")
            return null
        }
        return renderer
    }
}

internal fun AdUnitConfig.pluginAdUnit(): PluginAdUnit = PluginAdUnit(
    configId = configId,
    formats = buildSet {
        if (isAdType(AdFormat.BANNER) || isAdType(AdFormat.INTERSTITIAL)) add(AdUnitFormat.BANNER)
        if (isAdType(AdFormat.VAST)) add(AdUnitFormat.VIDEO)
    },
    isInterstitial = isAdType(AdFormat.INTERSTITIAL),
    isRewarded = isRewarded,
    sizes = sizes.toList(),
    fingerprint = fingerprint,
)
