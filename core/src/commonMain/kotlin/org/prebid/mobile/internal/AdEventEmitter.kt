package org.prebid.mobile.internal

import kotlin.concurrent.Volatile
import kotlin.math.max
import kotlin.random.Random
import kotlin.time.TimeSource
import org.prebid.mobile.ResultCode
import org.prebid.mobile.events.AdEvent
import org.prebid.mobile.events.AdEventApi
import org.prebid.mobile.events.AdEventFormat
import org.prebid.mobile.events.AdEventType
import org.prebid.mobile.events.AdEvents

/** 16 random hex digits: the ids of ad events, made in memory and never stored. */
internal fun randomEventId(): String =
    Random.nextBytes(8).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

/** The random id of this run of the app, in every ad event. */
internal object AdEventSession {
    val id: String = randomEventId()
}

@OptIn(kotlin.time.ExperimentalTime::class)
private fun epochMillis(): Long = kotlin.time.Clock.System.now().toEpochMilliseconds()

/** The ad events of one ad unit: its ids and format, and the bid of the ad it shows. */
internal class AdEventEmitter(private val config: AdUnitConfig) {
    @Volatile private var bid: Bid? = null
    @Volatile private var bidAuctionId: String? = null
    @Volatile private var loadStarted: TimeSource.Monotonic.ValueTimeMark? = null

    /** The ad loaded now shows [bid], or is the ad server's own (null). Later events describe it. */
    fun show(bid: Bid?) {
        this.bid = bid
        bidAuctionId = config.auctionId
    }

    /** An ad load begins; [AdEventType.AD_LOADED] reports the time since. */
    fun loadStarted() {
        loadStarted = TimeSource.Monotonic.markNow()
    }

    /** An event about the ad shown (render, viewability, engagement, lifecycle). */
    fun emit(
        type: AdEventType,
        durationMillis: Long? = null,
        exposure: Double? = null,
        errorCode: ResultCode? = null,
    ) {
        val latency = if (type == AdEventType.AD_LOADED || type == AdEventType.AD_FAILED) {
            loadStarted?.elapsedNow()?.inWholeMilliseconds
        } else {
            null
        }
        AdEvents.send {
            event(type, bid, bidAuctionId ?: config.auctionId, latency, durationMillis, exposure, errorCode, null)
        }
    }

    /** An event about the current auction, with its winning [bid] if any. */
    fun emitAuction(type: AdEventType, latencyMillis: Long?, bid: Bid? = null, bidCount: Int? = null, errorCode: ResultCode? = null) {
        AdEvents.send { event(type, bid, config.auctionId, latencyMillis, null, null, errorCode, bidCount) }
    }

    private fun event(
        type: AdEventType,
        bid: Bid?,
        auctionId: String?,
        latencyMillis: Long?,
        durationMillis: Long?,
        exposure: Double?,
        errorCode: ResultCode?,
        bidCount: Int?,
    ): AdEvent {
        val size = config.sizes.firstOrNull()
        return AdEvent(
            type = type,
            timestampMillis = epochMillis(),
            sessionId = AdEventSession.id,
            adUnitId = config.eventUnitId,
            configId = config.configId,
            format = format(),
            api = when {
                config.isMediation -> AdEventApi.MEDIATION
                config.isOriginalAdUnit -> AdEventApi.ORIGINAL
                else -> AdEventApi.RENDERING
            },
            auctionId = auctionId,
            bidder = bid?.let { it.seat ?: it.targeting["hb_bidder"] },
            price = bid?.price,
            currency = bid?.let { it.currency ?: "USD" },
            width = bid?.let { it.w?.takeIf { w -> w > 0 } ?: size?.width },
            height = bid?.let { it.h?.takeIf { h -> h > 0 } ?: size?.height },
            creativeId = bid?.crid,
            bidCount = bidCount,
            latencyMillis = latencyMillis,
            durationMillis = durationMillis,
            exposure = exposure,
            errorCode = errorCode,
        )
    }

    private fun format(): AdEventFormat = when {
        config.isRewarded -> AdEventFormat.REWARDED
        config.isAdType(AdFormat.INTERSTITIAL) -> AdEventFormat.INTERSTITIAL
        config.isAdType(AdFormat.NATIVE) -> AdEventFormat.NATIVE
        config.isAdType(AdFormat.BANNER) -> AdEventFormat.BANNER
        config.isAdType(AdFormat.VAST) -> AdEventFormat.VIDEO
        else -> AdEventFormat.BANNER
    }
}

/**
 * MRC viewability of one creative: viewable once at least [minFraction] of it was on screen for [requiredMillis]
 * without a break (1 s for display, 2 s for video). Also adds up the time at least [minFraction] on screen and the
 * largest share seen. Fed by the sessions' exposure checks, with the time of each.
 */
internal class ViewabilityMeter(private val requiredMillis: Long, private val minFraction: Double = 0.5) {
    private var inViewSince: Long? = null
    private var lastAt: Long? = null
    private var lastInView = false

    var timeInViewMillis: Long = 0
        private set
    var maxExposure: Double = 0.0
        private set
    var isViewable: Boolean = false
        private set

    /** One exposure check at [nowMillis]; true the one time the creative becomes viewable. */
    fun update(fraction: Double, nowMillis: Long): Boolean {
        maxExposure = max(maxExposure, fraction)
        lastAt?.let { if (lastInView) timeInViewMillis += nowMillis - it }
        val inView = fraction >= minFraction
        val since = if (inView) inViewSince ?: nowMillis else null
        inViewSince = since
        lastAt = nowMillis
        lastInView = inView
        if (isViewable || since == null || nowMillis - since < requiredMillis) return false
        isViewable = true
        return true
    }

    /** The creative left the screen for good at [nowMillis]. */
    fun finish(nowMillis: Long) = update(0.0, nowMillis).let { }

    companion object {
        const val DISPLAY_MILLIS = 1_000L
        const val VIDEO_MILLIS = 2_000L
    }
}
