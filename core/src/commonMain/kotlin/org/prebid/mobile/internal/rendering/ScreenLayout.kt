package org.prebid.mobile.internal.rendering

/** A rectangle in points (iOS) or dp (Android), from the top-left corner of its container. */
internal data class LayoutRect(val x: Double, val y: Double, val width: Double, val height: Double)

/** The part of a screen the system covers (status bar, notch, camera cutout, home indicator), in points or dp. */
internal data class SafeInsets(val top: Double = 0.0, val left: Double = 0.0, val bottom: Double = 0.0, val right: Double = 0.0)

/** Where the SDK's controls go over a full-screen ad. */
internal data class FullScreenButtons(val close: LayoutRect, val sound: LayoutRect, val progressRing: LayoutRect)

/**
 * Where the SDK's own controls go, and what they say: the same on both platforms, which only draw them. Sizes are in
 * points on iOS and dp on Android.
 */
internal object ScreenLayout {
    /** The close and sound buttons of a full-screen or expanded ad. */
    const val BUTTON_SIZE = 50.0

    /** The video countdown ring, bottom left. */
    const val RING_SIZE = 36.0
    const val RING_MARGIN = 25.0

    /** The mute button of a video in a banner, bottom left. */
    const val INLINE_SOUND_SIZE = 28.0
    const val INLINE_SOUND_MARGIN = 4.0

    /** The speaker image, as both native SDKs draw it (iOS 24 pt, Android a 24 dp icon). */
    const val SOUND_ICON_SIZE = 24.0

    /**
     * A full-screen ad of [width] × [height]: the close button in a top corner inside [safe], at the size and corner
     * of [layout] (`closeButtonArea`, `closeButtonPosition`); the sound button in the other top corner; the countdown
     * ring bottom left, [RING_MARGIN] in from the safe area.
     */
    fun fullScreenButtons(width: Double, height: Double, safe: SafeInsets, layout: ButtonLayout): FullScreenButtons {
        val closeSize = layout.sideOrNull(minOf(width, height)) ?: BUTTON_SIZE
        fun left(side: Double) = LayoutRect(safe.left, safe.top, side, side)
        fun right(side: Double) = LayoutRect(width - safe.right - side, safe.top, side, side)
        return FullScreenButtons(
            close = if (layout.isLeft) left(closeSize) else right(closeSize),
            sound = if (layout.isLeft) right(BUTTON_SIZE) else left(BUTTON_SIZE),
            progressRing = LayoutRect(safe.left + RING_MARGIN, height - safe.bottom - RING_MARGIN - RING_SIZE, RING_SIZE, RING_SIZE),
        )
    }

    /** The close button of an expanded MRAID ad: top right, inside [safe]. */
    fun expandedClose(width: Double, safe: SafeInsets): LayoutRect =
        LayoutRect(width - safe.right - BUTTON_SIZE, safe.top, BUTTON_SIZE, BUTTON_SIZE)

    /** The mute button of a video in a banner of [height]: bottom left. */
    fun inlineSound(height: Double): LayoutRect =
        LayoutRect(INLINE_SOUND_MARGIN, height - INLINE_SOUND_SIZE - INLINE_SOUND_MARGIN, INLINE_SOUND_SIZE, INLINE_SOUND_SIZE)

    /**
     * The space between a button's edges and its image, for a button of [side]: the close image fills 80% of its
     * button (Android draws the 40 dp image in a 50 dp button; iOS's default button, 10% of the screen, is about
     * 40 pt), the skip image 60%, the speaker [SOUND_ICON_SIZE].
     */
    fun iconInset(icon: ButtonIcon, side: Double): Double = when (icon) {
        ButtonIcon.CLOSE -> side * 0.1
        ButtonIcon.SKIP -> side * 0.2
        ButtonIcon.MUTED, ButtonIcon.SOUND_ON -> maxOf(0.0, (side - SOUND_ICON_SIZE) / 2)
    }

    /** An ad of [width] × [height] in the middle of a container of [containerWidth] × [containerHeight]. */
    fun centered(containerWidth: Double, containerHeight: Double, width: Double, height: Double): LayoutRect =
        LayoutRect((containerWidth - width) / 2, (containerHeight - height) / 2, width, height)
}

/**
 * What the close button of a full-screen ad shows, as the native SDKs: nothing until the ad can be closed or skipped
 * ([icon] null), then ✕, or ⏭ while a video with an end card plays ([skips]: a tap skips to the end card).
 */
internal data class CloseButtonFace(val icon: ButtonIcon?, val description: String) {
    companion object {
        fun of(mode: CloseMode, skips: Boolean): CloseButtonFace = when (mode) {
            CloseMode.HIDDEN, CloseMode.COUNTDOWN -> CloseButtonFace(null, "")
            CloseMode.VISIBLE, CloseMode.TRANSPARENT ->
                if (skips) CloseButtonFace(ButtonIcon.SKIP, "Skip") else CloseButtonFace(ButtonIcon.CLOSE, "Close")
        }
    }
}

/** The video countdown ring: how full the ring is (1 at the start, 0 at the end) and the whole seconds left. */
internal data class CountdownRing(val fraction: Double, val seconds: Int) {
    val description: String get() = "$seconds seconds left"

    companion object {
        fun of(remainingMillis: Long, totalMillis: Long): CountdownRing = CountdownRing(
            fraction = if (totalMillis <= 0) 0.0 else (remainingMillis.toDouble() / totalMillis).coerceIn(0.0, 1.0),
            seconds = ((remainingMillis.coerceAtLeast(0) + 999) / 1000).toInt(),
        )
    }
}

/**
 * What the sound button of a video shows, as iOS: the speaker as it is (crossed out when muted), and what a tap does.
 * (Android's SDK draws the opposite speaker, the one a tap gives.)
 */
internal data class SoundButtonFace(val icon: ButtonIcon, val description: String) {
    companion object {
        fun of(muted: Boolean): SoundButtonFace =
            if (muted) SoundButtonFace(ButtonIcon.MUTED, "Unmute") else SoundButtonFace(ButtonIcon.SOUND_ON, "Mute")
    }
}
