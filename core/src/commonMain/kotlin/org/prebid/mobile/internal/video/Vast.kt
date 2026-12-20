package org.prebid.mobile.internal.video

import org.prebid.mobile.PrebidMobile
import org.prebid.mobile.internal.HttpRequest
import org.prebid.mobile.internal.PrebidLog
import org.prebid.mobile.internal.fireAndForget
import org.prebid.mobile.internal.measurement.VerificationScript
import kotlin.random.Random

/** MIME types the platform's player plays, sent in `imp.video.mimes` and used to pick a media file. */
internal expect val SUPPORTED_VIDEO_MIME_TYPES: List<String>

/** VAST 2.0 and its wrapper, as in the native SDKs. */
internal val SUPPORTED_VIDEO_PROTOCOLS = listOf(2, 5)

/** VAST error codes the SDK reports through `<Error>` URLs (VAST 3.0, 2.4.2.3). */
internal object VastErrorCode {
    const val XML_PARSING = 100
    const val SCHEMA_VALIDATION = 101
    const val WRAPPER_TIMEOUT = 301
    const val WRAPPER_LIMIT = 302
    const val NO_ADS_AFTER_WRAPPER = 303
    const val FILE_NOT_FOUND = 401
    const val MEDIA_TIMEOUT = 402
    const val NO_SUPPORTED_MEDIA = 403
    const val MEDIA_DISPLAY_ERROR = 405
}

internal class VastException(val code: Int, message: String) : Exception(message)

// region model

internal class VastTracking(val event: String, val url: String, val offset: String?)

internal class VastMediaFile(val url: String, val type: String?, val width: Int, val height: Int)

internal class VastCompanion(
    val width: Int,
    val height: Int,
    val html: String?,
    val iframeUrl: String?,
    val staticUrl: String?,
    val clickThrough: String?,
    val clickTracking: List<String>,
    val creativeView: List<String>,
)

internal class VastLinear(
    val duration: String?,
    val skipOffset: String?,
    val mediaFiles: List<VastMediaFile>,
    val tracking: List<VastTracking>,
    val clickThrough: String?,
    val clickTracking: List<String>,
)

/** An `<Ad>`: an InLine ad, or a Wrapper pointing at the next VAST document with [adTagUri]. */
internal class VastAd(
    val id: String?,
    val isWrapper: Boolean,
    val adTagUri: String?,
    val impressions: List<String>,
    val errors: List<String>,
    val linears: List<VastLinear>,
    val companions: List<VastCompanion>,
    /** `<AdVerifications>` (VAST 4) and `<Extension type="AdVerifications">` (VAST 3): OM verification scripts. */
    val verifications: List<VerificationScript> = emptyList(),
)

internal class VastDocument(val ads: List<VastAd>, val errors: List<String>)

// endregion

internal object VastParser {
    /** Throws [VastException] 100 for malformed XML, 101 when it isn't a VAST document. */
    fun parse(xml: String): VastDocument {
        val root = try {
            Xml.parse(xml.trim())
        } catch (e: XmlException) {
            throw VastException(VastErrorCode.XML_PARSING, "Invalid VAST XML: ${e.message}")
        }
        if (root.localName != "VAST") throw VastException(VastErrorCode.SCHEMA_VALIDATION, "The root element is <${root.name}>, not <VAST>")
        val ads = root.children("Ad").mapNotNull(::ad)
        return VastDocument(ads, root.children("Error").urls())
    }

    private fun ad(ad: XmlElement): VastAd? {
        val inline = ad.child("InLine")
        val wrapper = ad.child("Wrapper")
        val body = inline ?: wrapper ?: return null
        val creatives = body.child("Creatives")?.children("Creative").orEmpty()
        return VastAd(
            id = ad.attr("id"),
            isWrapper = inline == null,
            adTagUri = wrapper?.child("VASTAdTagURI")?.value?.takeIf { it.isNotEmpty() },
            impressions = body.children("Impression").urls(),
            errors = body.children("Error").urls(),
            linears = creatives.mapNotNull { it.child("Linear")?.let(::linear) },
            companions = creatives.flatMap { creative ->
                creative.child("CompanionAds")?.children("Companion").orEmpty().map(::companion)
            },
            verifications = verifications(body),
        )
    }

