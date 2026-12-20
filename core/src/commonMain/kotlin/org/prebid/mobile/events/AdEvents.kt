package org.prebid.mobile.events

import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.jvm.JvmStatic
import kotlin.native.HiddenFromObjC
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.prebid.mobile.PrebidMobile
import org.prebid.mobile.ResultCode
import org.prebid.mobile.internal.PrebidLog
import org.prebid.mobile.internal.UserConsent

/** The stage of an ad's life an [AdEventType] belongs to. */
public enum class AdEventStage { AUCTION, DECISION, RENDER, VIEWABILITY, ENGAGEMENT, LIFECYCLE }

/**
 * What happened. [eventName] is a stable snake_case name, for forwarding to an analytics tool.
 */
public enum class AdEventType(public val eventName: String, public val stage: AdEventStage) {
    /** A bid request went to Prebid Server. */
    AUCTION_REQUEST("auction_request", AdEventStage.AUCTION),

    /** Prebid Server answered with a winning bid: bidder, price, size, latency. */
    AUCTION_RESPONSE("auction_response", AdEventStage.AUCTION),

    /** Prebid Server answered without a winning bid (HTTP 204 or an empty `seatbid`). */
    AUCTION_NO_BID("auction_no_bid", AdEventStage.AUCTION),

    /** Prebid Server didn't answer within `PrebidMobile.timeoutMillis`. */
    AUCTION_TIMEOUT("auction_timeout", AdEventStage.AUCTION),

    /** The request failed: network error, server error or an answer that couldn't be read. */
    AUCTION_ERROR("auction_error", AdEventStage.AUCTION),

    /** The primary ad server (GAM, a mediation network) picked Prebid's bid. */
    PREBID_WON("prebid_won", AdEventStage.DECISION),

    /** The primary ad server showed its own ad. */
    AD_SERVER_WON("ad_server_won", AdEventStage.DECISION),

    /** The ad is ready: a banner shows it, an interstitial can be shown. [AdEvent.latencyMillis]: since the load began. */
    AD_LOADED("ad_loaded", AdEventStage.RENDER),

    /** The ad unit reported a failure to the app, with [AdEvent.errorCode]. */
    AD_FAILED("ad_failed", AdEventStage.RENDER),

    /** The first pixel of the creative is on screen: the moment the SDK fires `burl`. */
    IMPRESSION("impression", AdEventStage.VIEWABILITY),

    /** MRC viewable: half the creative on screen for 1 continuous second (display) or 2 seconds of play (video). */
    VIEWABLE_IMPRESSION("viewable_impression", AdEventStage.VIEWABILITY),

    /** The creative left: [AdEvent.durationMillis] it spent at least half on screen, [AdEvent.exposure] the most of it seen. */
    VIEW_ENDED("view_ended", AdEventStage.VIEWABILITY),

    CLICK("click", AdEventStage.ENGAGEMENT),
    CLOSE("close", AdEventStage.ENGAGEMENT),

    /** A rewarded ad gave its reward. */
    REWARD("reward", AdEventStage.ENGAGEMENT),

    VIDEO_START("video_start", AdEventStage.ENGAGEMENT),
    VIDEO_FIRST_QUARTILE("video_first_quartile", AdEventStage.ENGAGEMENT),
    VIDEO_MIDPOINT("video_midpoint", AdEventStage.ENGAGEMENT),
    VIDEO_THIRD_QUARTILE("video_third_quartile", AdEventStage.ENGAGEMENT),
    VIDEO_COMPLETE("video_complete", AdEventStage.ENGAGEMENT),
    VIDEO_PAUSE("video_pause", AdEventStage.ENGAGEMENT),
    VIDEO_RESUME("video_resume", AdEventStage.ENGAGEMENT),
    VIDEO_MUTE("video_mute", AdEventStage.ENGAGEMENT),
    VIDEO_UNMUTE("video_unmute", AdEventStage.ENGAGEMENT),
    VIDEO_SKIP("video_skip", AdEventStage.ENGAGEMENT),

    /** The video was closed before it completed (VAST `closeLinear`). */
    VIDEO_CLOSE("video_close", AdEventStage.ENGAGEMENT),

    /** A banner or an original ad unit starts its next automatic refresh. */
    REFRESH("refresh", AdEventStage.LIFECYCLE),

    /** The loaded bid's `exp` ran out. */
    EXPIRED("expired", AdEventStage.LIFECYCLE),
}

/** The kind of ad unit an event comes from. */
public enum class AdEventFormat { BANNER, VIDEO, NATIVE, INTERSTITIAL, REWARDED }

/** Which of the SDK's APIs the ad unit belongs to. */
public enum class AdEventApi { ORIGINAL, RENDERING, MEDIATION }

/**
 * One ad event. It describes the ad, never the user: no device identifiers, no IP or location data. The ids are random
 * and live in memory only: [sessionId] for the app's process, [adUnitId] for one ad unit object, [auctionId] for one
 * bid request.
 */
