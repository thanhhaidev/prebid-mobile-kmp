package org.prebid.kmp.composedemo

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.prebid.mobile.AdSize
import org.prebid.mobile.AdUnitFormat
import org.prebid.mobile.BannerViewListener
import org.prebid.mobile.PrebidAdError
import org.prebid.mobile.compose.PrebidAdStatus
import org.prebid.mobile.compose.PrebidBanner
import org.prebid.mobile.compose.PrebidFullScreenAd
import org.prebid.mobile.compose.rememberPrebidInterstitial
import org.prebid.mobile.compose.rememberPrebidRewarded
import org.prebid.mobile.events.AdEventListener
import org.prebid.mobile.events.AdEvents

private val Accent = Color(0xFFF26B22)
private val Ink = Color(0xFF1F2328)
private val Muted = Color(0xFF6B7280)
private val Card = Color.White
private val Page = Color(0xFFF3F4F6)

/** The demo's one screen, the same on Android and iOS. */
@Composable
fun App() {
    val log = remember { mutableStateListOf<String>() }
    fun note(line: String) {
        println("[compose-demo] $line")
        log.add(0, line)
        if (log.size > 40) log.removeAt(log.lastIndex)
    }
    DisposableEffect(Unit) {
        val listener = AdEventListener { event -> note("◆ ${event.name}") }
        AdEvents.addListener(listener)
        onDispose { AdEvents.removeListener(listener) }
    }

    val interstitial = rememberPrebidInterstitial("prebid-demo-display-interstitial-320-480", setOf(AdUnitFormat.BANNER))
    val videoInterstitial = rememberPrebidInterstitial("prebid-demo-video-interstitial-320-480", setOf(AdUnitFormat.VIDEO))
    val rewarded = rememberPrebidRewarded("prebid-demo-banner-rewarded-time")

    Column(
        Modifier.fillMaxSize().background(Page).windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        BasicText("Prebid Mobile KMP · Compose", style = TextStyle(color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold))
        BasicText("One screen in commonMain, on Android and iOS.", style = TextStyle(color = Muted, fontSize = 14.sp))

        Section("Banner 320x50") {
            PrebidBanner("prebid-demo-banner-320-50", AdSize(320, 50), listener = bannerLog("Banner", ::note))
        }
        Section("Video banner 300x250") {
            PrebidBanner(
                "prebid-demo-video-outstream", AdSize(300, 250), listener = bannerLog("Video banner", ::note),
            ) { adUnitFormats = setOf(AdUnitFormat.VIDEO) }
        }
        Section("Native (In-App)") { NativeAdSection(::note) }
        FullScreenSection("Interstitial", interstitial)
        FullScreenSection("Video interstitial", videoInterstitial)
        FullScreenSection("Rewarded", rewarded) {
            if (rewarded.isRewarded) "Reward earned: ${rewarded.reward?.let { "${it.count} ${it.type}" } ?: "yes"}" else null
        }

        Section("Events") {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (log.isEmpty()) BasicText("Nothing yet", style = TextStyle(color = Muted, fontSize = 13.sp))
                log.forEach { BasicText(it, style = TextStyle(color = Ink, fontSize = 12.sp, fontFamily = FontFamily.Monospace)) }
            }
        }
    }
}

private fun bannerLog(name: String, note: (String) -> Unit) = object : BannerViewListener {
    override fun onAdLoaded() = note("$name: loaded")
    override fun onAdDisplayed() = note("$name: displayed")
    override fun onAdFailed(error: PrebidAdError) = note("$name: failed, ${error.message}")
    override fun onAdClicked() = note("$name: clicked")
    override fun onAdClosed() = note("$name: closed")
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BasicText(title, Modifier.fillMaxWidth(), style = TextStyle(color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold))
        content()
    }
}

@Composable
private fun FullScreenSection(title: String, ad: PrebidFullScreenAd<*>, extra: () -> String? = { null }) {
    Section(title) {
        val status = when (ad.status) {
            PrebidAdStatus.FAILED -> "Failed: ${ad.error?.message}"
            else -> ad.status.name.lowercase().replaceFirstChar { it.uppercase() }
        }
        BasicText(status, Modifier.fillMaxWidth(), style = TextStyle(color = Muted, fontSize = 14.sp))
        extra()?.let { BasicText(it, Modifier.fillMaxWidth(), style = TextStyle(color = Accent, fontSize = 14.sp)) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DemoButton("Load", enabled = ad.status != PrebidAdStatus.LOADING, modifier = Modifier.weight(1f)) { ad.load() }
            DemoButton("Show", enabled = ad.isLoaded, modifier = Modifier.weight(1f)) { ad.show() }
        }
    }
}

@Composable
private fun DemoButton(label: String, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(12.dp)).background(if (enabled) Accent else Color(0xFFE5E7EB))
            .clickable(enabled = enabled, onClick = onClick).padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(label, style = TextStyle(color = if (enabled) Color.White else Muted, fontSize = 15.sp, fontWeight = FontWeight.Medium))
    }
}
