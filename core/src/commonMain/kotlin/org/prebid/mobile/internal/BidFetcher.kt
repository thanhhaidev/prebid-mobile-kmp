package org.prebid.mobile.internal

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.prebid.mobile.AdSize
import org.prebid.mobile.BidInfo
import org.prebid.mobile.PrebidMobile
import org.prebid.mobile.ResultCode
import org.prebid.mobile.TargetingParams
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import org.prebid.mobile.events.AdEventType
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** The original-API bid request: validate, build, send, parse, pick keywords. */
internal object BidFetcher {
    private const val TAG = "BidFetcher"
    const val KEY_LOCAL_CACHE_ID: String = "hb_cache_id_local"

    suspend fun fetch(config: AdUnitConfig): BidInfo {
        val result = try {
            fetchOrThrow(config)
        } catch (e: PrebidException) {
            PrebidLog.warn(TAG, "Can't download bids (${e.resultCode}): ${e.message}")
            failure(e.resultCode)
        }
        if (config.nativeParameters != null) config.lastNativeCacheId = result.nativeCacheId
        return result
    }

    private suspend fun fetchOrThrow(config: AdUnitConfig): BidInfo {
        val bidResponse = auction(config)
        return toBidInfo(config, bidResponse)
    }

    /** Sends the bid request and parses the answer. Throws [PrebidException] with the result code on failure. */
    suspend fun auction(config: AdUnitConfig): BidResponse {
        validate(config)?.let { throw PrebidException(it, "Invalid ad unit or SDK configuration") }
        val services = PrebidMobile.services ?: throw PrebidException(ResultCode.SDK_NOT_INITIALIZED, "Prebid SDK is not initialized.")

        val env = RequestEnvironment.collect(services)
        val request = BidRequestBuilder.build(config, env)
        val headers = LinkedHashMap<String, String>().apply {
            put("Content-Type", "application/json")
            put("Accept", "application/json")
            env.device.userAgent?.let { put("User-Agent", it) }
            putAll(PrebidMobile.customHeaders)
        }
        val timeout = PrebidMobile.timeoutMillis.toLong().coerceAtLeast(1)
        val started = TimeSource.Monotonic.markNow()
        val events = config.events
        config.auctionId = randomEventId()
        events.emitAuction(AdEventType.AUCTION_REQUEST, latencyMillis = null)
        fun latency() = started.elapsedNow().inWholeMilliseconds
        fun failed(type: AdEventType, code: ResultCode, message: String): PrebidException {
            events.emitAuction(type, latency(), errorCode = code)
            return PrebidException(code, message)
        }
        PrebidLog.debug(TAG, "Bid request: $request")
        val response = try {
            withTimeout(timeout) {
                services.http.execute(HttpRequest(PrebidMobile.prebidServerHost, "POST", headers, request.toString(), timeout))
            }
        } catch (e: TimeoutCancellationException) {
            throw failed(AdEventType.AUCTION_TIMEOUT, ResultCode.TIMEOUT, "Timeout after ${started.elapsedNow()}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpTimeoutException) {
            throw failed(AdEventType.AUCTION_TIMEOUT, ResultCode.TIMEOUT, "Timeout: ${e.message}")
        } catch (e: HttpNetworkException) {
            throw failed(AdEventType.AUCTION_ERROR, ResultCode.NETWORK_ERROR, "Network Error: ${e.message}")
        }
        PrebidLog.debug(TAG, "Bid response ${response.statusCode} in ${started.elapsedNow()}: ${response.body}")

        when {
            response.statusCode == 204 -> throw failed(AdEventType.AUCTION_NO_BID, ResultCode.NO_BIDS, "Response code 204. No bids.")
            response.statusCode >= 400 -> throw failed(AdEventType.AUCTION_ERROR, ServerErrorParser.parse(response.body), response.body)
        }

        val bidResponse = try {
            BidResponse.parse(
                response.body,
                usesCache = config.isOriginalAdUnit || PrebidMobile.useCacheForReportingWithRenderingApi,
                filterUncached = PrebidMobile.filterOutUncachedBids && config.isOriginalAdUnit,
            )
        } catch (e: Exception) {
            throw failed(AdEventType.AUCTION_ERROR, ResultCode.PREBID_SERVER_ERROR, "Failed to parse bid response: ${e.message}")
        }
        val winner = bidResponse.winningBid
        val bidCount = bidResponse.allBids.size
        if (winner == null) {
            events.emitAuction(AdEventType.AUCTION_NO_BID, latency(), bidCount = bidCount)
        } else {
            events.emitAuction(AdEventType.AUCTION_RESPONSE, latency(), winner, bidCount)
        }
        // The original API's ad is rendered by the ad server: later events (impression) describe this bid.
        if (config.isOriginalAdUnit) events.show(winner)
        adjustTimeout(bidResponse, started.elapsedNow().inWholeMilliseconds)
        notifyDelegate(request.toString(), response.body)
        return bidResponse
    }

    internal fun toBidInfo(config: AdUnitConfig, response: BidResponse): BidInfo {
        val winner = response.winningBid
        if (winner == null) {
            if (response.onlyUncachedWinners) {
                throw PrebidException(ResultCode.NO_CACHED_BIDS, "No bids with successful Prebid Cache entries were found.")
            }
            // No designated winner: the keywords of the bids that came back are still useful to the ad server.
            if (response.allBids.isEmpty() || TargetingParams.forceSdkToChooseWinner) {
                throw PrebidException(ResultCode.NO_BIDS, "No bids")
            }
        }
        val keywords = LinkedHashMap(response.targeting)
        var nativeCacheId: String? = null
        val skadn = winner?.let { org.prebid.mobile.internal.skadn.SkadnInfo.parse(it.json) }
        if (config.nativeParameters != null && winner != null) {
            nativeCacheId = LocalCache.save(winner.json.toString(), winner.exp)
            keywords[KEY_LOCAL_CACHE_ID] = nativeCacheId
        } else if (winner != null && skadn?.product != null) {
            // As iOS: the creative names the bid, so a tap can open the App Store page with its attribution.
            keywords[KEY_LOCAL_CACHE_ID] = LocalCache.save(winner.json.toString(), winner.exp)
        }
        return BidInfo(
            resultCode = ResultCode.SUCCESS,
            targetingKeywords = keywords,
            exp = winner?.exp,
            nativeCacheId = nativeCacheId,
            events = buildMap {
                winner?.events?.get("win")?.let { put(BidInfo.EVENT_WIN, it) }
                winner?.events?.get("imp")?.let { put(BidInfo.EVENT_IMP, it) }
            },
            isTopBidFiltered = response.topBidFiltered,
            price = winner?.price,
            currency = winner?.let { response.cur?.takeIf { it.isNotEmpty() } },
            creativeId = winner?.crid,
            adId = winner?.adId,
            requestId = response.id?.takeIf { it.isNotEmpty() },
            impression = impressionPayload(winner, keywords),
        )
    }

    /**
     * Prebid Server's `ext.tmaxrequest` says how long it waits for bidders. The first response sets
     * the timeout to that plus the network time and 200 ms, at most the default, unless the publisher
     * set one. Same rule as `BidLoader.checkTmax` on Android.
     */
    private fun adjustTimeout(response: BidResponse, elapsedMillis: Long) {
        if (PrebidMobile.timeoutWasSetByPublisher || PrebidMobile.dynamicTimeoutMillis != null) return
        val tmax = response.json.obj("ext")?.int("tmaxrequest") ?: return
        PrebidMobile.dynamicTimeoutMillis =
            minOf(elapsedMillis + tmax + 200, PrebidMobile.DEFAULT_TIMEOUT_MILLIS.toLong()).toInt()
    }

    private fun notifyDelegate(request: String, response: String) {
        val delegate = PrebidMobile.eventDelegate ?: return
        PrebidMobile.scope.launch {
            runCatching { delegate.onBidResponse(request, response) }
                .onFailure { PrebidLog.warn(TAG, "PrebidEventDelegate threw ${it::class.simpleName}") }
        }
    }

    /** Video creatives are played by the ad server's player: no web view to watch, as on Android. */
    private fun impressionPayload(winner: Bid?, keywords: Map<String, String>): ImpressionPayload? {
        winner ?: return null
        val burl = winner.burl?.takeIf { it.isNotEmpty() }
        val skadn = org.prebid.mobile.internal.skadn.SkadnInfo.parse(winner.json)?.takeIf { it.impression != null }
        if (burl == null && skadn == null) return null
        val isVideo = winner.type?.takeIf { it.isNotEmpty() }?.let { it == "video" } ?: (winner.adm?.contains("<VAST") == true)
        if (isVideo) return null
        val cacheId = keywords["hb_cache_id"] ?: return null
        return ImpressionPayload(burl, cacheId, skadn)
    }

    /** Same order of checks as `AdUnit.fetchDemand` on Android. */
    internal fun validate(config: AdUnitConfig): ResultCode? {
        if (PrebidMobile.prebidServerAccountId.isBlank()) return ResultCode.INVALID_ACCOUNT_ID
        if (config.configId.isBlank()) return ResultCode.INVALID_CONFIG_ID
        val host = PrebidMobile.prebidServerHost
        if (!(host.startsWith("https://") || host.startsWith("http://")) || host.length < 10) return ResultCode.INVALID_HOST_URL
        if (config.isAdType(AdFormat.BANNER)) {
            val sizes: Collection<AdSize> = config.bannerParameters?.adSizes?.takeIf { it.isNotEmpty() } ?: config.sizes
            if (sizes.isEmpty() || sizes.any { it.width <= 0 || it.height <= 0 }) return ResultCode.INVALID_SIZE
        }
        config.minSizePercentage?.let { if (it.width !in 0..100 || it.height !in 0..100) return ResultCode.INVALID_SIZE }
        if (config.isAdType(AdFormat.NATIVE) && config.nativeParameters?.assets.isNullOrEmpty()) {
            return ResultCode.INVALID_NATIVE_REQUEST
        }
        return null
    }

    private fun failure(code: ResultCode) = BidInfo(code, null, null, null, emptyMap())
}

/** GET [url] in the background, ignoring the answer: win notices, impression and click trackers. */
internal fun fireAndForget(url: String) {
    val services = PrebidMobile.services ?: return
    PrebidMobile.scope.launch {
        runCatching {
            services.http.execute(HttpRequest(url, "GET", emptyMap(), null, PrebidMobile.DEFAULT_TIMEOUT_MILLIS.toLong()))
        }.onFailure { PrebidLog.debug("Tracking", "Failed to fire $url: ${it.message}") }
    }
}

/** In-memory store for winning native bids, read back by the native ad renderer. Entries expire. */
internal object LocalCache {
    private const val DEFAULT_EXPIRY_SECONDS = 300
    private val entries = HashMap<String, Pair<String, TimeSource.Monotonic.ValueTimeMark>>()

