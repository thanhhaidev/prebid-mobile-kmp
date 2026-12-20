package org.prebid.mobile.internal.rendering

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import org.prebid.mobile.PluginBid
import org.prebid.mobile.PrebidMobile
import org.prebid.mobile.PrebidMobilePluginRegister
import org.prebid.mobile.PrebidMobilePluginRenderer
import org.prebid.mobile.ResultCode
import org.prebid.mobile.api.rendering.pluginrenderer.pluginAdUnit
import org.prebid.mobile.internal.AdFormat
import org.prebid.mobile.internal.AdUnitConfig
import org.prebid.mobile.internal.Bid
import org.prebid.mobile.internal.BidFetcher
import org.prebid.mobile.internal.HttpRequest
import org.prebid.mobile.internal.PrebidException
import org.prebid.mobile.internal.PrebidJson
import org.prebid.mobile.internal.PrebidLog
import org.prebid.mobile.internal.fireAndForget
import org.prebid.mobile.internal.obj
import org.prebid.mobile.internal.platformIsIos
import org.prebid.mobile.internal.skadn.SkadnInfo
import org.prebid.mobile.internal.str
import org.prebid.mobile.internal.video.RewardedRules
import org.prebid.mobile.internal.video.VastException
import org.prebid.mobile.internal.video.VastResolver
import org.prebid.mobile.internal.video.VideoAd

/** A winning display bid, ready for a web view. Sizes are in dp / points. */
internal class RenderableAd(
    val html: String,
    val width: Int,
    val height: Int,
    /** Fired once, when the creative is first on screen: `burl` and `ext.prebid.events.imp`, as on iOS. */
    val impressionUrls: List<String>,
    /** The bid's SKAdNetwork data: impression and product page. */
    val skadn: SkadnInfo? = null,
)

/** The winning creative of a rendering-API auction, with the bid's rewarded rules (defaults when not rewarded). */
internal sealed class LoadedAd {
    abstract val rules: RewardedRules
    abstract val skadn: SkadnInfo?

    /** What Prebid Server's `prebidmobilesdk` passthrough sets for this ad. */
    var serverConfig: ServerAdConfig = ServerAdConfig.NONE
        internal set

    /** The winning bid this ad shows. */
    var winningBid: Bid? = null
        internal set

    /** Seconds the bid stays valid once loaded: its positive `exp`, else null (no expiry), as in the native SDKs. */
    val expirationSeconds: Int? get() = winningBid?.exp?.takeIf { it > 0 }

    class Html(val ad: RenderableAd, override val rules: RewardedRules, override val skadn: SkadnInfo? = ad.skadn) : LoadedAd()
    class Video(val ad: VideoAd, override val rules: RewardedRules, override val skadn: SkadnInfo? = null) : LoadedAd()

    /**
     * A bid for a plugin renderer. [fallback] makes the SDK's own ad of it, when the plugin makes none (sending the
     * win notice if the plugin would have).
     */
    class Plugin(
        val renderer: PrebidMobilePluginRenderer,
        val bid: PluginBid,
        override val rules: RewardedRules,
        override val skadn: SkadnInfo?,
        val fallback: suspend () -> LoadedAd,
    ) : LoadedAd()
}

/** Auction, win notification and creative markup for the ad units the SDK renders itself. */
internal object RenderingLoader {
    private const val TAG = "RenderingLoader"

    /** `bid.ext.prebid.meta` keys naming the renderer the bid was made for (Android `BidResponse`). */
    const val KEY_RENDERER_NAME = "rendererName"
    const val KEY_RENDERER_VERSION = "rendererVersion"

    /** Throws [PrebidException] when there is nothing the SDK can show. */
    suspend fun load(config: AdUnitConfig): LoadedAd = prepare(config, auction(config))

    /** The winning bid of an auction; throws [PrebidException] when there is none. */
    suspend fun auction(config: AdUnitConfig): Bid =
        BidFetcher.auction(config).winningBid ?: throw PrebidException(ResultCode.NO_BIDS, "No winning bid.")

