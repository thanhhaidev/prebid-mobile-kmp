package org.prebid.mobile.internal.rendering

import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.prebid.mobile.PrebidAdError
import org.prebid.mobile.Position
import org.prebid.mobile.PrebidMobile
import org.prebid.mobile.ResultCode
import org.prebid.mobile.Reward
import org.prebid.mobile.internal.fireAndForget
import org.prebid.mobile.internal.measurement.FriendlyObstruction
import org.prebid.mobile.internal.measurement.MeasurementSession
import org.prebid.mobile.internal.measurement.MediaEvent
import org.prebid.mobile.internal.platformIsIos
import org.prebid.mobile.internal.video.EndCard
import org.prebid.mobile.internal.video.RewardedRules
import org.prebid.mobile.internal.video.VideoAd
import org.prebid.mobile.internal.video.VideoCallbacks
import org.prebid.mobile.internal.AdEventEmitter
import org.prebid.mobile.internal.video.VideoPlayer
import org.prebid.mobile.internal.video.VideoSession
import org.prebid.mobile.internal.video.expandVastMacros
import org.prebid.mobile.internal.video.resolveVastOffset
import kotlin.math.min

/**
 * Where the SDK's close button is: not there yet, not there while the skip delay runs ([CloseMode.COUNTDOWN]), shown,
 * or invisible but tappable (MRAID). [CloseButtonFace] says what it shows.
 */
internal enum class CloseMode { HIDDEN, COUNTDOWN, VISIBLE, TRANSPARENT }

/** The platform's full-screen ad screen (Android activity, iOS presented view controller). Main thread only. */
internal interface FullScreen {
    /** Shows a web view for [session], at its ad's size, in place of what was shown, and starts the session in it. */
    fun showCreative(session: DisplaySession)

    /** Shows [player]'s view, the video fitted in the screen. */
    fun showVideo(player: VideoPlayer)

    /** [skips]: a tap skips the video to its end card, and the button shows ⏭ ([CloseButtonFace]). */
    fun setCloseButton(mode: CloseMode, countdownSeconds: Int, skips: Boolean)

    /** Size and corner of the close button; the sound button takes the other top corner. */
    fun setButtonLayout(layout: ButtonLayout)
    fun setSoundButton(visible: Boolean, muted: Boolean)

    /**
     * The countdown ring in the bottom-left corner (iOS `isVideoProgressIndicatorVisible`): [remainingMillis] of
     * [totalMillis] left; null hides it.
     */
    fun setProgress(remainingMillis: Long?, totalMillis: Long)

    /** The Watch Again button in the middle of the screen, after a video that doesn't close itself. */
    fun setWatchAgain(visible: Boolean)

    /** The screen's own controls over the ad (close and sound buttons), for Open Measurement. */
    fun friendlyObstructions(): List<FriendlyObstruction>
    fun dismiss()
}

/** What the full-screen screen reports. */
internal interface FullScreenHost {
    /** The screen is up: from now on it can show the ad. */
    fun onScreenReady(screen: FullScreen)
    fun onCloseTapped()
    fun onSoundTapped()
    fun onVideoTapped()
    fun onWatchAgainTapped()

    /** Android back: closes the ad when the close button would. */
    fun onBackPressed()

    /** The screen went away without the SDK closing it (the system finished the activity...). */
    fun onScreenGone()
}

internal interface FullScreenEvents {
    fun onDisplayed()
    fun onClicked()
    fun onClosed()
    fun onFailed(error: PrebidAdError)
    fun onReward(reward: Reward?)
}

/**
 * Size and place of a full-screen button. [area] is the button's side as a fraction of the screen's shorter side,
 * used when between 0.05 and 1 (else the SDK's default size, at least 25 dp / pt); [position] [Position.TOP_LEFT] puts it
 * top left, anything else top right, as in the native SDKs.
 */
internal data class ButtonLayout(val area: Double = 0.0, val position: Position = Position.TOP_RIGHT) {
    val isLeft: Boolean get() = position == Position.TOP_LEFT

