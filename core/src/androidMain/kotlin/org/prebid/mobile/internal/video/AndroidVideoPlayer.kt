package org.prebid.mobile.internal.video

import android.content.Context
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import android.widget.FrameLayout
import org.prebid.mobile.internal.PrebidLog

/**
 * [VideoPlayer] on `MediaPlayer` and a `TextureView`: no ExoPlayer dependency for the publisher's app. The video
 * is fitted in [view], centered on black.
 */
internal class AndroidVideoPlayer(context: Context, url: String) : VideoPlayer {
    private val media = MediaPlayer()
    private val texture = TextureView(context)
    private val frame = AspectFitFrame(context, texture).apply {
        id = org.prebid.mobile.kmp.R.id.exo_content_frame // The native SDK's id, for UI tests.
    }
    private var surface: Surface? = null
    private var released = false
    private var volume = 1f

    override val view: Any get() = frame

    override var state: PlayerState = PlayerState.LOADING
        private set

    init {
        media.setOnPreparedListener { if (!released) state = PlayerState.READY }
        media.setOnCompletionListener { if (!released) state = PlayerState.ENDED }
        media.setOnErrorListener { _, what, extra ->
            PrebidLog.warn("Video", "MediaPlayer error $what / $extra")
            state = PlayerState.FAILED
            true
        }
        media.setOnVideoSizeChangedListener { _, width, height -> frame.setVideoSize(width, height) }
        texture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                if (released) return
                surface = Surface(texture).also { media.setSurface(it) }
            }

            override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {}

            override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                if (!released) media.setSurface(null)
                surface?.release()
                surface = null
                return true
            }

            override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {}
        }
        try {
            media.setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build(),
            )
            media.setDataSource(url)
            media.prepareAsync()
        } catch (e: Exception) {
            PrebidLog.warn("Video", "Can't open $url: ${e.message}")
            state = PlayerState.FAILED
        }
    }

    private val prepared: Boolean get() = !released && (state == PlayerState.READY || state == PlayerState.ENDED)

    override val positionMillis: Long get() = if (prepared) media.currentPosition.toLong() else 0

    override val durationMillis: Long get() = if (prepared) media.duration.toLong().coerceAtLeast(0) else 0

    override val isPlaying: Boolean get() = prepared && media.isPlaying

    override fun play() {
        if (!released && state == PlayerState.READY && !media.isPlaying) media.start()
    }

    override fun pause() {
        if (isPlaying) media.pause()
    }

    override fun setMuted(muted: Boolean) {
        volume = if (muted) 0f else 1f
        if (!released && state != PlayerState.FAILED) media.setVolume(volume, volume)
    }

    override fun restart() {
        if (released || state == PlayerState.FAILED || state == PlayerState.LOADING) return
        media.seekTo(0)
        state = PlayerState.READY
    }

    override fun release() {
        if (released) return
        released = true
        media.release()
        surface?.release()
        surface = null
    }
}

/** Lays its one child out at the video's aspect ratio, as large as fits, centered. */
private class AspectFitFrame(context: Context, private val child: TextureView) : FrameLayout(context) {
    private var videoWidth = 0
    private var videoHeight = 0

    init {
        setBackgroundColor(Color.BLACK)
        addView(child)
    }

    fun setVideoSize(width: Int, height: Int) {
        if (width == videoWidth && height == videoHeight) return
        videoWidth = width
        videoHeight = height
        requestLayout()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val w = right - left
        val h = bottom - top
        if (videoWidth <= 0 || videoHeight <= 0 || w <= 0 || h <= 0) {
            child.layout(0, 0, w, h)
            return
        }
        val scale = minOf(w.toFloat() / videoWidth, h.toFloat() / videoHeight)
        val cw = (videoWidth * scale).toInt()
        val ch = (videoHeight * scale).toInt()
        val x = (w - cw) / 2
        val y = (h - ch) / 2
        child.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY))
        child.layout(x, y, x + cw, y + ch)
    }
}
