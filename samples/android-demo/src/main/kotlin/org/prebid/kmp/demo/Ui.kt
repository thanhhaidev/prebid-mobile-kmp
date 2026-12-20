package org.prebid.kmp.demo

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.TextView

// Small view helpers: the demo uses only the framework's widgets, so it needs no extra libraries.

object Palette {
    const val PREBID = 0xFFF26822.toInt()
    const val BACKGROUND = 0xFFF5F6F8.toInt()
    const val CARD = Color.WHITE
    const val TEXT = 0xFF1F2328.toInt()
    const val SECONDARY = 0xFF656D76.toInt()
    const val SUCCESS = 0xFF1A7F37.toInt()
    const val ERROR = 0xFFCF222E.toInt()
    const val DIVIDER = 0xFFE1E4E8.toInt()
}

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

fun rounded(color: Int, radius: Float, stroke: Int? = null, strokeWidth: Int = 0) = GradientDrawable().apply {
    cornerRadius = radius
    setColor(color)
    if (stroke != null) setStroke(strokeWidth, stroke)
}

/** A small colored label, like the integration-kind tags of Prebid's demo. */
fun Context.chip(text: String, color: Int): TextView = TextView(this).apply {
    this.text = text
    textSize = 11f
    setTypeface(typeface, Typeface.BOLD)
    setTextColor(color)
    background = rounded((color and 0x00FFFFFF) or 0x1F000000, dp(10).toFloat())
    setPadding(dp(8), dp(2), dp(8), dp(2))
}

fun Context.sectionTitle(text: String): TextView = TextView(this).apply {
    this.text = text.uppercase()
    textSize = 12f
    letterSpacing = 0.06f
    setTypeface(typeface, Typeface.BOLD)
    setTextColor(Palette.SECONDARY)
    setPadding(dp(4), dp(16), dp(4), dp(6))
}

fun View.card(): View = apply {
    background = rounded(Palette.CARD, context.dp(12).toFloat(), Palette.DIVIDER, context.dp(1))
}

/**
 * Keeps [this] clear of the status bar, the action bar and the navigation bar: with targetSdk 35+ the system draws
 * apps edge to edge, so the window's content starts under them. [left]..[bottom] are the view's own padding.
 */
fun View.padForSystemBars(left: Int, top: Int, right: Int, bottom: Int) {
    setOnApplyWindowInsetsListener { view, insets ->
        val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
        view.setPadding(left + bars.left, top + bars.top, right + bars.right, bottom + bars.bottom)
        insets
    }
}