    /**
     * The ad of a winning [bid]: plugin, HTML or video; sends the win notice. Fails with [ResultCode.TIMEOUT] when it
     * takes longer than [PrebidMobile.creativeFactoryTimeout] (banners) or
     * [PrebidMobile.creativeFactoryTimeoutPreRenderContent] (full-screen and video).
     */
    suspend fun prepare(config: AdUnitConfig, bid: Bid): LoadedAd {
        val serverConfig = ServerAdConfig.parseAndStore(bid.json.obj("ext"), bid.responseExt)
        val preRender = config.isAdType(AdFormat.INTERSTITIAL) || config.isAdType(AdFormat.VAST)
        val timeout = if (preRender) PrebidMobile.creativeFactoryTimeoutPreRenderContent else PrebidMobile.creativeFactoryTimeout
        val ad = withTimeoutOrNull(timeout.toLong().coerceAtLeast(1)) { prepareWithin(config, bid, serverConfig) }
            ?: throw PrebidException(ResultCode.TIMEOUT, "The creative took longer than $timeout ms to load.")
        return ad.also {
            it.serverConfig = serverConfig
            it.winningBid = bid
        }
    }

    private suspend fun prepareWithin(config: AdUnitConfig, bid: Bid, serverConfig: ServerAdConfig): LoadedAd {
        val rules = if (config.isRewarded) RewardedRules.parse(bid.json) else RewardedRules()
        val skadn = SkadnInfo.parse(bid.json)
        val plugin = PrebidMobilePluginRegister.preferredRenderer(
            config,
            bid.meta[KEY_RENDERER_NAME],
            bid.meta[KEY_RENDERER_VERSION],
        )
        if (plugin != null) {
            val adm = if (plugin.sendsWinNotice) bid.adm else WinNotifier.notifyWin(bid)
            val size = config.sizes.firstOrNull()
            val pluginBid = PluginBid(
                adUnit = config.pluginAdUnit(),
                adm = adm,
                price = bid.price,
                width = bid.w?.takeIf { it > 0 } ?: size?.width ?: 0,
                height = bid.h?.takeIf { it > 0 } ?: size?.height ?: 0,
                bidJson = bid.json.toString(),
            )
            return LoadedAd.Plugin(plugin, pluginBid, rules, skadn) {
                PrebidLog.info(TAG, "${plugin.name} made no ad: the SDK renders the bid.")
                build(config, bid, rules, skadn, if (plugin.sendsWinNotice) WinNotifier.notifyWin(bid) else adm, serverConfig)
                    .also {
                        it.serverConfig = serverConfig
                        it.winningBid = bid
                    }
            }
        }
        return build(config, bid, rules, skadn, WinNotifier.notifyWin(bid), serverConfig)
    }

    private suspend fun build(
        config: AdUnitConfig,
        bid: Bid,
        rules: RewardedRules,
        skadn: SkadnInfo?,
        adm: String?,
        serverConfig: ServerAdConfig,
    ): LoadedAd {
        val video = if (platformIsIos) adm?.contains("<VAST") == true else bid.isVideo
        if (video && !config.isAdType(AdFormat.VAST)) {
            throw PrebidException(ResultCode.INVALID_AD_OBJECT, "A video bid for an ad unit without the video format.")
        }
        if (adm.isNullOrBlank()) throw PrebidException(ResultCode.NO_BIDS, "No ad was found.")
        val impressionUrls = listOfNotNull(bid.burl, bid.events["imp"]).filter { it.isNotEmpty() }
        if (video) {
            val ad = try {
                VastResolver.resolve(adm, impressionUrls)
            } catch (e: VastException) {
                throw PrebidException(ResultCode.INVALID_AD_OBJECT, "VAST error ${e.code}: ${e.message}")
            }
            val maxSeconds = serverConfig.maxVideoDurationSeconds ?: config.maxVideoDurationSeconds
            val duration = ad.durationMillis
            if (maxSeconds != null && duration != null && duration > maxSeconds * 1000L) {
                throw PrebidException(
                    ResultCode.INVALID_AD_OBJECT,
                    "The video lasts $duration ms, longer than the ad unit's maximum of $maxSeconds s.",
                )
            }
            return LoadedAd.Video(ad, rules, skadn)
        }
        val size = config.sizes.firstOrNull()
        return LoadedAd.Html(
            RenderableAd(
                html = CreativeHtml.wrap(adm),
                width = bid.w?.takeIf { it > 0 } ?: size?.width ?: 0,
                height = bid.h?.takeIf { it > 0 } ?: size?.height ?: 0,
                impressionUrls = impressionUrls,
                skadn = skadn,
            ),
            rules,
        )
    }

