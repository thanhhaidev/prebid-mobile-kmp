package org.prebid.mobile.internal

import kotlinx.serialization.json.JsonObject
import org.prebid.mobile.ResultCode

internal class Bid(
    val id: String?,
    val impId: String?,
    /** Null when the bid had no `price`. */
    val price: Double?,
    val adId: String?,
    val adm: String?,
    val nurl: String?,
    val burl: String?,
    val crid: String?,
    val w: Int?,
    val h: Int?,
    val exp: Int?,
    val type: String?,
    val targeting: Map<String, String>,
    val meta: Map<String, String>,
    val events: Map<String, String>,
    val cacheBidsId: String?,
    val cacheVastId: String?,
    val json: JsonObject,
) {
    /** The response's `ext`: its `prebidmobilesdk` passthrough applies to every bid. Set by [BidResponse.parse]. */
    var responseExt: JsonObject? = null

    /** The response's `id`. Set by [BidResponse.parse]. */
    var responseId: String? = null

    /** The bidder: its `seatbid.seat`. Set by [BidResponse.parse]. */
    var seat: String? = null

    /** The response's `cur`. Set by [BidResponse.parse]. */
    var currency: String? = null

    /** A Prebid Cache entry was created, for the bid or its VAST. */
    val hasSuccessfulServerCache: Boolean get() = !cacheBidsId.isNullOrEmpty() || !cacheVastId.isNullOrEmpty()

    /** Prebid Server set the `hb_pb`/`hb_bidder` keys only on the bid it picked as the winner. */
    val hasDesignatedWinningKeywords: Boolean get() = "hb_pb" in targeting && "hb_bidder" in targeting

    companion object {
        fun parse(json: JsonObject): Bid {
            val prebid = json.obj("ext")?.obj("prebid")
            val cache = prebid?.obj("cache")
            return Bid(
                id = json.str("id"),
                impId = json.str("impid"),
                price = json.double("price"),
                adId = json.str("adid"),
                adm = json.str("adm"),
                nurl = json.str("nurl"),
                burl = json.str("burl"),
                crid = json.str("crid"),
                w = json.int("w"),
                h = json.int("h"),
                exp = json.int("exp"),
                type = prebid?.str("type"),
                targeting = prebid?.obj("targeting").toStringMap(),
                meta = prebid?.obj("meta").toStringMap(),
                events = prebid?.obj("events").toStringMap(),
                cacheBidsId = cache?.obj("bids")?.str("cacheId"),
                cacheVastId = cache?.obj("vastXml")?.str("cacheId"),
                json = json,
            )
        }
    }
}

internal class Seatbid(val seat: String?, val bids: List<Bid>)

/** A parsed `/openrtb2/auction` response, with the winning-bid rules of `BidResponse` on Android. */
internal class BidResponse private constructor(
    val id: String?,
    val cur: String?,
    val seatbids: List<Seatbid>,
    val json: JsonObject,
    /** True when filtering removed every bid that could have won. */
    val onlyUncachedWinners: Boolean,
    /** The designated winner had no cache entry and another bid was promoted. */
    val topBidFiltered: Boolean,
    private val usesCache: Boolean,
    private val promotedWinner: Bid?,
) {
    val allBids: List<Bid> get() = seatbids.flatMap { it.bids }

    val winningBid: Bid? by lazy {
        promotedWinner ?: allBids.firstOrNull { bid ->
            bid.hasDesignatedWinningKeywords && (!usesCache || "hb_cache_id" in bid.targeting)
        }
    }

    /** Keywords of every bid, so bidder-specific keys (`hb_pb_appnexus`…) are kept too. */
    val targeting: Map<String, String>
        get() = buildMap { allBids.forEach { putAll(it.targeting) } }

    val expirationSeconds: Int? get() = winningBid?.exp

    companion object {
        /**
         * @param usesCache original API ad units need `hb_cache_id`: GAM renders from Prebid Cache.
         * @param filterUncached drop bids without a Prebid Cache entry ([org.prebid.mobile.PrebidMobile.filterOutUncachedBids]).
         */
        fun parse(body: String, usesCache: Boolean, filterUncached: Boolean): BidResponse {
            val json = PrebidJson.parseToJsonElement(body) as? JsonObject
                ?: throw IllegalArgumentException("Bid response is not a JSON object")
            var removedDesignatedWinner = false
            val seatbids = json.arr("seatbid").orEmpty().mapNotNull { seatJson ->
                val seat = seatJson as? JsonObject ?: return@mapNotNull null
                val bids = seat.arr("bid").orEmpty().mapNotNull { (it as? JsonObject)?.let(Bid::parse) }.filter { bid ->
                    if (!filterUncached || bid.hasSuccessfulServerCache) return@filter true
                    if (bid.hasDesignatedWinningKeywords) removedDesignatedWinner = true
                    false
                }
                if (filterUncached && bids.isEmpty()) null else Seatbid(seat.str("seat"), bids)
            }
            val responseExt = json.obj("ext")
            val responseId = json.str("id")
            seatbids.forEach { seat ->
                seat.bids.forEach {
                    it.responseExt = responseExt
                    it.responseId = responseId
                    it.seat = seat.seat
                    it.currency = json.str("cur")
                }
            }
            val draft = BidResponse(json.str("id"), json.str("cur"), seatbids, json, false, false, usesCache, null)
            if (removedDesignatedWinner && draft.winningBid == null) {
                // The winner had no cache entry: the best remaining bid takes its place.
                val promoted = draft.allBids.maxByOrNull { it.price ?: 0.0 }
                return BidResponse(draft.id, draft.cur, seatbids, json, promoted == null, promoted != null, usesCache, promoted)
            }
            return draft
        }
    }
}

internal class PrebidException(val resultCode: ResultCode, message: String) : Exception(message)

/** Maps a Prebid Server error message to a [ResultCode], like `FetchDemandResult.parseErrorMessage` on Android. */
internal object ServerErrorParser {
    private val storedRequestNotFound = Regex("^Invalid request: Stored Request with ID=\".*\" not found.")
    private val storedImpNotFound = Regex("^Invalid request: Stored Imp with ID=\".*\" not found.")
    private val invalidBannerSize =
        Regex("^Invalid request: Request imp\\[\\d+]\\.banner\\.format\\[\\d+] must define non-zero \"h\" and \"w\" properties.")
    private const val INVALID_INTERSTITIAL_SIZE = "Invalid request: Unable to set interstitial size list"

    fun parse(message: String): ResultCode = when {
        "No bids" in message -> ResultCode.NO_BIDS
        "Timeout" in message -> ResultCode.TIMEOUT
        "Network Error" in message || "No internet" in message -> ResultCode.NETWORK_ERROR
        storedRequestNotFound.containsMatchIn(message) || "No stored request" in message -> ResultCode.INVALID_ACCOUNT_ID
        storedImpNotFound.containsMatchIn(message) || "Stored Imp with ID" in message -> ResultCode.INVALID_CONFIG_ID
        invalidBannerSize.containsMatchIn(message) || INVALID_INTERSTITIAL_SIZE in message -> ResultCode.INVALID_SIZE
        else -> ResultCode.PREBID_SERVER_ERROR
    }
}