    private fun verifications(body: XmlElement): List<VerificationScript> {
        val extensions = body.child("Extensions")?.children("Extension").orEmpty()
            .filter { it.attr("type") == "AdVerifications" }
            .mapNotNull { it.child("AdVerifications") }
        return (listOfNotNull(body.child("AdVerifications")) + extensions)
            .flatMap { it.children("Verification") }
            .mapNotNull { verification ->
                // Like Android: an entry without a script is skipped.
                val url = verification.children("JavaScriptResource").map { it.value }.firstOrNull { it.isNotEmpty() }
                    ?: return@mapNotNull null
                VerificationScript(
                    vendor = verification.attr("vendor")?.trim()?.takeIf { it.isNotEmpty() },
                    url = url,
                    parameters = verification.child("VerificationParameters")?.value?.takeIf { it.isNotEmpty() },
                )
            }
    }

    private fun linear(linear: XmlElement): VastLinear {
        val clicks = linear.child("VideoClicks")
        return VastLinear(
            duration = linear.child("Duration")?.value,
            skipOffset = linear.attr("skipoffset")?.trim()?.takeIf { it.isNotEmpty() },
            mediaFiles = linear.child("MediaFiles")?.children("MediaFile").orEmpty().mapNotNull { file ->
                val url = file.value.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                VastMediaFile(url, file.attr("type")?.trim(), file.attr("width").dimension(), file.attr("height").dimension())
            },
            tracking = linear.child("TrackingEvents")?.children("Tracking").orEmpty().mapNotNull { tracking ->
                val event = tracking.attr("event") ?: return@mapNotNull null
                val url = tracking.value.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                VastTracking(event, url, tracking.attr("offset")?.trim())
            },
            clickThrough = clicks?.child("ClickThrough")?.value?.takeIf { it.isNotEmpty() },
            clickTracking = clicks?.children("ClickTracking").orEmpty().urls(),
        )
    }

    private fun companion(companion: XmlElement): VastCompanion = VastCompanion(
        width = companion.attr("width").dimension(),
        height = companion.attr("height").dimension(),
        html = companion.child("HTMLResource")?.value?.takeIf { it.isNotEmpty() },
        iframeUrl = companion.child("IFrameResource")?.value?.takeIf { it.isNotEmpty() },
        staticUrl = companion.child("StaticResource")?.value?.takeIf { it.isNotEmpty() },
        clickThrough = companion.child("CompanionClickThrough")?.value?.takeIf { it.isNotEmpty() },
        clickTracking = companion.children("CompanionClickTracking").urls(),
        creativeView = companion.child("TrackingEvents")?.children("Tracking").orEmpty()
            .filter { it.attr("event") == "creativeView" }.urls(),
    )

    private fun List<XmlElement>.urls(): List<String> = map { it.value }.filter { it.isNotEmpty() }

    private fun String?.dimension(): Int = this?.trim()?.toIntOrNull()?.coerceAtLeast(0) ?: 0
}

// region the ad to play

/** Linear events the SDK tracks (VAST 3.0, 2.3.1.4), by their VAST name. */
internal enum class VideoEvent(val vastName: String) {
    CREATIVE_VIEW("creativeView"),
    START("start"),
    FIRST_QUARTILE("firstQuartile"),
    MIDPOINT("midpoint"),
    THIRD_QUARTILE("thirdQuartile"),
    COMPLETE("complete"),
    MUTE("mute"),
    UNMUTE("unmute"),
    PAUSE("pause"),
    RESUME("resume"),
    SKIP("skip"),
    CLOSE_LINEAR("closeLinear"),
    ;

    companion object {
        fun of(name: String): VideoEvent? = entries.firstOrNull { it.vastName.equals(name, ignoreCase = true) }
    }
}

/** The companion shown after the video, as HTML for a web view. */
internal class EndCard(
    val html: String,
    val width: Int,
    val height: Int,
    val clickTracking: List<String>,
    val viewUrls: List<String>,
)

/** A `progress` tracker: fired once when playback passes [offset] (a time or a percentage). */
internal class ProgressTracker(val offset: String, val url: String)

/**
 * Everything needed to play one VAST ad: the InLine ad's media and creative, with the trackers of every
 * Wrapper that led to it.
 */
internal class VideoAd(
    val mediaUrl: String,
    val width: Int,
    val height: Int,
    val durationMillis: Long?,
    val skipOffset: String?,
    val clickThrough: String?,
    val tracking: Map<VideoEvent, List<String>>,
    val progress: List<ProgressTracker>,
    /** VAST `<Impression>`s plus the bid's own impression URLs. */
    val impressions: List<String>,
    val clickTracking: List<String>,
    val errorUrls: List<String>,
    val endCard: EndCard?,
    /** OM verification scripts of the Wrappers and the InLine ad. */
    val verifications: List<VerificationScript> = emptyList(),
)

