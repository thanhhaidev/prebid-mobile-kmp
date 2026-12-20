package org.prebid.mobile.internal.video

import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.time.TimeSource
import org.prebid.mobile.events.AdEventType
import org.prebid.mobile.internal.AdEventEmitter
import org.prebid.mobile.internal.ViewabilityMeter
import org.prebid.mobile.PrebidMobile
import org.prebid.mobile.ResultCode
import org.prebid.mobile.internal.PrebidException
import org.prebid.mobile.internal.PrebidLog
import org.prebid.mobile.internal.fireAndForget
import org.prebid.mobile.internal.isWebUrl
import org.prebid.mobile.internal.measurement.FriendlyObstruction
import org.prebid.mobile.internal.measurement.MediaEvent
import org.prebid.mobile.internal.measurement.MeasurementSession
import org.prebid.mobile.internal.skadn.Skadn
import org.prebid.mobile.internal.skadn.SkadnInfo

internal enum class PlayerState { LOADING, READY, ENDED, FAILED }

/**
 * The platform's video player (`MediaPlayer` on a `TextureView`, `AVPlayer` on an `AVPlayerLayer`), playing one
 * media file. It starts loading when made and only plays when told to. Main thread only.
 */
internal interface VideoPlayer {
    /** The view showing the video, for the screen to lay out and for on-screen checks. */
    val view: Any
    val state: PlayerState
    val positionMillis: Long

    /** 0 while unknown. */
    val durationMillis: Long
    val isPlaying: Boolean

    fun play()
    fun pause()
    fun setMuted(muted: Boolean)
    fun release()

    /** Back to the start, ready to play again after the end (Watch Again). Doesn't start playing. */
    fun restart()
}

/** Waits until [player] can play. Fails with the VAST error the native SDKs report: 405, or 402 on timeout. */
internal suspend fun awaitReady(player: VideoPlayer, ad: VideoAd, timeoutMillis: Long = VIDEO_LOAD_TIMEOUT_MILLIS) {
    var waited = 0L
    while (true) {
        when (player.state) {
            PlayerState.READY, PlayerState.ENDED -> return
            PlayerState.FAILED -> {
                reportError(ad.errorUrls, VastErrorCode.MEDIA_DISPLAY_ERROR)
                throw PrebidException(ResultCode.INVALID_AD_OBJECT, "The video ${ad.mediaUrl} can't be played.")
            }
            PlayerState.LOADING -> Unit
        }
        if (waited >= timeoutMillis) {
            reportError(ad.errorUrls, VastErrorCode.MEDIA_TIMEOUT)
            throw PrebidException(ResultCode.TIMEOUT, "The video ${ad.mediaUrl} didn't load in ${timeoutMillis / 1000} s.")
        }
        delay(POLL_MILLIS)
        waited += POLL_MILLIS
    }
}

internal const val VIDEO_LOAD_TIMEOUT_MILLIS = 30_000L
private const val POLL_MILLIS = 100L

internal interface VideoCallbacks {
    /** The first frame played: the impression. */
    fun onStarted()

    /** Called on every check while the video is on screen, with the playback position. */
    fun onProgress(positionMillis: Long, durationMillis: Long)
    fun onCompleted()
    fun onClicked()
    fun onFailed(message: String)

    /** The SDK's click-through browser, opened by a tap, was closed. */
    fun onClickThroughClosed() {}

    /** Paused because it left the screen, after it started. */
    fun onPaused() {}

    /** Playing again after [onPaused]. */
    fun onResumed() {}

    fun onMuteChanged(muted: Boolean) {}
}

/**
 * Plays one [VideoAd] in its [player]: plays while the view is on screen (at least [minExposure] of it) and pauses
 * otherwise, and sends the VAST trackers. Like the other sessions it polls rather than relying on each platform's
 * player callbacks, so the logic is the same on both. Main thread only.
 */