    /**
     * Android `BidResponse.isVideo`: the bid's `ext.prebid.type`, else markup that starts with `<VAST`. iOS goes by the
     * markup alone, as its `TransactionFactory` does: any that contains `<VAST` is a video, whatever the type says.
     */
    private val Bid.isVideo: Boolean
        get() = type?.takeIf { it.isNotEmpty() }?.let { it == "video" } ?: (adm?.trimStart()?.startsWith("<VAST") == true)
}

/**
 * Android `WinNotifier`: before the creative is shown, calls the Prebid Cache URLs (`hb_cache_host` +
 * `hb_cache_path` with `hb_cache_id`, then `hb_uuid`), `nurl` and `ext.prebid.events.win`. A bid without `adm`
 * takes its markup from the first of these that answers: the `adm` of a JSON answer, or the answer itself.
 */
internal object WinNotifier {
    suspend fun notifyWin(bid: Bid): String? {
        val urls = listOfNotNull(
            cacheUrl(bid, "hb_cache_id"),
            cacheUrl(bid, "hb_uuid"),
            bid.nurl,
            bid.events["win"],
        ).filter { it.isNotEmpty() }
        var adm = bid.adm?.takeIf { it.isNotEmpty() }
        for (url in urls) {
            if (adm != null) {
                fireAndForget(url)
                continue
            }
            adm = fetchMarkup(url)
        }
        return adm
    }

    private fun cacheUrl(bid: Bid, idKey: String): String? {
        val host = bid.targeting["hb_cache_host"] ?: return null
        val path = bid.targeting["hb_cache_path"] ?: return null
        val id = bid.targeting[idKey] ?: return null
        return "https://$host$path?uuid=$id"
    }

    private suspend fun fetchMarkup(url: String): String? {
        val http = PrebidMobile.services?.http ?: return null
        val response = try {
            http.execute(HttpRequest(url, "GET", emptyMap(), null, PrebidMobile.DEFAULT_TIMEOUT_MILLIS.toLong()))
        } catch (e: CancellationException) {
            throw e // The load was cancelled or timed out: stop, don't try the next URL.
        } catch (e: Exception) {
            PrebidLog.debug("WinNotifier", "Failed to call $url: ${e.message}")
            null
        }
        val body = response?.takeIf { it.statusCode in 200..299 }?.body ?: return null
        val json = runCatching { PrebidJson.parseToJsonElement(body) as? JsonObject }.getOrNull()
        return (if (json != null) json.str("adm") else body)?.takeIf { it.isNotEmpty() }
    }
}

/** The document a creative is loaded as: the markup with the SDK's mraid.js ahead of it. */
internal object CreativeHtml {
    private val mraidScriptTag = Regex("""<script[^>]*src\s*=\s*["']?mraid\.js["']?[^>]*>\s*</script>""", RegexOption.IGNORE_CASE)
    private val headTag = Regex("<head[^>]*>", RegexOption.IGNORE_CASE)
    private val htmlTag = Regex("<html[^>]*>", RegexOption.IGNORE_CASE)

    private val head: String
        get() = "<script type=\"text/javascript\">${MraidEnvironment.script()}${MRAID_JS}</script>" +
            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no\">" +
            // As the native SDKs: no margin, and nothing clipped. An expanded ad can lay out past its first frame's
            // size; the web view itself doesn't scroll.
            "<style>html,body{margin:0;padding:0;}</style>"

    fun wrap(adm: String): String {
        // The SDK injects mraid.js itself; the creative's own reference would only 404 against the base URL.
        val markup = mraidScriptTag.replace(adm, "")
        headTag.find(markup)?.let { return markup.replaceRange(it.range.last + 1, it.range.last + 1, head) }
        htmlTag.find(markup)?.let { return markup.replaceRange(it.range.last + 1, it.range.last + 1, "<head>$head</head>") }
        return "<!DOCTYPE html><html><head>$head</head><body>$markup</body></html>"
    }
}
