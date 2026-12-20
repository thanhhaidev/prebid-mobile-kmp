package org.prebid.kmp.demo

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.Log
import android.view.Gravity
import android.view.MenuItem
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.prebid.mobile.events.AdEvent
import org.prebid.mobile.events.AdEventListener
import org.prebid.mobile.events.AdEvents

/** One example: the ad (or a Show button for full-screen ads), Reload, and the event log. */
class ExampleActivity : Activity(), ExampleHost {
    private lateinit var example: Example
    private lateinit var ad: AdExample
    override val activity: Activity get() = this
    override lateinit var container: FrameLayout
    override val refreshSeconds: Int get() = (application as DemoApplication).settings.refreshSeconds
    private lateinit var showButton: Button
    private lateinit var logView: TextView
    private lateinit var logScroll: ScrollView
    private val logText = SpannableStringBuilder()
    private val main = Handler(Looper.getMainLooper())
    private val clock = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    /** The SDK's ad event stream, in the log next to the ad's own callbacks. */
    private val adEvents = AdEventListener { log("◆ ${it.summary()}", EventKind.INFO) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AdEvents.addListener(adEvents)
        example = Catalog.examples[intent.getIntExtra(EXTRA_INDEX, 0)]
        title = example.title
        actionBar?.setDisplayHomeAsUpEnabled(true)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BACKGROUND)
            padForSystemBars(dp(12), dp(12), dp(12), dp(12))
        }
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        chips.addView(chip(example.kind.title, example.kind.color))
        chips.addView(chip(example.format.title, Palette.SECONDARY), LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6) })
        root.addView(chips)
        root.addView(TextView(this).apply {
            text = example.details
            textSize = 13f
            setTextColor(Palette.SECONDARY)
            setPadding(dp(2), dp(6), 0, dp(4))
        })

        ad = example.create()
        container = FrameLayout(this).apply {
            card()
            minimumHeight = dp(if (ad.isFullScreen) 0 else 120)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        if (ad.isFullScreen) {
            container.addView(TextView(this).apply {
                text = "Full-screen ad: load it, then tap Show."
                gravity = Gravity.CENTER
                setTextColor(Palette.SECONDARY)
                setPadding(0, dp(24), 0, dp(24))
            })
        }
        root.addView(container, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val reload = Button(this).apply {
            text = "Reload"
            isAllCaps = false
            setOnClickListener { reload() }
        }
        showButton = Button(this).apply {
            text = "Show"
            isAllCaps = false
            isEnabled = false
            setOnClickListener {
                log("Show")
                isEnabled = false
                ad.show(this@ExampleActivity)
            }
        }
        val clear = Button(this).apply {
            text = "Clear log"
            isAllCaps = false
            setOnClickListener {
                logText.clear()
                logView.text = logText
            }
        }
        val weight = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        buttons.addView(reload, weight)
        if (ad.isFullScreen) buttons.addView(showButton, LinearLayout.LayoutParams(weight))
        buttons.addView(clear, LinearLayout.LayoutParams(weight))
        root.addView(buttons, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })

        root.addView(sectionTitle("Events"))
        logView = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 11.5f
            setTextColor(Palette.TEXT)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setTextIsSelectable(true)
        }
        logScroll = ScrollView(this).apply {
            card()
            addView(logView)
        }
        root.addView(logScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        reload()
    }

    private fun reload() {
        setReady(false)
        if (!ad.isFullScreen) container.removeAllViews()
        log("Loading ${example.title}")
        ad.load(this)
    }

    override fun log(event: String, kind: EventKind) {
        if (Looper.myLooper() != Looper.getMainLooper()) return main.post { log(event, kind) }.let {}
        Log.i(DemoApplication.TAG, "[${example.kind.title}] $event")
        val start = logText.length
        logText.append(clock.format(Date())).append("  ").append(event).append('\n')
        val color = when (kind) {
            EventKind.SUCCESS -> Palette.SUCCESS
            EventKind.ERROR -> Palette.ERROR
            EventKind.INFO -> Palette.TEXT
        }
        logText.setSpan(ForegroundColorSpan(Palette.SECONDARY), start, start + 12, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        logText.setSpan(ForegroundColorSpan(color), start + 14, logText.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        logView.text = logText
        logScroll.post { logScroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    override fun setReady(ready: Boolean) {
        if (Looper.myLooper() != Looper.getMainLooper()) return main.post { setReady(ready) }.let {}
        showButton.isEnabled = ready && ad.isFullScreen
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    override fun onDestroy() {
        AdEvents.removeListener(adEvents)
        ad.destroy()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_INDEX = "example"
    }
}

/** One line of an ad event: its name and what it knows, e.g. `auction_response · appnexus 0.10 USD · 320x50 · 212 ms`. */
private fun AdEvent.summary(): String = listOfNotNull(
    name,
    bidder?.let { b -> listOfNotNull(b, price?.let { "%.2f".format(Locale.US, it) }, currency).joinToString(" ") },
    if (width != null && height != null) "${width}x$height" else null,
    latencyMillis?.let { "$it ms" },
    durationMillis?.let { "in view $it ms" },
    exposure?.let { "${(it * 100).toInt()}% seen" },
    errorCode?.name,
).joinToString(" · ")
