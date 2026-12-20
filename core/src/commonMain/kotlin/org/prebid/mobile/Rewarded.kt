package org.prebid.mobile

/** What the user earns from a rewarded ad: `rwdd.reward` of the bid's Prebid Mobile SDK passthrough. */
@kotlin.native.ObjCName("PrebidReward", "Reward", exact = true)
public class Reward(public val type: String, public val count: Int, public val extJson: String?) {
    override fun toString(): String = "Reward(type=$type, count=$count, ext=$extJson)"
    override fun equals(other: Any?): Boolean =
        other is Reward && other.type == type && other.count == count && other.extJson == extJson
    override fun hashCode(): Int = (type.hashCode() * 31 + count) * 31 + (extJson?.hashCode() ?: 0)
}
