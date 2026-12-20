package org.prebid.mobile

import org.prebid.mobile.internal.measurement.FriendlyObstruction
import org.prebid.mobile.internal.measurement.ObstructionPurpose
import org.prebid.mobile.internal.rendering.ButtonLayout
import org.prebid.mobile.internal.rendering.CloseMode
import org.prebid.mobile.internal.rendering.ClosePosition
import org.prebid.mobile.internal.rendering.CreativeSurface
import org.prebid.mobile.internal.rendering.DisplaySession
import org.prebid.mobile.internal.rendering.FullScreen
import org.prebid.mobile.internal.rendering.FullScreenHost
import org.prebid.mobile.internal.rendering.MraidMetrics
import org.prebid.mobile.internal.rendering.MraidRect
import org.prebid.mobile.internal.rendering.TwoPartPage
import org.prebid.mobile.internal.rendering.TwoPartView
import org.prebid.mobile.internal.video.VideoPlayer
import kotlin.concurrent.Volatile

/** A web view that loads nothing: the test calls the session's page callbacks itself. */
internal class FakeCreativeSurface(
    val session: DisplaySession,
    exposure: Double = 0.0,
    private val metrics: MraidMetrics = FULL_SCREEN,
) : CreativeSurface {
    val view = FakeView(exposure = exposure)
    @Volatile var html: String? = null
    @Volatile var destroyed = false
    @Volatile var hidden = false
    override val webView: Any get() = view
    override fun load(html: String) { this.html = html }
    override fun evaluate(script: String) {}
    override fun metrics() = metrics
    /** The page of a two-part expand, while it is shown, and what MRAID sent it. */
    @Volatile var twoPart: TwoPartPage? = null
    val twoPartScripts = mutableListOf<String>()

    override fun expand(twoPart: TwoPartPage?): Boolean {
        twoPart?.attach(object : TwoPartView {
            override val webView: Any = FakeView(exposure = 1.0)
            override fun evaluate(script: String) { twoPartScripts += script }
            override fun metrics() = FULL_SCREEN
        })
        this.twoPart = twoPart
        return true
    }

    override fun resize(frame: MraidRect, closePosition: ClosePosition) = true
    override fun collapse() {
        twoPart?.detach()
        twoPart = null
    }
    override fun hide() { hidden = true }
    override fun destroy() { destroyed = true }

    companion object {
        val FULL_SCREEN = MraidMetrics(
            screen = MraidRect(0, 0, 400, 800), maxSize = MraidRect(0, 20, 400, 780),
            defaultPosition = MraidRect(0, 0, 400, 800), currentPosition = MraidRect(0, 0, 400, 800),
        )

        /** A 320x50 banner below the status bar, as in the native apps. */
        val BANNER = MraidMetrics(
            screen = MraidRect(0, 0, 400, 800), maxSize = MraidRect(0, 20, 400, 780),
            defaultPosition = MraidRect(40, 100, 320, 50), currentPosition = MraidRect(40, 100, 320, 50),
        )
    }
}

/** The full-screen screen of the tests: records what the session asks for. */
internal class FakeScreen(private val exposure: Double = 1.0) : FullScreen {
    lateinit var host: FullScreenHost
    @Volatile var creative: FakeCreativeSurface? = null
    @Volatile var video: VideoPlayer? = null
    @Volatile var close: CloseMode? = null
    @Volatile var countdown = 0
    @Volatile var sound: Pair<Boolean, Boolean>? = null
    @Volatile var dismissed = false

    override fun showCreative(session: DisplaySession) {
        creative = FakeCreativeSurface(session, exposure).also { session.start(it) }
    }

    override fun showVideo(player: VideoPlayer) { video = player }

    override fun setCloseButton(mode: CloseMode, countdownSeconds: Int, skips: Boolean) {
        close = mode
        countdown = countdownSeconds
        closeSkips = skips
    }

    /** Whether the close button skips the video to its end card (it shows ⏭). */
    @Volatile var closeSkips = false

    override fun setSoundButton(visible: Boolean, muted: Boolean) { sound = visible to muted }

    /** The countdown ring's remaining milliseconds, null when hidden, and the total it last counted down from. */
    @Volatile var progress: Long? = null
    @Volatile var progressTotal = 0L
    @Volatile var progressEverShown = false
    override fun setProgress(remainingMillis: Long?, totalMillis: Long) {
        progress = remainingMillis
        if (remainingMillis != null) { progressEverShown = true; progressTotal = totalMillis }
    }

    @Volatile var watchAgainShown = false
    override fun setWatchAgain(visible: Boolean) { watchAgainShown = visible }

    @Volatile var layout: ButtonLayout? = null
    override fun setButtonLayout(layout: ButtonLayout) { this.layout = layout }

    val closeView = FakeView()
    override fun friendlyObstructions() = listOf(FriendlyObstruction(closeView, ObstructionPurpose.CLOSE_AD, "Close button"))
    override fun dismiss() { dismissed = true }
}