    /** The button's side for a screen whose shorter side is [shortSide], or null for the default size. */
    fun sideOrNull(shortSide: Double, minSide: Double = MIN_SIDE): Double? =
        if (area < MIN_AREA || area > 1.0) null else maxOf(shortSide * area, minSide)

    companion object {
        const val MIN_AREA = 0.05
        const val MIN_SIDE = 25.0
    }
}

/**
 * Settings of an interstitial ad unit (`skipDelay`, `isMuted`, `isSoundButtonVisible`, `closeButtonArea`,
 * `closeButtonPosition`, `skipButtonArea`, `skipButtonPosition` in the native SDKs). The skip button is the close
 * button while a video with an end card plays: it skips to the end card.
 */
internal class VideoOptions(
    val skipDelaySeconds: Int,
    val muted: Boolean,
    val soundButtonVisible: Boolean,
    val closeButton: ButtonLayout = ButtonLayout(),
    val skipButton: ButtonLayout = ButtonLayout(),
    /** What the end of an interstitial's video (not rewarded, no end card) does. */
    val videoEnd: VideoEnd = VideoEnd.CLOSE_BUTTON,
    /** The countdown ring; null: the platform's default for the ad ([VideoEnd.defaultProgressIndicator]). */
    val progressIndicator: Boolean? = null,
) {
    fun showsProgressIndicator(rewarded: Boolean): Boolean = progressIndicator ?: VideoEnd.defaultProgressIndicator(rewarded)
}

/**
 * The end of an interstitial video without end card. By default the close button shows, on both platforms, as the
 * Android SDK does (the iOS SDK closes the ad). `isAutoCloseOnCompletionEnabled` picks iOS's two choices: close the
 * ad, or offer Watch Again.
 */
internal enum class VideoEnd {
    CLOSE, WATCH_AGAIN, CLOSE_BUTTON;

    val autoCloses: Boolean get() = this == CLOSE

    companion object {
        /** The same on both platforms: the close button, as Android. */
        val DEFAULT: VideoEnd = CLOSE_BUTTON

        /** `isAutoCloseOnCompletionEnabled` set by the app or the server: iOS's two choices. */
        fun of(autoClose: Boolean): VideoEnd = if (autoClose) CLOSE else WATCH_AGAIN

        /** iOS shows the countdown on rewarded ads; Android doesn't show one. */
        fun defaultProgressIndicator(rewarded: Boolean): Boolean = rewarded && platformIsIos
    }
}

/**
 * One interstitial or rewarded ad on screen: an HTML creative, or a video and then its end card. Decides when the
 * close button shows (skip delay, reward rules), when the user is rewarded and when the ad closes itself, like
 * Android `InterstitialVideo` / `AdInterstitialDialog` and iOS `PBMInterstitialDisplayProperties`.
 */