/**
 * Turns the winning bid's VAST into a [VideoAd]: follows Wrappers (at most [WRAPPER_LIMIT]), picks the first InLine
 * ad with a playable Linear creative, its best media file and best companion. Failures fire the `<Error>` URLs
 * collected so far with the VAST error code, then throw [VastException].
 */
internal object VastResolver {
    const val WRAPPER_LIMIT = 5
    private const val TAG = "VAST"

    suspend fun resolve(xml: String, extraImpressions: List<String> = emptyList()): VideoAd {
        val wrappers = ArrayList<VastAd>()
        var document = parseOrReport(xml, wrappers)
        while (true) {
            val playable = document.ads.firstOrNull { !it.isWrapper && it.linears.any { linear -> bestMediaFile(linear) != null } }
            if (playable != null) return build(wrappers, playable, extraImpressions)

            val wrapper = document.ads.firstOrNull { it.isWrapper && it.adTagUri != null }
            if (wrapper == null) {
                val inline = document.ads.firstOrNull { !it.isWrapper }
                val code = when {
                    inline != null && inline.linears.isNotEmpty() -> VastErrorCode.NO_SUPPORTED_MEDIA
                    wrappers.isNotEmpty() -> VastErrorCode.NO_ADS_AFTER_WRAPPER
                    else -> null
                }
                if (code != null) fail(errorUrls(wrappers, inline, document), code, "No playable media file in the VAST response")
                throw VastException(VastErrorCode.NO_ADS_AFTER_WRAPPER, "The VAST response has no ad")
            }
            wrappers += wrapper
            if (wrappers.size > WRAPPER_LIMIT) {
                fail(errorUrls(wrappers, null, null), VastErrorCode.WRAPPER_LIMIT, "More than $WRAPPER_LIMIT VAST wrappers")
            }
            val next = fetch(wrapper.adTagUri!!)
                ?: fail(errorUrls(wrappers, null, null), VastErrorCode.WRAPPER_TIMEOUT, "Couldn't load the wrapped VAST ${wrapper.adTagUri}")
            document = parseOrReport(next, wrappers)
        }
    }

    private fun parseOrReport(xml: String, wrappers: List<VastAd>): VastDocument = try {
        VastParser.parse(xml)
    } catch (e: VastException) {
        fail(errorUrls(wrappers, null, null), e.code, e.message ?: "Invalid VAST")
    }

    private suspend fun fetch(url: String): String? {
        val http = PrebidMobile.services?.http ?: return null
        return runCatching {
            http.execute(HttpRequest(url, "GET", emptyMap(), null, PrebidMobile.DEFAULT_TIMEOUT_MILLIS.toLong()))
        }.getOrNull()?.takeIf { it.statusCode in 200..299 }?.body?.takeIf { it.isNotBlank() }
    }

    /** The InLine ad's error URLs first, then those of the Wrappers that led to it. */
    private fun errorUrls(wrappers: List<VastAd>, inline: VastAd?, document: VastDocument?): List<String> =
        inline?.errors.orEmpty() + document?.errors.orEmpty() + wrappers.asReversed().flatMap { it.errors }

    private fun fail(urls: List<String>, code: Int, message: String): Nothing {
        PrebidLog.warn(TAG, "$message (VAST error $code)")
        reportError(urls, code)
        throw VastException(code, message)
    }

    /** Highest resolution among the media files the platform plays, as in the native SDKs. */
    fun bestMediaFile(linear: VastLinear): VastMediaFile? = linear.mediaFiles
        .filter { file -> file.type != null && SUPPORTED_VIDEO_MIME_TYPES.any { it.equals(file.type, ignoreCase = true) } }
        .maxByOrNull { it.width.toLong() * it.height }

