package org.prebid.mobile.internal

import kotlin.math.max
import kotlin.math.min

/** Views more transparent than this don't hide the ad (e.g. the SDK's invisible MRAID close region). */
internal const val MIN_COVER_ALPHA = 0.05f

/** An axis-aligned rectangle in screen coordinates (any unit, as long as all boxes share it). */
internal data class Box(val left: Double, val top: Double, val right: Double, val bottom: Double) {
    val area: Double get() = max(0.0, right - left) * max(0.0, bottom - top)

    fun intersect(other: Box): Box? {
        val l = max(left, other.left)
        val t = max(top, other.top)
        val r = min(right, other.right)
        val b = min(bottom, other.bottom)
        return if (r > l && b > t) Box(l, t, r, b) else null
    }
}

/**
 * Share of a view of [totalArea] that is on screen: its [visible] part (already clipped by its parents
 * and the window) minus what the views drawn above it ([covers]) hide. Overlapping covers count once.
 */
internal fun exposedFraction(totalArea: Double, visible: Box?, covers: List<Box>): Double {
    if (totalArea <= 0.0 || visible == null) return 0.0
    val clipped = covers.mapNotNull { it.intersect(visible) }
    return ((visible.area - unionArea(clipped)) / totalArea).coerceIn(0.0, 1.0)
}

/** Area of the union of [boxes]: sweep over the distinct x edges, merging the y spans of each strip. */
private fun unionArea(boxes: List<Box>): Double {
    if (boxes.isEmpty()) return 0.0
    val xs = boxes.flatMap { listOf(it.left, it.right) }.distinct().sorted()
    var area = 0.0
    for (i in 0 until xs.size - 1) {
        val x0 = xs[i]
        val x1 = xs[i + 1]
        val spans = boxes.filter { it.left <= x0 && it.right >= x1 }.sortedBy { it.top }
        var covered = 0.0
        var start = Double.NaN
        var end = Double.NaN
        for (span in spans) {
            if (start.isNaN() || span.top > end) {
                if (!start.isNaN()) covered += end - start
                start = span.top
                end = span.bottom
            } else {
                end = max(end, span.bottom)
            }
        }
        if (!start.isNaN()) covered += end - start
        area += covered * (x1 - x0)
    }
    return area
}

/**
 * How much of a view is on screen, as MRAID 3's `exposureChange` reports it: [fraction] from 0 to 1, the
 * [visible] part and the parts of it views above hide ([occlusions]), in dp / points from the view's top left.
 */
internal data class ViewExposure(val fraction: Double, val visible: Box?, val occlusions: List<Box>) {
    companion object {
        val NONE = ViewExposure(0.0, null, emptyList())

        /**
         * From the window boxes the platforms measure: the view's [visible] box and [covers], in pixels, made
         * relative to the view at [origin] and divided by [scale] (the screen density; 1 on iOS).
         */
        fun of(totalArea: Double, visible: Box?, covers: List<Box>, origin: Pair<Double, Double>, scale: Double): ViewExposure {
            if (visible == null) return NONE
            val (x, y) = origin
            fun Box.local() = Box((left - x) / scale, (top - y) / scale, (right - x) / scale, (bottom - y) / scale)
            return ViewExposure(
                fraction = exposedFraction(totalArea, visible, covers),
                visible = visible.local(),
                occlusions = covers.mapNotNull { it.intersect(visible)?.local() },
            )
        }
    }
}