internal class FullScreenSession(
    private val loaded: LoadedAd,
    /** The video's player, made and loaded with the ad. */
    private val player: VideoPlayer?,
    private val rewarded: Boolean,
    private val options: VideoOptions,
    private val events: FullScreenEvents,
    private val pollMillis: Long = 200,
    /** The ad unit's ad events, for the creative's impression, viewability and video progress. */
    private val adEvents: AdEventEmitter? = null,
) : FullScreenHost {
    private val rules: RewardedRules get() = loaded.rules
    private var screen: FullScreen? = null
    private var video: VideoSession? = null
    private var display: DisplaySession? = null
    private var showingEndCard = false
    private var closeMode: CloseMode? = null
    private var buttonLayout: ButtonLayout? = null
    private var countdown = 0
    private var closeSkips = false
    private var replayed = false
    private var progressShown = false
    private var rewardGiven = false
    private var timer: Job? = null
    private var overlayTimer: Job? = null
    private var overlay: Any? = null
    var isFinished = false
        private set

    override fun onScreenReady(screen: FullScreen) {
        if (isFinished) return screen.dismiss()
        this.screen = screen
        when (loaded) {
            is LoadedAd.Html -> showHtml(loaded.ad, endCard = null)
            is LoadedAd.Video -> showVideo(loaded.ad)
            // The ad unit shows a plugin's ad through the plugin.
            is LoadedAd.Plugin -> fail("A plugin renderer's ad can't be shown by the SDK.")
        }
    }

    // region HTML creative and end card

    private fun showHtml(ad: RenderableAd, endCard: EndCard?, measurement: MeasurementSession? = null) {
        val screen = screen ?: return
        display?.destroy()
        val session = DisplaySession(ad, MraidPlacement.INTERSTITIAL, object : DisplayCallbacks {
            override fun onLoaded() {
                if (endCard == null) events.onDisplayed()
            }

            override fun onClicked() {
                endCard?.clickTracking?.forEach { fireAndForget(expandVastMacros(it)) }
                // As iOS: the end card's click is the ad's user interaction.
                measurement?.mediaEvent(MediaEvent.CLICK)
                events.onClicked()
            }

            override fun onClosed() = finish()

            override fun onFailed(message: String) {
                if (endCard != null) finish() else fail(message)
            }
        }, continuedMeasurement = measurement, adEvents = adEvents.takeIf { endCard == null })
        display = session
        screen.friendlyObstructions().forEach(session::addFriendlyObstruction)
        screen.showCreative(session)
        session.surfaceView?.let { scheduleOverlay(endCard = endCard != null, anchorView = it) }
        if (rewarded && !rewardGiven) rewardOnScreenTime(session, endCard != null) else setClose(CloseMode.VISIBLE)
    }

    /**
     * Rewarded HTML creative or end card: the reward comes after `time` seconds on screen (120 by default), or when
     * the creative navigates to the `event` URL; the close button `postrewardtime` seconds later. On Android an end
     * card can be closed at once, without the reward, as in the native SDK.
     */
    private fun rewardOnScreenTime(session: DisplaySession, endCard: Boolean) {
        val event = if (endCard) rules.endCardEvent else rules.bannerEvent
        val rewardSeconds = when {
            event != null -> RewardedRules.DEFAULT_BANNER_TIME
            endCard -> rules.endCardTime
            else -> rules.bannerTime
        }
        setClose(if (endCard && !platformIsIos) CloseMode.VISIBLE else CloseMode.HIDDEN)
        var byEvent = false
        event?.let { session.registerActionUrl(it) { byEvent = true; reward() } }
        timer?.cancel()
        timer = PrebidMobile.scope.launch(PrebidMobile.callbackDispatcher) {
            var onScreen = 0L
            while (!rewardGiven) {
                delay(pollMillis)
                if (isOnScreen(session)) onScreen += pollMillis
                if (onScreen >= rewardSeconds * 1000L) reward()
            }
            // As on Android: the fallback reward of an event-rewarded creative closes without the post-reward wait.
            val post = if (event != null && !byEvent) 0 else rules.postRewardTime
            var afterReward = 0L
            while (afterReward < post * 1000L) {
                delay(pollMillis)
                if (isOnScreen(session)) afterReward += pollMillis
            }
            if (rules.autoClose) finish() else setClose(CloseMode.VISIBLE)
        }
    }

    private fun isOnScreen(session: DisplaySession): Boolean {
        val view = session.surfaceView ?: return false
        return (PrebidMobile.services?.views?.exposure(view) ?: 1.0) > 0.0
    }

    private fun showEndCard(card: EndCard) {
        showingEndCard = true
        val measurement = video?.takeMeasurement()
        video?.destroy()
        screen?.setSoundButton(false, false)
        showHtml(RenderableAd(CreativeHtml.wrap(card.html), card.width, card.height, card.viewUrls, loaded.skadn), card, measurement)
    }

    // endregion
    // region video

    private fun showVideo(ad: VideoAd) {
        val screen = screen ?: return
        val player = player ?: return fail("The video player is missing.")
        screen.showVideo(player)
        val session = VideoSession(ad, player, object : VideoCallbacks {
            override fun onStarted() {}
            override fun onProgress(positionMillis: Long, durationMillis: Long) = onVideoProgress(ad, positionMillis, durationMillis)
            override fun onCompleted() = onVideoCompleted(ad)
            override fun onClicked() = events.onClicked()
            override fun onFailed(message: String) = fail(message)
        }, muted = options.muted, skadn = loaded.skadn, fullScreen = true, adEvents = adEvents)
        video = session
        screen.friendlyObstructions().forEach(session::addFriendlyObstruction)
        // A video with an end card shows the overlay on the end card.
        if (ad.endCard == null) scheduleOverlay(endCard = false, anchorView = player.view)
        screen.setSoundButton(options.soundButtonVisible, session.isMuted)
        progressShown = options.showsProgressIndicator(rewarded)
        setClose(CloseMode.HIDDEN)
        session.start()
        events.onDisplayed()
    }

    /** Skip delay: the VAST `skipoffset`, else the ad unit's, at most 30 s; a shorter video can be closed at its end. */
    private fun skipDelayMillis(ad: VideoAd, duration: Long): Long {
        val delay = ad.skipOffset?.let { resolveVastOffset(it, duration) } ?: (options.skipDelaySeconds * 1000L)
        if (duration <= delay) return duration
        return delay.coerceIn(0, min(duration, MAX_SKIP_DELAY_MILLIS))
    }

    /**
     * What the countdown ring counts down to, as iOS: the reward plus `postrewardtime` for a rewarded video (at most
     * the video), else the whole video.
     */
    private fun progressTotalMillis(duration: Long): Long =
        if (rewarded) min(duration, rules.videoRewardMillis(duration) + rules.postRewardTime * 1000L) else duration

    private fun onVideoProgress(ad: VideoAd, position: Long, duration: Long) {
        if (duration <= 0 || isFinished) return
        if (progressShown) {
            val total = progressTotalMillis(duration)
            val remaining = total - position
            // Hidden, not removed, once it runs out: the media often lasts a little longer.
            screen?.setProgress(remaining.takeIf { it > 0 }, total)
        }
        // Watch Again: the ad could already be closed, and still can.
        if (replayed) return
        if (!rewarded) {
            val delay = skipDelayMillis(ad, duration)
            if (position >= delay) {
                setClose(CloseMode.VISIBLE)
            } else {
                setClose(CloseMode.COUNTDOWN, ((delay - position + 999) / 1000).toInt())
            }
            return
        }
        // A rewarded video with an end card rewards on the end card. As in the native SDKs, iOS plays the video to its
        // end; Android can skip to the end card after the skip delay, or earlier by the reward rules.
        if (ad.endCard != null) {
            if (platformIsIos) return
            val delay = skipDelayMillis(ad, duration)
            if (position >= min(delay, rules.videoRewardMillis(delay) + rules.postRewardTime * 1000L)) setClose(CloseMode.VISIBLE)
            return
        }
        val rewardAt = rules.videoRewardMillis(duration)
        if (position >= rewardAt) reward()
        val closeAt = rewardAt + rules.postRewardTime * 1000L
        if (rules.autoClose && closeAt <= duration && position >= closeAt) {
            video?.closeLinear()
            return finish()
        }
        if (position >= min(duration, closeAt)) setClose(CloseMode.VISIBLE)
    }

    private fun onVideoCompleted(ad: VideoAd) {
        if (isFinished) return
        if (progressShown) screen?.setProgress(null, 0)
        val card = ad.endCard
        if (card != null) return showEndCard(card)
        if (!rewarded) {
            when (options.videoEnd) {
                VideoEnd.CLOSE -> {
                    // As iOS: closing the video reports closeLinear, also when it closes itself.
                    video?.closeLinear()
                    return finish()
                }
                VideoEnd.WATCH_AGAIN -> screen?.setWatchAgain(true)
                VideoEnd.CLOSE_BUTTON -> Unit
            }
        }
        if (rewarded) {
            reward()
            val duration = video?.durationMillis ?: 0
            if (rules.autoClose && rules.videoRewardMillis(duration) + rules.postRewardTime * 1000L <= duration) return finish()
        }
        setClose(CloseMode.VISIBLE)
    }

    // endregion
    // region screen events

    override fun onCloseTapped() {
        if (isFinished || closeMode != CloseMode.VISIBLE && closeMode != CloseMode.TRANSPARENT) return
        val video = video
        if (video != null && !video.isDestroyed) {
            val card = (loaded as? LoadedAd.Video)?.ad?.endCard
            if (!video.isCompleted) {
                video.skip()
                if (card != null) return showEndCard(card)
            }
            video.closeLinear()
            return finish()
        }
        // MRAID closes the creative, then reports onClosed.
        display?.onCloseTapped() ?: finish()
    }

    override fun onBackPressed() = onCloseTapped()

    override fun onSoundTapped() {
        val video = video?.takeIf { !it.isDestroyed } ?: return
        video.toggleMute()
        screen?.setSoundButton(options.soundButtonVisible, video.isMuted)
    }

    override fun onVideoTapped() {
        video?.takeIf { !it.isDestroyed }?.onTapped()
    }

    override fun onWatchAgainTapped() {
        val video = video?.takeIf { !it.isDestroyed && it.isCompleted } ?: return
        if (isFinished) return
        replayed = true
        screen?.setWatchAgain(false)
        video.replay()
    }

    override fun onScreenGone() {
        if (isFinished) return
        isFinished = true
        cleanUp()
        events.onClosed()
    }

    // endregion

    private fun setClose(mode: CloseMode, seconds: Int = 0, force: Boolean = false) {
        val skips = !showingEndCard && video?.isCompleted == false && (loaded as? LoadedAd.Video)?.ad?.endCard != null
        if (!force && mode == closeMode && seconds == countdown && skips == closeSkips) return
        closeMode = mode
        countdown = seconds
        closeSkips = skips
        // As the native SDKs in MRAID 3: the SDK's close button shows even when the creative asks for a custom close.
        val shown = mode
        val layout = if (skips) options.skipButton else options.closeButton
        if (layout != buttonLayout) {
            buttonLayout = layout
            screen?.setButtonLayout(layout)
        }
        screen?.setCloseButton(shown, seconds, skips)
    }

    /**
     * iOS `SKOverlayManager`: the App Store overlay of the advertised app, `skoverlay.delay` seconds after the
     * creative appears (`endcarddelay` for an end card), until the ad closes.
     */
    private fun scheduleOverlay(endCard: Boolean, anchorView: Any) {
        val skadn = loaded.skadn ?: return
        val info = skadn.overlay ?: return
        val itunesItem = skadn.itunesItem ?: return
        val seconds = (if (endCard) info.endCardDelaySeconds else info.delaySeconds) ?: return
        val storeKit = PrebidMobile.services?.storeKit ?: return
        overlayTimer?.cancel()
        overlayTimer = PrebidMobile.scope.launch(PrebidMobile.callbackDispatcher) {
            delay(seconds.coerceAtLeast(0) * 1000L)
            if (!isFinished && overlay == null) overlay = storeKit.presentOverlay(itunesItem, info, anchorView)
        }
    }

    private fun reward() {
        if (!rewarded || rewardGiven) return
        rewardGiven = true
        events.onReward(rules.reward)
    }

    private fun finish() {
        if (isFinished) return
        isFinished = true
        cleanUp()
        screen?.dismiss()
        events.onClosed()
    }

    private fun fail(message: String) {
        if (isFinished) return
        isFinished = true
        cleanUp()
        screen?.dismiss()
        events.onFailed(PrebidAdError(ResultCode.INVALID_AD_OBJECT, message))
    }

    private fun cleanUp() {
        timer?.cancel()
        overlayTimer?.cancel()
        overlay?.let { handle -> PrebidMobile.services?.storeKit?.dismissOverlay(handle) }
        overlay = null
        video?.destroy()
        player?.release()
        display?.destroy()
    }

    /** The ad unit was destroyed: removes the screen without events. */
    fun destroy() {
        if (isFinished) return
        isFinished = true
        cleanUp()
        screen?.dismiss()
    }

    companion object {
        const val MAX_SKIP_DELAY_MILLIS = 30_000L
    }
}
