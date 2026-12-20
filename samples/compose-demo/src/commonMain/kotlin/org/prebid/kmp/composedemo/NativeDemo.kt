package org.prebid.kmp.composedemo

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.prebid.mobile.NativeAdUnit
import org.prebid.mobile.NativeDataAsset
import org.prebid.mobile.NativeEventTracker
import org.prebid.mobile.NativeImageAsset
import org.prebid.mobile.NativeParameters
import org.prebid.mobile.NativeTitleAsset
import org.prebid.mobile.PrebidNativeAdEventListener
import org.prebid.mobile.compose.PrebidNativeAdBox
import org.prebid.mobile.compose.PrebidNativeAdStatus
import org.prebid.mobile.compose.rememberPrebidNativeAd

private val Accent = Color(0xFFF26B22)
private val Ink = Color(0xFF1F2328)
private val Muted = Color(0xFF6B7280)

/** In-App native: the auction's native bid, drawn by the app in Compose, as the native layout of Prebid's demos. */
@Composable
internal fun NativeAdSection(note: (String) -> Unit) {
    val native = rememberPrebidNativeAd("prebid-demo-banner-native-styles") { demoAssets() }
    LaunchedEffect(native) { native.load() }
    LaunchedEffect(native.status) {
        when (native.status) {
            PrebidNativeAdStatus.LOADED -> note("Native: loaded, ${native.ad?.title}")
            PrebidNativeAdStatus.FAILED -> note("Native: failed, ${native.resultCode}")
            PrebidNativeAdStatus.EXPIRED -> note("Native: expired")
            else -> {}
        }
    }
    val listener = object : PrebidNativeAdEventListener {
        override fun onAdClicked() = note("Native: clicked")
        override fun onAdImpression() = note("Native: impression")
        override fun onAdExpired() = note("Native: expired")
    }
    when (native.status) {
        PrebidNativeAdStatus.LOADED -> PrebidNativeAdBox(native, Modifier.fillMaxWidth(), listener) { ad ->
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    RemoteImage(ad.iconUrl, Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)))
                    Column {
                        BasicText(ad.title, style = TextStyle(color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold))
                        BasicText("Sponsored by ${ad.sponsoredBy}", style = TextStyle(color = Muted, fontSize = 12.sp))
                    }
                }
                RemoteImage(ad.imageUrl, Modifier.fillMaxWidth().aspectRatio(1.91f).clip(RoundedCornerShape(10.dp)))
                BasicText(ad.description, style = TextStyle(color = Ink, fontSize = 13.sp))
                // A button of its own takes its taps: it passes them on, as a tap on the box does.
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Accent)
                        .clickable { ad.performClick() }.padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(ad.callToAction, style = TextStyle(color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium))
                }
            }
        }
        PrebidNativeAdStatus.IDLE, PrebidNativeAdStatus.LOADING ->
            BasicText("Loading", Modifier.fillMaxWidth(), style = TextStyle(color = Muted, fontSize = 14.sp))
        PrebidNativeAdStatus.FAILED, PrebidNativeAdStatus.EXPIRED -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val why = if (native.status == PrebidNativeAdStatus.FAILED) "Failed: ${native.resultCode}" else "Expired"
            BasicText(why, Modifier.fillMaxWidth(), style = TextStyle(color = Muted, fontSize = 14.sp))
            BasicText("Load again", Modifier.clickable { native.load() }, style = TextStyle(color = Accent, fontSize = 14.sp))
        }
    }
}

/** The assets of Prebid's demo native ad: title, icon, main image, sponsor, description and call to action. */
private fun NativeAdUnit.demoAssets() = nativeParameters.apply {
    contextType = NativeParameters.ContextType.SOCIAL_CENTRIC
    placementType = NativeParameters.PlacementType.CONTENT_FEED
    contextSubtype = NativeParameters.ContextSubtype.GENERAL_SOCIAL
    addAsset(NativeTitleAsset(90, required = true))
    addAsset(NativeImageAsset(20, 20, required = true).apply { imageType = NativeImageAsset.ImageType.ICON })
    addAsset(NativeImageAsset(200, 200, required = true).apply { imageType = NativeImageAsset.ImageType.MAIN })
    addAsset(NativeDataAsset(NativeDataAsset.DataType.SPONSORED, required = true))
    addAsset(NativeDataAsset(NativeDataAsset.DataType.DESCRIPTION, required = true))
    addAsset(NativeDataAsset(NativeDataAsset.DataType.CTA_TEXT, required = true))
    addEventTracker(NativeEventTracker(NativeEventTracker.EventType.IMPRESSION,
        listOf(NativeEventTracker.TrackingMethod.IMAGE, NativeEventTracker.TrackingMethod.JS)))
}

/** An image from [url]; a gray box until it arrives. A real app would use its image library (Coil, for one). */
@Composable
private fun RemoteImage(url: String, modifier: Modifier) {
    val image by produceState<ImageBitmap?>(null, url) {
        value = if (url.isEmpty()) null else withContext(Dispatchers.Default) { runCatching { loadImage(url) }.getOrNull() }
    }
    val loaded = image
    if (loaded == null) Box(modifier.background(Color(0xFFE5E7EB)))
    else Image(loaded, contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
}

/** Downloads and decodes the image at [url]; blocking, so off the main thread. */
internal expect fun loadImage(url: String): ImageBitmap?