public class AdEvent internal constructor(
    public val type: AdEventType,
    /** Wall-clock time, milliseconds since the Unix epoch. */
    public val timestampMillis: Long,
    public val sessionId: String,
    public val adUnitId: String,
    /** The ad unit's Prebid Server stored impression id. */
    public val configId: String,
    public val format: AdEventFormat,
    public val api: AdEventApi,
    public val auctionId: String?,
    /** The winning bidder (`seatbid.seat`, else `hb_bidder`). */
    public val bidder: String?,
    /** The bid's CPM, in [currency]. */
    public val price: Double?,
    public val currency: String?,
    public val width: Int?,
    public val height: Int?,
    public val creativeId: String?,
    /** Bids in the response, on [AdEventType.AUCTION_RESPONSE]. */
    public val bidCount: Int?,
    /** Time from the request (auction events) or the load (render events) to this event. */
    public val latencyMillis: Long?,
    /** Time in view, on [AdEventType.VIEW_ENDED]. */
    public val durationMillis: Long?,
    /** Share of the creative on screen, 0 to 1. */
    public val exposure: Double?,
    public val errorCode: ResultCode?,
) {
    /** Same as [AdEventType.eventName]. */
    public val name: String get() = type.eventName

    /**
     * The event as flat parameters, for an analytics tool: snake_case keys, values String, Long, Int or Double, and
     * no entry for what is unknown.
     */
    public fun toMap(): Map<String, Any> = buildMap {
        put("event", name)
        put("stage", type.stage.name.lowercase())
        put("timestamp_ms", timestampMillis)
        put("session_id", sessionId)
        put("ad_unit_id", adUnitId)
        put("config_id", configId)
        put("format", format.name.lowercase())
        put("api", api.name.lowercase())
        auctionId?.let { put("auction_id", it) }
        bidder?.let { put("bidder", it) }
        price?.let { put("price", it) }
        currency?.let { put("currency", it) }
        width?.let { put("width", it) }
        height?.let { put("height", it) }
        creativeId?.let { put("creative_id", it) }
        bidCount?.let { put("bid_count", it) }
        latencyMillis?.let { put("latency_ms", it) }
        durationMillis?.let { put("duration_ms", it) }
        exposure?.let { put("exposure", it) }
        errorCode?.let { put("error_code", it.name.lowercase()) }
    }

    override fun toString(): String = "AdEvent${toMap()}"
}

/** Hears every [AdEvent] of every ad unit, on the main thread. */
public fun interface AdEventListener {
    public fun onAdEvent(event: AdEvent)
}

/**
 * The SDK's ad event stream. Nothing is collected until the app adds a listener (or collects [events]), and nothing
 * leaves the device: the events go to the app's own code only.
 *
 * Events follow the user's choices, read from the CMP's IAB keys or `TargetingParams`: none while `subjectToCOPPA` is
 * set, and none where GDPR applies unless TCF purpose 7 ("measure advertising performance") has consent or
 * legitimate interest. US Privacy and GPP opt-outs are about selling or sharing data; the stream shares nothing, so
 * it is the app's job to honour them where it forwards events.
 */
@OptIn(ExperimentalAtomicApi::class, kotlin.experimental.ExperimentalObjCRefinement::class)
public object AdEvents {
    private val registered = AtomicReference<List<AdEventListener>>(emptyList())
    private val listeners: List<AdEventListener> get() = registered.load()

    private fun updateListeners(change: (List<AdEventListener>) -> List<AdEventListener>) {
        while (true) {
            val old = registered.load()
            if (registered.compareAndSet(old, change(old))) return
        }
    }

    private val stream = MutableSharedFlow<AdEvent>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Every event, for Kotlin coroutines: `AdEvents.events.collect { … }`. Collecting turns the stream on, like a listener. */
    @HiddenFromObjC
    public val events: SharedFlow<AdEvent> = stream.asSharedFlow()

    /** Adds [listener]; adding one twice has no effect. Android Java: `AdEvents.addListener(event -> …)`. */
    @JvmStatic
    public fun addListener(listener: AdEventListener) {
        updateListeners { list -> if (list.any { it === listener }) list else list + listener }
    }

    @JvmStatic
    public fun removeListener(listener: AdEventListener) {
        updateListeners { list -> list.filter { it !== listener } }
    }

    @JvmStatic
    public fun removeAllListeners() {
        updateListeners { emptyList() }
    }

    /** True when the user's privacy signals allow ad events now; while false, none are sent. */
    @JvmStatic
    public val isAllowedByConsent: Boolean
        get() = measurementAllowed(UserConsent(PrebidMobile.services?.storage))

    internal val isActive: Boolean get() = listeners.isNotEmpty() || stream.subscriptionCount.value > 0

    /** Builds and sends an event when someone listens and consent allows it. Any thread. */
    internal inline fun send(build: () -> AdEvent) {
        if (!isActive || !isAllowedByConsent) return
        deliver(build())
    }

    internal fun deliver(event: AdEvent) {
        stream.tryEmit(event)
        if (listeners.isEmpty()) return
        queue.trySend(event)
        consumer
    }

    /** Events wait here, so listeners get them one at a time and in order, whatever thread sent them. */
    private val queue = Channel<AdEvent>(Channel.UNLIMITED)

    private val consumer by lazy {
        PrebidMobile.scope.launch {
            for (event in queue) {
                val targets = listeners
                if (targets.isEmpty()) continue
                withContext(PrebidMobile.callbackDispatcher) {
                    for (listener in targets) {
                        try {
                            listener.onAdEvent(event)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            PrebidLog.error("AdEvents", "An ad event listener failed: ${e.message}")
                        }
                    }
                }
            }
        }
    }

    /**
     * COPPA turns events off. Where GDPR applies, TCF purpose 7 ("measure advertising performance") needs consent or
     * legitimate interest; with no TCF data at all, nothing is known to allow it.
     */
    internal fun measurementAllowed(consent: UserConsent): Boolean {
        if (consent.subjectToCoppa == true) return false
        if (consent.subjectToGdpr != true) return true
        return consent.purposeConsents?.getOrNull(PURPOSE_MEASURE_ADS) == '1' ||
            consent.purposeLegitimateInterests?.getOrNull(PURPOSE_MEASURE_ADS) == '1'
    }

    /** Index of TCF purpose 7 in the IAB purpose strings. */
    private const val PURPOSE_MEASURE_ADS = 6
}