internal class VideoSession(
    val ad: VideoAd,
    val player: VideoPlayer,
    private val callbacks: VideoCallbacks,
    muted: Boolean,
    private val minExposure: Double = 0.0,
    /** The bid's SKAdNetwork data: impression and product page. */
    private val skadn: SkadnInfo? = null,
    /** Played full screen (interstitial), for the OM player state. */
    private val fullScreen: Boolean = false,
    private val pollMillis: Long = POLL_MILLIS,
    /** The ad unit's ad events: impression, viewability and the video's progress. */
    private val adEvents: AdEventEmitter? = null,
) {
    private val clock = TimeSource.Monotonic.markNow()
    private val viewability = ViewabilityMeter(ViewabilityMeter.VIDEO_MILLIS)
    var isMuted: Boolean = muted
        private set
    private var job: Job? = null
    private var started = false
    private var completed = false
    private var stopped = false
    private var pausedByUs = false
    private var browserOpen = false
    private val fired = HashSet<VideoEvent>()
    private val firedProgress = HashSet<ProgressTracker>()
    private var measurement: MeasurementSession? = null
    private val obstructions = ArrayList<FriendlyObstruction>()
    var isDestroyed = false
        private set

    val isCompleted: Boolean get() = completed

    /** The player's duration once known, else the VAST `<Duration>`. */
    val durationMillis: Long get() = player.durationMillis.takeIf { it > 0 } ?: ad.durationMillis ?: 0

    /** A view of the SDK over the video (close and sound buttons), for the OM session. */
    fun addFriendlyObstruction(obstruction: FriendlyObstruction) {
        obstructions += obstruction
        measurement?.addFriendlyObstruction(obstruction)
    }

    fun start() {
        if (job != null || isDestroyed) return
        startMeasurement()
        player.setMuted(isMuted)
        job = PrebidMobile.scope.launch(PrebidMobile.callbackDispatcher) {
            while (isActive && !isDestroyed) {
                tick()
                if (completed || isDestroyed) break
                delay(pollMillis)
            }
        }
    }

    /** Like Android: a session on the player's view with the VAST verification scripts, loaded once playable. */
    private fun startMeasurement() {
        val session = PrebidMobile.services?.measurement?.createVideoSession(player.view, ad.verifications) ?: return
        obstructions.forEach(session::addFriendlyObstruction)
        session.start()
        session.videoLoaded(autoPlay = true)
        // As iOS: the player is full screen from the start.
        if (fullScreen) session.playerStateChanged(fullScreen = true)
        measurement = session
    }

    private val volume: Float get() = if (isMuted) 0f else 1f

    private fun tick() {
        when (player.state) {
            PlayerState.LOADING -> return
            PlayerState.FAILED -> return fail("The video stopped playing.")
            PlayerState.ENDED -> return complete()
            PlayerState.READY -> Unit
        }
        val views = PrebidMobile.services?.views
        val fraction = views?.exposure(player.view)
        val onScreen = fraction?.let { if (minExposure > 0) it >= minExposure else it > 0 } ?: true
        val shouldPlay = onScreen && !stopped && !browserOpen
        if (shouldPlay && !player.isPlaying) {
            player.play()
            if (pausedByUs) {
                pausedByUs = false
                track(VideoEvent.RESUME, once = false)
                callbacks.onResumed()
            }
        } else if (!shouldPlay && player.isPlaying) {
            player.pause()
            if (started) {
                pausedByUs = true
                track(VideoEvent.PAUSE, once = false)
                callbacks.onPaused()
            }
        }
        val position = player.positionMillis
        if (!started && player.isPlaying) {
            started = true
            track(VideoEvent.CREATIVE_VIEW)
            track(VideoEvent.START)
            ad.impressions.forEach { fireAndForget(expandVastMacros(it)) }
            // As iOS: the media start, then the impression.
            measurement?.let { m ->
                durationMillis.takeIf { it > 0 }?.let { m.videoStarted(it / 1000.0, volume) }
                m.impression()
            }
            Skadn.trackImpression(skadn)
            adEvents?.emit(AdEventType.IMPRESSION, exposure = fraction)
            callbacks.onStarted()
        }
        // MRC video viewability: half of the player on screen during 2 s of play.
        if (started && viewability.update(if (player.isPlaying) fraction ?: 1.0 else 0.0, clock.elapsedNow().inWholeMilliseconds)) {
            adEvents?.emit(AdEventType.VIEWABLE_IMPRESSION, exposure = fraction)
        }
        if (started && onScreen) {
            trackProgress(position)
            callbacks.onProgress(position, durationMillis)
        }
    }

    private fun trackProgress(position: Long) {
        val duration = durationMillis
        if (duration > 0) {
            if (position >= duration / 4) track(VideoEvent.FIRST_QUARTILE)
            if (position >= duration / 2) track(VideoEvent.MIDPOINT)
            if (position >= duration * 3 / 4) track(VideoEvent.THIRD_QUARTILE)
        }
        for (tracker in ad.progress) {
            if (tracker in firedProgress) continue
            val offset = resolveVastOffset(tracker.offset, duration.takeIf { it > 0 }) ?: continue
            if (position >= offset) {
                firedProgress += tracker
                fireAndForget(expandVastMacros(tracker.url))
            }
        }
    }

    private fun complete() {
        if (completed) return
        completed = true
        if (started) {
            // A short video can end between two checks: send what it passed through.
            trackProgress(Long.MAX_VALUE)
            track(VideoEvent.COMPLETE)
            callbacks.onProgress(durationMillis, durationMillis)
        }
        callbacks.onCompleted()
    }

    private fun fail(message: String) {
        if (completed) return
        completed = true
        PrebidLog.warn("Video", message)
        reportError(ad.errorUrls, VastErrorCode.MEDIA_DISPLAY_ERROR)
        callbacks.onFailed(message)
    }

    private fun track(event: VideoEvent, once: Boolean = true) {
        if (once && !fired.add(event)) return
        ad.tracking[event].orEmpty().forEach { fireAndForget(expandVastMacros(it)) }
        // VIDEO_CLOSE is a close before the end; the VAST tracker also goes out when a finished video closes.
        event.adEventType?.takeUnless { it == AdEventType.VIDEO_CLOSE && completed }?.let { adEvents?.emit(it) }
        val m = measurement ?: return
        when (event) {
            VideoEvent.FIRST_QUARTILE -> m.mediaEvent(MediaEvent.FIRST_QUARTILE)
            VideoEvent.MIDPOINT -> m.mediaEvent(MediaEvent.MIDPOINT)
            VideoEvent.THIRD_QUARTILE -> m.mediaEvent(MediaEvent.THIRD_QUARTILE)
            VideoEvent.COMPLETE -> m.mediaEvent(MediaEvent.COMPLETE)
            VideoEvent.PAUSE -> m.mediaEvent(MediaEvent.PAUSE)
            VideoEvent.RESUME -> m.mediaEvent(MediaEvent.RESUME)
            VideoEvent.SKIP -> m.mediaEvent(MediaEvent.SKIPPED)
            VideoEvent.MUTE, VideoEvent.UNMUTE -> m.volumeChanged(volume)
            VideoEvent.CREATIVE_VIEW, VideoEvent.START, VideoEvent.CLOSE_LINEAR -> Unit
        }
    }

    // region user actions

    fun toggleMute() = setMuted(!isMuted)

    fun setMuted(muted: Boolean) {
        if (muted == isMuted) return
        isMuted = muted
        player.setMuted(isMuted)
        if (started) track(if (isMuted) VideoEvent.MUTE else VideoEvent.UNMUTE, once = false)
        callbacks.onMuteChanged(isMuted)
    }

    /** A tap on the video: the VAST click-through, if it has one. */
    fun onTapped() {
        if (isDestroyed) return
        val url = ad.clickThrough
        if (url == null && skadn?.product == null) return
        ad.clickTracking.forEach { fireAndForget(expandVastMacros(it)) }
        measurement?.mediaEvent(MediaEvent.CLICK)
        // A bid with SKAdNetwork click attribution opens the App Store product page instead (iOS).
        if (Skadn.openProductPage(skadn)) return callbacks.onClicked()
        val views = PrebidMobile.services?.views ?: return
        if (url == null) return
        // As iOS: the video waits while the click-through browser is open (the next tick pauses it).
        browserOpen = isWebUrl(url)
        val inApp = browserOpen && views.openInAppBrowser(url) {
            browserOpen = false
            if (!isDestroyed) callbacks.onClickThroughClosed()
        }
        if (!inApp) browserOpen = false
        if (inApp || views.openUrl(url)) callbacks.onClicked()
    }

    /**
     * Watch Again, after the end: plays from the start, sending `creativeView`, `start` and the progress events
     * again as iOS does. The impression and the SKAdNetwork impression are not repeated.
     */
    fun replay() {
        if (isDestroyed || !completed) return
        completed = false
        stopped = false
        fired.removeAll(REPLAYED_EVENTS)
        firedProgress.clear()
        player.restart()
        player.play()
        if (started) {
            track(VideoEvent.CREATIVE_VIEW)
            track(VideoEvent.START)
            durationMillis.takeIf { it > 0 }?.let { measurement?.videoStarted(it / 1000.0, volume) }
            callbacks.onStarted()
        }
        job = null
        job = PrebidMobile.scope.launch(PrebidMobile.callbackDispatcher) {
            while (isActive && !isDestroyed) {
                tick()
                if (completed || isDestroyed) break
                delay(pollMillis)
            }
        }
    }

    /** The user skipped the rest of the video. */
    fun skip() {
        if (completed || isDestroyed) return
        track(VideoEvent.SKIP)
        stop()
    }

    /** The user closed the ad while the video was on screen. */
    fun closeLinear() {
        if (isDestroyed) return
        track(VideoEvent.CLOSE_LINEAR)
        stop()
    }

    private fun stop() {
        stopped = true
        job?.cancel()
        if (player.isPlaying) player.pause()
    }

    // endregion

    /** Hands the OM session over to the end card, as iOS: one session measures the whole ad. */
    fun takeMeasurement(): MeasurementSession? = measurement.also { measurement = null }

    fun destroy() {
        if (isDestroyed) return
        isDestroyed = true
        job?.cancel()
        if (started) {
            viewability.finish(clock.elapsedNow().inWholeMilliseconds)
            adEvents?.emit(AdEventType.VIEW_ENDED, durationMillis = viewability.timeInViewMillis, exposure = viewability.maxExposure)
        }
        measurement?.finish()
        measurement = null
        player.release()
    }
}

