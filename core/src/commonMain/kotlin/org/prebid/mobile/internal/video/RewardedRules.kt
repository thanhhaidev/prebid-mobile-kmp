package org.prebid.mobile.internal.video

import kotlinx.serialization.json.JsonObject
import org.prebid.mobile.Reward
import org.prebid.mobile.internal.PrebidLog
import org.prebid.mobile.internal.arr
import org.prebid.mobile.internal.int
import org.prebid.mobile.internal.obj
import org.prebid.mobile.internal.str

/** Playback point that earns the reward of a rewarded video. */
internal enum class PlaybackEvent(val vastName: String, val fraction: Double) {
    START("start", 0.0),
    FIRST_QUARTILE("firstquartile", 0.25),
    MIDPOINT("midpoint", 0.5),
    THIRD_QUARTILE("thirdquartile", 0.75),
    COMPLETE("complete", 1.0),
    ;

    companion object {
        fun of(name: String): PlaybackEvent? = entries.firstOrNull { it.vastName.equals(name, ignoreCase = true) }
    }
}

/**
 * When a rewarded ad rewards the user and when it can be closed: the `rwdd` object of the bid's
 * `ext.prebid.passthrough` entry of type `prebidmobilesdk` (Android `RewardedExtParser`). Times are seconds.
 */
internal class RewardedRules(
    val reward: Reward? = null,
    val bannerTime: Int = DEFAULT_BANNER_TIME,
    val bannerEvent: String? = null,
    val videoTime: Int? = null,
    val videoEvent: PlaybackEvent? = null,
    val endCardTime: Int = DEFAULT_BANNER_TIME,
    val endCardEvent: String? = null,
    val postRewardTime: Int = 0,
    val autoClose: Boolean = false,
) {
    /** Video position that earns the reward: the playback event, else the time, else the end of the video. */
    fun videoRewardMillis(durationMillis: Long): Long = when {
        videoEvent != null -> (durationMillis * videoEvent.fraction).toLong()
        videoTime != null -> videoTime * 1000L
        else -> durationMillis
    }.coerceIn(0, durationMillis)

    companion object {
        /** 120 s: an HTML rewarded ad (or end card) rewards after this long on screen unless the bid says otherwise. */
        const val DEFAULT_BANNER_TIME = 120
        private const val TAG = "RewardedRules"

        fun parse(bid: JsonObject?): RewardedRules {
            val rwdd = bid?.obj("ext")?.obj("prebid")?.arr("passthrough")
                ?.firstOrNull { (it as? JsonObject)?.str("type") == "prebidmobilesdk" }
                ?.let { (it as JsonObject).obj("rwdd") }
                ?: return RewardedRules()
            val reward = rwdd.obj("reward")?.let { json ->
                val type = json.str("type").orEmpty()
                val count = json.int("count") ?: -1
                if (type.isEmpty() || count < 0) {
                    PrebidLog.warn(TAG, "No required fields (type, count) in `reward` object for the rewarded ad.")
                    null
                } else {
                    Reward(type, count, json.obj("ext")?.toString())
                }
            } ?: run {
                PrebidLog.warn(TAG, "No 'reward' object for the rewarded ad.")
                null
            }
            val completion = rwdd.obj("completion")
            val banner = completion?.obj("banner")
            val video = completion?.obj("video")
            val endCard = video?.obj("endcard")
            val close = rwdd.obj("close")
            return RewardedRules(
                reward = reward,
                bannerTime = banner?.int("time")?.takeIf { it >= 0 } ?: DEFAULT_BANNER_TIME,
                bannerEvent = banner?.str("event")?.takeIf { it.isNotEmpty() },
                videoTime = video?.int("time")?.takeIf { it >= 0 },
                videoEvent = video?.str("playbackevent")?.let(PlaybackEvent::of),
                endCardTime = endCard?.int("time")?.takeIf { it >= 0 } ?: DEFAULT_BANNER_TIME,
                endCardEvent = endCard?.str("event")?.takeIf { it.isNotEmpty() },
                postRewardTime = close?.int("postrewardtime")?.takeIf { it >= 0 } ?: 0,
                autoClose = close?.str("action") == "autoclose",
            )
        }
    }
}
