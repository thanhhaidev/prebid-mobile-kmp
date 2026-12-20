package org.prebid.mobile.admob

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.RectShape
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.formats.NativeAd
import com.google.android.gms.ads.mediation.MediationAdLoadCallback
import com.google.android.gms.ads.mediation.MediationConfiguration
import com.google.android.gms.ads.mediation.MediationNativeAdCallback
import com.google.android.gms.ads.mediation.MediationNativeAdConfiguration
import com.google.android.gms.ads.mediation.UnifiedNativeAdMapper
import org.prebid.mobile.NativeAdUnit
import org.prebid.mobile.PrebidMediation
import org.prebid.mobile.PrebidNativeAd
import org.prebid.mobile.PrebidNativeAdEventListener
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL

/**
 * The adapter AdMob calls for the Prebid native line items (custom event class
 * `org.prebid.mobile.admob.PrebidNativeAdapter`): it shows the native bid a `MediationNativeAdUnit` left in the
 * network extras `Bundle`.
 */
public class PrebidNativeAdapter : PrebidBaseAdapter() {
    override fun loadNativeAd(
        configuration: MediationNativeAdConfiguration,
        callback: MediationAdLoadCallback<UnifiedNativeAdMapper, MediationNativeAdCallback>,
    ) {
        val extras = configuration.mediationExtras
        val cacheId = extras.getString(NativeAdUnit.BUNDLE_KEY_CACHE_ID)
            ?: return callback.onFailure(AdError(5, "Native ad cache id is null", ERROR_DOMAIN_NATIVE))
        val keywords = Bundle(extras).apply { remove(NativeAdUnit.BUNDLE_KEY_CACHE_ID) }.toStrings()
        val serverParameters = PrebidMediation.parseServerParameters(
            configuration.serverParameters.getString(MediationConfiguration.CUSTOM_EVENT_SERVER_PARAMETER_FIELD),
        )
        if (!PrebidMediation.parametersMatch(serverParameters, keywords)) {
            return callback.onFailure(AdError(2, "Parameters are different", ERROR_DOMAIN_NATIVE))
        }
        val ad = PrebidMediation.nativeAd(cacheId)
            ?: return callback.onFailure(AdError(6, "Prebid native ad is null", ERROR_DOMAIN_NATIVE))
        PrebidNativeAdMapper.load(ad, configuration.context, callback)
    }

    private fun Bundle.toStrings(): Map<String, String> =
        keySet().mapNotNull { key -> (get(key) as? String)?.let { key to it } }.toMap()
}

private const val ERROR_DOMAIN_NATIVE = "org.prebid.mobile.admob"

/** Maps a [PrebidNativeAd] to AdMob's unified native ad: Prebid tracks impressions and handles clicks. */
public class PrebidNativeAdMapper private constructor(private val prebidAd: PrebidNativeAd) : UnifiedNativeAdMapper() {
    private var prebidListener: PrebidNativeAdEventListener? = null

    override fun trackViews(containerView: View, clickableAssetViews: Map<String, View>, nonClickableAssetViews: Map<String, View>) {
        super.trackViews(containerView, clickableAssetViews, nonClickableAssetViews)
        prebidAd.registerView(containerView, clickableAssetViews.values.toList(), prebidListener)
    }

    override fun untrackView(view: View) {
        prebidAd.unregisterView()
    }

    override fun recordImpression() {
        prebidListener?.onAdImpression()
    }

    override fun handleClick(view: View) {
        prebidListener?.onAdClicked()
    }

    internal companion object {
        /** Downloads the images off the main thread, then hands the mapper to AdMob on it. */
        fun load(
            ad: PrebidNativeAd,
            context: Context,
            callback: MediationAdLoadCallback<UnifiedNativeAdMapper, MediationNativeAdCallback>,
        ) {
            val scale = context.resources.displayMetrics.density.toDouble()
            Thread {
                val image = PrebidImage.download(ad.imageUrl, scale, context)
                val icon = PrebidImage.download(ad.iconUrl, scale, context)
                Handler(Looper.getMainLooper()).post {
                    val mapper = PrebidNativeAdMapper(ad).apply {
                        headline = ad.title
                        body = ad.description
                        callToAction = ad.callToAction
                        advertiser = ad.sponsoredBy
                        images = listOf(image)
                        this.icon = icon
                        overrideClickHandling = true
                        overrideImpressionRecording = false
                    }
                    mapper.prebidListener = SafeNativeListener(callback.onSuccess(mapper))
                }
            }.start()
        }
    }

    private class SafeNativeListener(callback: MediationNativeAdCallback) : PrebidNativeAdEventListener {
        private val ref = WeakReference(callback)

        override fun onAdClicked() {
            ref.get()?.let {
                it.reportAdClicked()
                it.onAdOpened()
            }
        }

        override fun onAdImpression() {
            ref.get()?.let { Handler(Looper.getMainLooper()).post(it::reportAdImpression) }
        }

        override fun onAdExpired() {}
    }

    private class PrebidImage(private val url: String, private val drawable: Drawable, private val scale: Double) : NativeAd.Image() {
        override fun getDrawable(): Drawable = drawable
        override fun getUri(): Uri = Uri.parse(url)
        override fun getScale(): Double = scale

        companion object {
            fun download(url: String, scale: Double, context: Context): PrebidImage {
                val drawable = runCatching {
                    val connection = URL(url).openConnection() as HttpURLConnection
                    try {
                        connection.inputStream.use { BitmapFactory.decodeStream(it) }
                    } finally {
                        connection.disconnect()
                    }
                }.getOrNull()?.let { BitmapDrawable(context.resources, it) as Drawable } ?: ShapeDrawable(RectShape())
                return PrebidImage(url, drawable, scale)
            }
        }
    }
}
