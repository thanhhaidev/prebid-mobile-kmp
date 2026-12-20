@file:OptIn(ExperimentalForeignApi::class)

package org.prebid.mobile.internal.video

import kotlinx.cinterop.ExperimentalForeignApi
import org.prebid.mobile.internal.rendering.setAccessibilityId
import platform.AVFoundation.AVLayerVideoGravityResizeAspect
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemDidPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemFailedToPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemStatusFailed
import platform.AVFoundation.AVPlayerItemStatusReadyToPlay
import platform.AVFoundation.AVPlayerLayer
import platform.AVFoundation.currentItem
import platform.AVFoundation.currentTime
import platform.AVFoundation.duration
import platform.AVFoundation.muted
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.rate
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVFoundation.seekToTime
import platform.CoreGraphics.CGRectMake
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMake
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.UIKit.UIColor
import platform.UIKit.UIView
import platform.darwin.NSObjectProtocol

/** [VideoPlayer] on `AVPlayer`; the video is fitted in [view], centered on black. */
internal class IosVideoPlayer(url: String) : VideoPlayer {
    private val item: AVPlayerItem? = NSURL.URLWithString(url)?.let { AVPlayerItem(uRL = it) }
    private val player = AVPlayer(playerItem = item)
    private val playerView = PlayerView(player)
    private var ended = false
    private var failed = item == null
    private var released = false
    private val observers = mutableListOf<NSObjectProtocol>()

    init {
        val center = NSNotificationCenter.defaultCenter
        observers += center.addObserverForName(AVPlayerItemDidPlayToEndTimeNotification, item, NSOperationQueue.mainQueue) { _ -> ended = true }
        observers += center.addObserverForName(AVPlayerItemFailedToPlayToEndTimeNotification, item, NSOperationQueue.mainQueue) { _ -> failed = true }
    }

    override val view: Any get() = playerView

    override val state: PlayerState
        get() = when {
            failed || item?.status == AVPlayerItemStatusFailed -> PlayerState.FAILED
            ended -> PlayerState.ENDED
            item?.status == AVPlayerItemStatusReadyToPlay -> PlayerState.READY
            else -> PlayerState.LOADING
        }

    override val positionMillis: Long get() = seconds(CMTimeGetSeconds(player.currentTime()))

    override val durationMillis: Long get() = item?.let { seconds(CMTimeGetSeconds(it.duration)) } ?: 0

    private fun seconds(value: Double): Long = if (value.isNaN() || value.isInfinite() || value < 0) 0 else (value * 1000).toLong()

    override val isPlaying: Boolean get() = !released && player.rate != 0f

    override fun play() {
        if (!released && state == PlayerState.READY) player.play()
    }

    override fun pause() {
        if (!released) player.pause()
    }

    override fun setMuted(muted: Boolean) {
        player.muted = muted
    }

    override fun restart() {
        if (released) return
        player.seekToTime(CMTimeMake(value = 0, timescale = 1))
        ended = false
    }

    override fun release() {
        if (released) return
        released = true
        player.pause()
        observers.forEach { NSNotificationCenter.defaultCenter.removeObserver(it) }
        observers.clear()
        player.replaceCurrentItemWithPlayerItem(null)
    }
}

/** A view whose `AVPlayerLayer` follows its bounds. */
private class PlayerView(player: AVPlayer) : UIView(CGRectMake(0.0, 0.0, 0.0, 0.0)) {
    private val playerLayer = AVPlayerLayer.playerLayerWithPlayer(player).apply { videoGravity = AVLayerVideoGravityResizeAspect }

    init {
        setAccessibilityId("PBMVideoView") // The native SDK's, for UI tests.
        backgroundColor = UIColor.blackColor
        layer.addSublayer(playerLayer)
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        playerLayer.frame = bounds
    }
}
