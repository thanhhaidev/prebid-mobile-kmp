package org.prebid.kmp.demo

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.MenuItem
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import com.google.android.gms.ads.MobileAds
import com.applovin.sdk.AppLovinSdk
import org.prebid.mobile.PrebidMobile

/** The demo's settings: banner refresh, SDK log level and privacy signals, plus what the app is connected to. */
class SettingsActivity : Activity() {
    private val app get() = application as DemoApplication
    private val settings get() = app.settings

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Settings"
        actionBar?.setDisplayHomeAsUpEnabled(true)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            padForSystemBars(dp(12), dp(4), dp(12), dp(24))
        }

        column.addView(sectionTitle("Banners"))
        val refreshCard = group()
        val refreshLabel = TextView(this).apply { textSize = 15f; setTextColor(Palette.TEXT) }
        fun showRefresh(seconds: Int) {
            refreshLabel.text = if (seconds == 0) "Auto refresh: off" else "Auto refresh: every $seconds s"
        }
        showRefresh(settings.refreshSeconds)
        refreshCard.addView(refreshLabel)
        refreshCard.addView(SeekBar(this).apply {
            max = 7 // off, then 30…120 s by 15 (the SDK's minimum is 30 s)
            progress = if (settings.refreshSeconds == 0) 0 else settings.refreshSeconds / 15 - 1
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                    val seconds = if (value == 0) 0 else (value + 1) * 15
                    settings.refreshSeconds = seconds
                    showRefresh(seconds)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) {}
            })
        })
        refreshCard.addView(hint("Applies to banners opened after the change."))
        column.addView(refreshCard)

        column.addView(sectionTitle("SDK"))
        val sdk = group()
        sdk.addView(toggle("Debug logs (Logcat tag PrebidMobile)", settings.debugLogs) { settings.debugLogs = it; app.applySettings() })
        column.addView(sdk)

        column.addView(sectionTitle("Privacy"))
        val privacy = group()
        privacy.addView(toggle("Subject to GDPR", settings.gdprApplies) { settings.gdprApplies = it; app.applySettings() })
        privacy.addView(toggle("Subject to COPPA", settings.coppa) { settings.coppa = it; app.applySettings() })
        privacy.addView(toggle("Send SharedID", settings.sharedId) { settings.sharedId = it; app.applySettings() })
        privacy.addView(hint("GDPR and COPPA go into regs of every bid request. With GDPR on and no consent string, the test " +
            "server may return no bids."))
        column.addView(privacy)

        column.addView(sectionTitle("About"))
        val about = group()
        about.addView(info("Prebid Mobile KMP", PrebidMobile.sdkVersion))
        about.addView(info("Based on Prebid Mobile", PrebidMobile.prebidMobileVersion))
        about.addView(info("Prebid Server", DemoApplication.SERVER))
        about.addView(info("Account", DemoApplication.ACCOUNT_ID))
        about.addView(info("Google Mobile Ads", MobileAds.getVersion().toString()))
        about.addView(info("AppLovin", AppLovinSdk.VERSION))
        column.addView(about)

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Palette.BACKGROUND)
            addView(column)
        })
    }

    private fun group() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(10), dp(14), dp(10))
        card()
    }

    private fun toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) = Switch(this).apply {
        text = label
        textSize = 15f
        setTextColor(Palette.TEXT)
        isChecked = checked
        setPadding(0, dp(8), 0, dp(8))
        setOnCheckedChangeListener { _, value -> onChange(value) }
    }

    private fun hint(text: String) = TextView(this).apply {
        this.text = text
        textSize = 12f
        setTextColor(Palette.SECONDARY)
        setPadding(0, dp(4), 0, 0)
    }

    private fun info(label: String, value: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(6), 0, dp(6))
        addView(TextView(this@SettingsActivity).apply { text = label; textSize = 12f; setTextColor(Palette.SECONDARY) })
        addView(TextView(this@SettingsActivity).apply {
            text = value
            textSize = 14f
            setTextColor(Palette.TEXT)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.START
            setTextIsSelectable(true)
        })
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }
}