/** The ad event of a VAST event, if it has one. */
private val VideoEvent.adEventType: AdEventType?
    get() = when (this) {
        VideoEvent.START -> AdEventType.VIDEO_START
        VideoEvent.FIRST_QUARTILE -> AdEventType.VIDEO_FIRST_QUARTILE
        VideoEvent.MIDPOINT -> AdEventType.VIDEO_MIDPOINT
        VideoEvent.THIRD_QUARTILE -> AdEventType.VIDEO_THIRD_QUARTILE
        VideoEvent.COMPLETE -> AdEventType.VIDEO_COMPLETE
        VideoEvent.MUTE -> AdEventType.VIDEO_MUTE
        VideoEvent.UNMUTE -> AdEventType.VIDEO_UNMUTE
        VideoEvent.PAUSE -> AdEventType.VIDEO_PAUSE
        VideoEvent.RESUME -> AdEventType.VIDEO_RESUME
        VideoEvent.SKIP -> AdEventType.VIDEO_SKIP
        VideoEvent.CLOSE_LINEAR -> AdEventType.VIDEO_CLOSE
        VideoEvent.CREATIVE_VIEW -> null
    }

private val REPLAYED_EVENTS = setOf(
    VideoEvent.CREATIVE_VIEW, VideoEvent.START, VideoEvent.FIRST_QUARTILE, VideoEvent.MIDPOINT,
    VideoEvent.THIRD_QUARTILE, VideoEvent.COMPLETE,
)
