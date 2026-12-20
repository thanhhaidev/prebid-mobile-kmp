package org.prebid.mobile

import org.prebid.mobile.internal.Box
import org.prebid.mobile.internal.exposedFraction
import kotlin.test.Test
import kotlin.test.assertEquals

class ExposureTest {
    private val ad = Box(0.0, 0.0, 100.0, 50.0)

    @Test
    fun nothingAboveMeansTheVisiblePart() {
        assertEquals(1.0, exposedFraction(ad.area, ad, emptyList()))
        assertEquals(0.5, exposedFraction(ad.area, Box(0.0, 0.0, 50.0, 50.0), emptyList()))
        assertEquals(0.0, exposedFraction(ad.area, null, emptyList()))
    }

    @Test
    fun aViewAboveHidesItsPart() {
        // An action bar over the whole banner: nothing is seen.
        assertEquals(0.0, exposedFraction(ad.area, ad, listOf(Box(-10.0, -20.0, 200.0, 60.0))))
        // A close button over a corner.
        assertEquals(0.9, exposedFraction(ad.area, ad, listOf(Box(90.0, 0.0, 140.0, 50.0))), 1e-9)
    }

    @Test
    fun overlappingCoversCountOnce() {
        val covers = listOf(Box(0.0, 0.0, 60.0, 50.0), Box(40.0, 0.0, 80.0, 50.0), Box(50.0, 10.0, 70.0, 20.0))
        assertEquals(0.2, exposedFraction(ad.area, ad, covers), 1e-9)
    }

    @Test
    fun coversOutsideTheVisiblePartDoNotCount() {
        val visible = Box(0.0, 0.0, 100.0, 25.0) // the bottom half is scrolled off screen
        // 100x25 visible, of which y 15..25 is covered: 1500 of 5000.
        assertEquals(0.3, exposedFraction(ad.area, visible, listOf(Box(0.0, 15.0, 100.0, 50.0))), 1e-9)
    }
}