    private fun build(wrappers: List<VastAd>, ad: VastAd, extraImpressions: List<String>): VideoAd {
        val linear = ad.linears.first { bestMediaFile(it) != null }
        val media = bestMediaFile(linear)!!
        // Tracking of the Wrappers' Linear creatives, then the InLine one's.
        val trackers = wrappers.flatMap { w -> w.linears.flatMap { it.tracking } } + linear.tracking
        val byEvent = trackers.mapNotNull { t -> VideoEvent.of(t.event)?.let { it to t.url } }
            .groupBy({ it.first }, { it.second })
        // As iOS: VAST 2.0's `close` is VAST 3.0's `closeLinear`, which a VAST 3.0 ad may list too. Both are
        // requested when the ad closes, a URL listed under both once.
        val closeLinear = byEvent[VideoEvent.CLOSE_LINEAR].orEmpty()
        val close = trackers.filter { it.event.equals("close", ignoreCase = true) && it.url !in closeLinear }.map { it.url }
        val tracking = if (close.isEmpty()) byEvent else byEvent + (VideoEvent.CLOSE_LINEAR to closeLinear + close)
        return VideoAd(
            mediaUrl = media.url,
            width = media.width,
            height = media.height,
            durationMillis = linear.duration?.let(::parseVastTime),
            skipOffset = linear.skipOffset,
            clickThrough = linear.clickThrough,
            tracking = tracking,
            progress = trackers.filter { it.event == "progress" && it.offset != null }.map { ProgressTracker(it.offset!!, it.url) },
            impressions = (wrappers.flatMap { it.impressions } + ad.impressions + extraImpressions).filter { it.isNotEmpty() },
            clickTracking = wrappers.flatMap { w -> w.linears.flatMap { it.clickTracking } } + linear.clickTracking,
            errorUrls = errorUrls(wrappers, ad, null),
            endCard = bestCompanion(ad.companions)?.let(::endCard),
            verifications = wrappers.flatMap { it.verifications } + ad.verifications,
        )
    }

    /** As in the native SDKs: HTML, then iframe, then static resources; the largest among equals. */
    private fun bestCompanion(companions: List<VastCompanion>): VastCompanion? = companions
        .filter { it.html != null || it.iframeUrl != null || it.staticUrl != null }
        .maxWithOrNull(compareBy<VastCompanion> { if (it.html != null) 3 else if (it.iframeUrl != null) 2 else 1 }
            .thenBy { it.width.toLong() * it.height })

    private fun endCard(companion: VastCompanion): EndCard {
        val click = companion.clickThrough?.let { escapeAttribute(it) }
        val html = when {
            companion.html != null -> companion.html
            companion.iframeUrl != null ->
                "<iframe src=\"${escapeAttribute(companion.iframeUrl)}\" width=\"${companion.width}\" height=\"${companion.height}\" " +
                    "frameborder=\"0\" scrolling=\"no\" style=\"border:0\"></iframe>"
            else -> {
                val image = "<img src=\"${escapeAttribute(companion.staticUrl!!)}\" style=\"max-width:100%;max-height:100%\">"
                "<div id=\"ad\" align=\"center\">${if (click != null) "<a href=\"$click\">$image</a>" else image}</div>"
            }
        }
        return EndCard(html, companion.width, companion.height, companion.clickTracking, companion.creativeView)
    }

    private fun escapeAttribute(value: String) = value.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;")
}

/** Fires VAST `<Error>` URLs with their `[ERRORCODE]` macro filled in. */
internal fun reportError(urls: List<String>, code: Int) {
    urls.forEach { fireAndForget(expandVastMacros(it, code)) }
}

/** `[ERRORCODE]` and `[CACHEBUSTING]` (a random 8-digit number), the macros the native SDKs fill in. */
internal fun expandVastMacros(url: String, errorCode: Int? = null): String {
    var result = url
    if (errorCode != null) result = result.replace("[ERRORCODE]", errorCode.toString())
    if ("[CACHEBUSTING]" in result) result = result.replace("[CACHEBUSTING]", Random.nextInt(10_000_000, 100_000_000).toString())
    return result
}

/** `HH:MM:SS` or `HH:MM:SS.mmm` in milliseconds, or null. */
internal fun parseVastTime(value: String): Long? {
    val parts = value.trim().split(':')
    if (parts.size != 3) return null
    val hours = parts[0].toLongOrNull() ?: return null
    val minutes = parts[1].toLongOrNull() ?: return null
    val seconds = parts[2].toDoubleOrNull() ?: return null
    if (hours < 0 || minutes < 0 || seconds < 0) return null
    return hours * 3_600_000 + minutes * 60_000 + (seconds * 1000).toLong()
}

/** A VAST offset (`skipoffset`, progress `offset`): a time, or a percentage of [durationMillis]. */
internal fun resolveVastOffset(value: String, durationMillis: Long?): Long? {
    val trimmed = value.trim()
    if (trimmed.endsWith("%")) {
        val percent = trimmed.dropLast(1).trim().toDoubleOrNull() ?: return null
        if (durationMillis == null || durationMillis <= 0 || percent < 0) return null
        return (durationMillis * percent.coerceAtMost(100.0) / 100).toLong()
    }
    return parseVastTime(trimmed)
}

// endregion
