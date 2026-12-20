package org.prebid.mobile.internal.rendering

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import kotlin.math.roundToInt

/** The system bars and camera cutout of these insets, in dp: what [ScreenLayout] keeps clear of. */
internal fun WindowInsets?.safeInsets(density: Float): SafeInsets {
    if (this == null) return SafeInsets()
    val (top, left, bottom, right) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val bars = getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        listOf(bars.top, bars.left, bars.bottom, bars.right)
    } else {
        @Suppress("DEPRECATION")
        listOf(systemWindowInsetTop, systemWindowInsetLeft, systemWindowInsetBottom, systemWindowInsetRight)
    }
    return SafeInsets(top / density.toDouble(), left / density.toDouble(), bottom / density.toDouble(), right / density.toDouble())
}

/** Puts this view, in a FrameLayout, at [rect] (dp) from the top-left corner, whatever the layout direction. */
internal fun View.place(rect: LayoutRect, density: Float) {
    fun Double.px() = (this * density).roundToInt()
    val params = layoutParams as? FrameLayout.LayoutParams ?: FrameLayout.LayoutParams(0, 0)
    params.width = rect.width.px()
    params.height = rect.height.px()
    params.gravity = Gravity.TOP or Gravity.LEFT
    params.setMargins(rect.x.px(), rect.y.px(), 0, 0)
    layoutParams = params
}

/** Calls [action] with the view's size in dp now if it is laid out, and again each time the size changes. */
internal fun View.onSizeDp(density: Float, action: (width: Double, height: Double) -> Unit) {
    if (width > 0 && height > 0) action(width / density.toDouble(), height / density.toDouble())
    addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
        if (r - l != oldR - oldL || b - t != oldB - oldT) {
            // Not inside the layout pass that reported the change.
            post { action((r - l) / density.toDouble(), (b - t) / density.toDouble()) }
        }
    }
}

private val iconBitmaps = HashMap<ButtonIcon, Bitmap>()

/** The icon's image, decoded once. */
internal fun ButtonIcon.bitmap(): Bitmap =
    synchronized(iconBitmaps) { iconBitmaps.getOrPut(this) { BitmapFactory.decodeByteArray(png, 0, png.size) } }

/**
 * One of the SDK's buttons: [icon]'s image, as the native SDKs draw it, fitted inside the button less
 * [ScreenLayout.iconInset], with no background of its own.
 */
internal class IconButton(context: Context) : ImageView(context) {
    var icon: ButtonIcon? = null
        set(value) {
            if (field == value) return
            field = value
            setImageBitmap(value?.bitmap())
            updateInset(width, height)
        }

    init {
        scaleType = ScaleType.FIT_CENTER
        background = null
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateInset(w, h)
    }

    private fun updateInset(w: Int, h: Int) {
        val icon = icon ?: return
        val side = minOf(w, h)
        if (side <= 0) return
        val density = resources.displayMetrics.density
        val inset = (ScreenLayout.iconInset(icon, side / density.toDouble()) * density).roundToInt()
        if (inset != paddingLeft || inset != paddingTop) setPadding(inset, inset, inset, inset)
    }
}
