package org.prebid.mobile.internal.rendering

import org.prebid.mobile.internal.measurement.FriendlyObstruction
import org.prebid.mobile.internal.measurement.ObstructionPurpose

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.content.res.Configuration
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import org.prebid.mobile.internal.video.VideoPlayer
import kotlin.math.roundToInt

/**
 * The full-screen screen of [InterstitialRenderingAdUnit][org.prebid.mobile.InterstitialRenderingAdUnit] and
 * [RewardedAdUnit][org.prebid.mobile.RewardedAdUnit]: one HTML creative or video at a time, with the SDK's close
 * and sound buttons inside the system bars and display cutout.
 */
internal class PrebidInterstitialActivity : Activity(), FullScreen {
    private var host: FullScreenHost? = null
    private lateinit var root: FrameLayout
    private lateinit var closeButton: IconButton
    private lateinit var soundButton: IconButton
    private lateinit var progressRing: ProgressRingView
    private lateinit var watchAgainButton: TextView
    private var content: View? = null
    private var dismissedBySdk = false
    private var buttonLayout = ButtonLayout()
    private var lastInsets: WindowInsets? = null
    private val density get() = resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(EXTRA_ID, -1)
        val host = hosts.remove(id)
        if (host == null) {
            // Recreated after the process died, or the ad is gone: nothing to show.
            dismissedBySdk = true
            finish()
            return
        }
        this.host = host
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        closeButton = iconButton { this.host?.onCloseTapped() }
            .apply { setId(org.prebid.mobile.kmp.R.id.iv_close_interstitial) } // The native SDK's id, for UI tests.
        soundButton = iconButton { this.host?.onSoundTapped() }.apply { visibility = View.GONE }
        closeButton.visibility = View.GONE
        root.addView(closeButton, FrameLayout.LayoutParams(0, 0))
        root.addView(soundButton, FrameLayout.LayoutParams(0, 0))
        progressRing = ProgressRingView(this).apply { visibility = View.GONE }
        root.addView(progressRing, FrameLayout.LayoutParams(0, 0))
        watchAgainButton = TextView(this).apply {
            text = "Watch Again"
            setTextColor(Color.WHITE)
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding(20.px(), 10.px(), 20.px(), 10.px())
            background = GradientDrawable().apply {
                cornerRadius = 8f * density
                setColor(Color.argb(150, 0, 0, 0))
            }
            visibility = View.GONE
            setOnClickListener { this@PrebidInterstitialActivity.host?.onWatchAgainTapped() }
        }
        root.addView(
            watchAgainButton,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER),
        )
        root.setOnApplyWindowInsetsListener { _, insets -> lastInsets = insets; placeButtons(); insets }
        root.onSizeDp(density) { _, _ -> placeButtons() }
        setContentView(root)
        // Android 13+: Back goes through the dispatcher (always with predictive back, target SDK 36), not
        // onBackPressed(). Without this the system would finish the activity: a rewarded ad skipped by Back.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback!!)
        }
        host.onScreenReady(this)
    }

    /** The buttons where [ScreenLayout.fullScreenButtons] puts them, clear of the system bars and a camera cutout. */
    private fun placeButtons() {
        if (root.width == 0 || root.height == 0) return
        val frames = ScreenLayout.fullScreenButtons(
            root.width / density.toDouble(), root.height / density.toDouble(), lastInsets.safeInsets(density), buttonLayout,
        )
        closeButton.place(frames.close, density)
        soundButton.place(frames.sound, density)
        progressRing.place(frames.progressRing, density)
    }

    private fun iconButton(onTap: () -> Unit) = IconButton(this).apply { setOnClickListener { onTap() } }

    private fun Int.px() = (this * density).roundToInt()

    /** The creative's place on the screen, again after a rotation; null while a video shows. */
    private var creativeParams: (() -> ViewGroup.LayoutParams)? = null

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        creativeParams?.let { params -> content?.layoutParams = params() }
    }

    private fun replaceContent(view: View, params: ViewGroup.LayoutParams) {
        creativeParams = null
        content?.let { root.removeView(it) }
        (view.parent as? ViewGroup)?.removeView(view)
        content = view
        // Below the buttons.
        root.addView(view, 0, params)
    }

    // region FullScreen

    override fun showCreative(session: DisplaySession) {
        // The creative at its own size in the middle of the screen, scaled down if it doesn't fit.
        val params = {
            val metrics = resources.displayMetrics
            val screen = MraidRect(0, 0, (metrics.widthPixels / metrics.density).toInt(), (metrics.heightPixels / metrics.density).toInt())
            val frame = fullScreenFrame(session.ad.width, session.ad.height, screen)
            if (frame == screen) {
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            } else {
                FrameLayout.LayoutParams(frame.width.px(), frame.height.px(), Gravity.CENTER)
            }
        }
        val surface = AndroidCreativeSurface(this, session, root, params)
        replaceContent(surface.webView, params())
        creativeParams = params
        session.start(surface)
    }

    override fun showVideo(player: VideoPlayer) {
        val view = player.view as View
        view.setOnClickListener { host?.onVideoTapped() }
        replaceContent(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    override fun setCloseButton(mode: CloseMode, countdownSeconds: Int, skips: Boolean) {
        val face = CloseButtonFace.of(mode, skips)
        closeButton.visibility = if (face.icon == null) View.GONE else View.VISIBLE
        // Without an image, still tappable: MRAID 2.0 keeps a close region even when the creative draws its own. Not
        // with alpha 0, which would hide it from accessibility services.
        closeButton.icon = face.icon.takeIf { mode != CloseMode.TRANSPARENT }
        closeButton.contentDescription = face.description
        // The native SDK has a view for each, with these ids.
        closeButton.id = if (skips) org.prebid.mobile.kmp.R.id.iv_skip else org.prebid.mobile.kmp.R.id.iv_close_interstitial
    }

    override fun setButtonLayout(layout: ButtonLayout) {
        buttonLayout = layout
        placeButtons()
        if (lastInsets == null) root.requestApplyInsets()
    }

    override fun setSoundButton(visible: Boolean, muted: Boolean) {
        soundButton.visibility = if (visible) View.VISIBLE else View.GONE
        val face = SoundButtonFace.of(muted)
        soundButton.icon = face.icon
        soundButton.contentDescription = face.description
    }

    override fun setProgress(remainingMillis: Long?, totalMillis: Long) {
        if (remainingMillis == null || totalMillis <= 0) {
            progressRing.visibility = View.GONE
            return
        }
        progressRing.update(remainingMillis, totalMillis)
        progressRing.visibility = View.VISIBLE
    }

    override fun setWatchAgain(visible: Boolean) {
        watchAgainButton.visibility = if (visible) View.VISIBLE else View.GONE
        if (visible) watchAgainButton.bringToFront()
    }

    override fun friendlyObstructions(): List<FriendlyObstruction> = listOf(
        FriendlyObstruction(closeButton, ObstructionPurpose.CLOSE_AD, "Close button"),
        FriendlyObstruction(soundButton, ObstructionPurpose.MEDIA_CONTROLS, "Mute button"),
        FriendlyObstruction(progressRing, ObstructionPurpose.MEDIA_CONTROLS, "Progress bar"),
        FriendlyObstruction(watchAgainButton, ObstructionPurpose.MEDIA_CONTROLS, "Watch Again button"),
    )

    override fun dismiss() {
        dismissedBySdk = true
        finish()
    }

    // endregion

    private val backCallback: OnBackInvokedCallback? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) OnBackInvokedCallback { host?.onBackPressed() } else null

    @Deprecated("Back closes the ad when the close button would.")
    override fun onBackPressed() {
        host?.onBackPressed()
    }

    override fun onDestroy() {
        super.onDestroy()
        // Closed by the system, not by the SDK: the ad ends with the activity.
        if (!dismissedBySdk) host?.onScreenGone()
        host = null
    }

    companion object {
        private const val EXTRA_ID = "org.prebid.mobile.interstitial"
        private var nextId = 0
        private val hosts = HashMap<Int, FullScreenHost>()

        fun intent(context: Context, host: FullScreenHost): Intent {
            val id = nextId++
            hosts[id] = host
            return Intent(context, PrebidInterstitialActivity::class.java).putExtra(EXTRA_ID, id)
        }
    }
}

/** The video countdown: a dark disc with a white ring that empties as the time runs out, and the seconds left. */
private class ProgressRingView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(191, 51, 51, 51) }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 16f * resources.displayMetrics.scaledDensity
    }
    private val arc = RectF()
    private var fraction = 1f
    private var seconds = 0

    fun update(remainingMillis: Long, totalMillis: Long) {
        val countdown = CountdownRing.of(remainingMillis, totalMillis)
        fraction = countdown.fraction.toFloat()
        seconds = countdown.seconds
        contentDescription = countdown.description
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawCircle(w / 2, h / 2, minOf(w, h) / 2, disc)
        val inset = 3f * density
        arc.set(inset, inset, w - inset, h - inset)
        // From the top, clockwise.
        canvas.drawArc(arc, -90f, 360f * fraction, false, ring)
        val baseline = h / 2 - (text.descent() + text.ascent()) / 2
        canvas.drawText(seconds.toString(), w / 2, baseline, text)
    }
}
