package org.prebid.mobile.compose

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.prebid.mobile.PrebidAdError
import org.prebid.mobile.Reward

/** Where a full-screen ad is: what a screen shows its Show button for, or its error. */
public enum class PrebidAdStatus {
    /** Not loaded yet: call [PrebidFullScreenAd.load]. */
    IDLE,
    LOADING,

    /** Ready: [PrebidFullScreenAd.show] shows it. */
    LOADED,

    /** It failed to load or to show: [PrebidFullScreenAd.error] says why. */
    FAILED,
    SHOWING,

    /** The user closed it. Load again for another ad. */
    CLOSED,
}

/**
 * A full-screen ad with Compose state: [status], [error] and [reward] are snapshot state, so a composable that reads
 * them recomposes when they change. [adUnit] is the ad unit itself, for its other settings.
 */
@Stable
public class PrebidFullScreenAd<T : Any> internal constructor(
    public val adUnit: T,
    private val loadAd: () -> Unit,
    private val showAd: () -> Unit,
) {
    public var status: PrebidAdStatus by mutableStateOf(PrebidAdStatus.IDLE)
        private set

    /** Why the last load or show failed; null after a new [load]. */
    public var error: PrebidAdError? by mutableStateOf(null)
        private set

    /** What the user earned from a rewarded ad (the bid's `rwdd.reward`, if it has one); null after a new [load]. */
    public var reward: Reward? by mutableStateOf(null)
        private set

    /** Whether the user earned the reward of a rewarded ad since the last [load]. */
    public var isRewarded: Boolean by mutableStateOf(false)
        private set

    public val isLoaded: Boolean get() = status == PrebidAdStatus.LOADED

    /** Runs an auction and loads the winning ad. */
    public fun load() {
        error = null
        reward = null
        isRewarded = false
        status = PrebidAdStatus.LOADING
        loadAd()
    }

    /** Shows the loaded ad; false, doing nothing, when none is loaded. */
    public fun show(): Boolean {
        if (status != PrebidAdStatus.LOADED) return false
        status = PrebidAdStatus.SHOWING
        showAd()
        return true
    }

    internal fun onLoaded() {
        status = PrebidAdStatus.LOADED
    }

    internal fun onDisplayed() {
        status = PrebidAdStatus.SHOWING
    }

    internal fun onFailed(error: PrebidAdError) {
        this.error = error
        status = PrebidAdStatus.FAILED
    }

    internal fun onClosed() {
        status = PrebidAdStatus.CLOSED
    }

    internal fun onRewarded(reward: Reward?) {
        this.reward = reward
        isRewarded = true
    }
}