    @OptIn(ExperimentalUuidApi::class)
    fun save(content: String, expSeconds: Int?): String {
        val id = "Prebid_${Uuid.random()}"
        val ttl = (expSeconds?.takeIf { it > 0 } ?: DEFAULT_EXPIRY_SECONDS)
        val deadline = TimeSource.Monotonic.markNow() + ttl.seconds
        synchronizedCache { entries[id] = content to deadline }
        return id
    }

    fun get(id: String): String? = synchronizedCache {
        val entry = entries[id] ?: return@synchronizedCache null
        if (entry.second.hasPassedNow()) {
            entries.remove(id)
            null
        } else {
            entry.first
        }
    }

    fun isValid(id: String): Boolean = get(id) != null

    /** The entries that haven't expired. */
    fun values(): List<String> = synchronizedCache {
        entries.entries.removeAll { it.value.second.hasPassedNow() }
        entries.values.map { it.first }
    }

    /** Time left before [id] expires, or null if it is gone. */
    fun timeLeft(id: String): Duration? = synchronizedCache {
        entries[id]?.second?.let { -it.elapsedNow() }?.takeIf { it.isPositive() }
    }

    fun clear() = synchronizedCache { entries.clear() }

    fun setExpiry(id: String, expSeconds: Long) = synchronizedCache {
        entries[id]?.let { (content, _) -> entries[id] = content to (TimeSource.Monotonic.markNow() + expSeconds.seconds) }
    }

    // Accessed from callbacks on the main thread and from fetches on background threads.
    private val lock = SimpleLock()

    private inline fun <T> synchronizedCache(block: () -> T): T {
        lock.lock()
        try {
            return block()
        } finally {
            lock.unlock()
        }
    }
}

internal expect class SimpleLock() {
    fun lock()
    fun unlock()
}
