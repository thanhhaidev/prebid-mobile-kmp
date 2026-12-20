package org.prebid.mobile

import org.prebid.mobile.api.data.Position
import org.prebid.mobile.internal.rendering.ButtonLayout
import org.prebid.mobile.internal.rendering.ButtonIcon
import org.prebid.mobile.internal.rendering.CloseButtonFace
import org.prebid.mobile.internal.rendering.CloseMode
import org.prebid.mobile.internal.rendering.CountdownRing
import org.prebid.mobile.internal.rendering.LayoutRect
import org.prebid.mobile.internal.rendering.SafeInsets
import org.prebid.mobile.internal.rendering.ScreenLayout
import org.prebid.mobile.internal.rendering.SoundButtonFace
import kotlin.test.Test
import kotlin.test.assertEquals

class ScreenLayoutTest {
    private val phone = SafeInsets(top = 59.0, left = 0.0, bottom = 34.0, right = 0.0)

    @Test
    fun fullScreenButtonsByDefault() {
        val frames = ScreenLayout.fullScreenButtons(393.0, 852.0, phone, ButtonLayout())
        // Close top right, sound top left, both below the status bar; the ring bottom left, 25 in from the safe area.
        assertEquals(LayoutRect(343.0, 59.0, 50.0, 50.0), frames.close)
        assertEquals(LayoutRect(0.0, 59.0, 50.0, 50.0), frames.sound)
        assertEquals(LayoutRect(25.0, 852.0 - 34 - 25 - 36, 36.0, 36.0), frames.progressRing)
    }

    @Test
    fun closeButtonAreaAndPosition() {
        val landscape = SafeInsets(top = 0.0, left = 59.0, bottom = 21.0, right = 59.0)
        val frames = ScreenLayout.fullScreenButtons(852.0, 400.0, landscape, ButtonLayout(area = 0.2, position = Position.TOP_LEFT))
        // 20% of the shorter side, top left past the notch; the sound button moves to the other corner.
        assertEquals(LayoutRect(59.0, 0.0, 80.0, 80.0), frames.close)
        assertEquals(LayoutRect(852.0 - 59 - 50, 0.0, 50.0, 50.0), frames.sound)
        assertEquals(LayoutRect(59.0 + 25, 400.0 - 21 - 25 - 36, 36.0, 36.0), frames.progressRing)

        // Out of range (under 5% or over 100%): the default size. A small area keeps the 25 minimum.
        assertEquals(50.0, ScreenLayout.fullScreenButtons(393.0, 852.0, phone, ButtonLayout(area = 0.01)).close.width)
        assertEquals(25.0, ScreenLayout.fullScreenButtons(300.0, 300.0, SafeInsets(), ButtonLayout(area = 0.05)).close.width)
    }

    @Test
    fun otherControls() {
        assertEquals(LayoutRect(343.0, 59.0, 50.0, 50.0), ScreenLayout.expandedClose(393.0, phone))
        assertEquals(LayoutRect(4.0, 250.0 - 28 - 4, 28.0, 28.0), ScreenLayout.inlineSound(250.0))
        assertEquals(LayoutRect(27.5, 0.0, 320.0, 50.0), ScreenLayout.centered(375.0, 50.0, 320.0, 50.0))
    }

    @Test
    fun faces() {
        // As the native SDKs: no button while the skip delay runs, then ✕, or ⏭ before an end card.
        assertEquals(CloseButtonFace(null, ""), CloseButtonFace.of(CloseMode.COUNTDOWN, skips = false))
        assertEquals(CloseButtonFace(null, ""), CloseButtonFace.of(CloseMode.HIDDEN, skips = true))
        assertEquals(CloseButtonFace(ButtonIcon.CLOSE, "Close"), CloseButtonFace.of(CloseMode.VISIBLE, skips = false))
        assertEquals(CloseButtonFace(ButtonIcon.SKIP, "Skip"), CloseButtonFace.of(CloseMode.VISIBLE, skips = true))
        assertEquals(CloseButtonFace(ButtonIcon.CLOSE, "Close"), CloseButtonFace.of(CloseMode.TRANSPARENT, skips = false))
        assertEquals(SoundButtonFace(ButtonIcon.MUTED, "Unmute"), SoundButtonFace.of(muted = true))
        assertEquals(SoundButtonFace(ButtonIcon.SOUND_ON, "Mute"), SoundButtonFace.of(muted = false))
    }

    @Test
    fun iconsAreThePrebidPngs() {
        val sides = mapOf(ButtonIcon.CLOSE to 114, ButtonIcon.SKIP to 56, ButtonIcon.MUTED to 108, ButtonIcon.SOUND_ON to 108)
        for ((icon, side) in sides) {
            val png = icon.png
            assertEquals(listOf(0x89, 'P'.code, 'N'.code, 'G'.code), png.take(4).map { it.toInt() and 0xff }, icon.name)
            fun int(at: Int) = (0..3).fold(0) { acc, i -> (acc shl 8) or (png[at + i].toInt() and 0xff) }
            assertEquals(side to side, int(16) to int(20), icon.name)
        }
    }

    @Test
    fun iconInsets() {
        // The close image 40 in the default 50 button, as Android's 40 dp and iOS's 10% of the screen.
        assertEquals(5.0, ScreenLayout.iconInset(ButtonIcon.CLOSE, ScreenLayout.BUTTON_SIZE))
        assertEquals(10.0, ScreenLayout.iconInset(ButtonIcon.SKIP, ScreenLayout.BUTTON_SIZE))
        // The speaker at 24, in the full-screen button and in a banner's.
        assertEquals(13.0, ScreenLayout.iconInset(ButtonIcon.MUTED, ScreenLayout.BUTTON_SIZE))
        assertEquals(2.0, ScreenLayout.iconInset(ButtonIcon.SOUND_ON, ScreenLayout.INLINE_SOUND_SIZE))
    }

    @Test
    fun countdownRing() {
        assertEquals(CountdownRing(1.0, 10), CountdownRing.of(10_000, 10_000))
        assertEquals(CountdownRing(0.25, 3), CountdownRing.of(2_500, 10_000))
        assertEquals(CountdownRing(0.0, 0), CountdownRing.of(-200, 10_000))
        assertEquals(CountdownRing(0.0, 2), CountdownRing.of(1_500, 0))
        assertEquals("3 seconds left", CountdownRing.of(2_001, 10_000).description)
    }
}
