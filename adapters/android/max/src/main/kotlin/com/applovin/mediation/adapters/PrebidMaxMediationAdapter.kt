package com.applovin.mediation.adapters

import android.app.Activity
import android.os.Bundle
import com.applovin.mediation.MaxAdFormat
import com.applovin.mediation.MaxReward
import com.applovin.mediation.adapter.MaxAdViewAdapter
import com.applovin.mediation.adapter.MaxAdapter
import com.applovin.mediation.adapter.MaxAdapterError
import com.applovin.mediation.adapter.MaxInterstitialAdapter
import com.applovin.mediation.adapter.MaxNativeAdAdapter
import com.applovin.mediation.adapter.listeners.MaxNativeAdAdapterListener
import com.applovin.mediation.nativeAds.MaxNativeAd
import com.applovin.mediation.nativeAds.MaxNativeAdView
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ImageView
import org.prebid.mobile.PrebidNativeAd
import org.prebid.mobile.PrebidNativeAdEventListener
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import com.applovin.mediation.adapter.MaxRewardedAdapter
import com.applovin.mediation.adapter.listeners.MaxAdViewAdapterListener
import com.applovin.mediation.adapter.listeners.MaxInterstitialAdapterListener
import com.applovin.mediation.adapter.listeners.MaxRewardedAdapterListener
import com.applovin.mediation.adapter.parameters.MaxAdapterInitializationParameters
import com.applovin.mediation.adapter.parameters.MaxAdapterResponseParameters
import com.applovin.sdk.AppLovinSdk
import org.prebid.mobile.BannerView
import org.prebid.mobile.BannerViewListener
import org.prebid.mobile.InterstitialAdUnitListener
import org.prebid.mobile.InterstitialRenderingAdUnit
import org.prebid.mobile.MediationBid
import org.prebid.mobile.MediationError
import org.prebid.mobile.PrebidAdError
import org.prebid.mobile.PrebidMediation
import org.prebid.mobile.PrebidMobile
import org.prebid.mobile.Reward
import org.prebid.mobile.RewardedAdUnit
import org.prebid.mobile.RewardedAdUnitListener
import org.prebid.mobile.TargetingParams

/**
 * The adapter MAX calls for the Prebid network of a mediation group (custom network class
 * `com.applovin.mediation.adapters.PrebidMaxMediationAdapter`, with the bid's keywords as its custom parameters).
 * Native ads come from a `MediationNativeAdUnit` made with the `MaxNativeAdLoader`.
 */
public class PrebidMaxMediationAdapter(sdk: AppLovinSdk) :
    MediationAdapterBase(sdk), MaxAdViewAdapter, MaxInterstitialAdapter, MaxRewardedAdapter, MaxNativeAdAdapter {

    private var bannerView: BannerView? = null
    private var interstitial: InterstitialRenderingAdUnit? = null
    private var rewarded: RewardedAdUnit? = null

    override fun initialize(parameters: MaxAdapterInitializationParameters?, activity: Activity?, listener: MaxAdapter.OnCompletionListener) {
        parameters?.isAgeRestrictedUser?.let { TargetingParams.subjectToCOPPA = it }
        if (PrebidMobile.isSdkInitialized) listener.onCompletion(MaxAdapter.InitializationStatus.INITIALIZED_SUCCESS, null)
        else listener.onCompletion(MaxAdapter.InitializationStatus.INITIALIZED_FAILURE, "Please initialize Prebid Mobile SDK")
    }

    override fun getSdkVersion(): String = PrebidMobile.sdkVersion
    override fun getAdapterVersion(): String = PrebidMobile.sdkVersion

    override fun onDestroy() {
        bannerView?.destroy()
        interstitial?.destroy()
        rewarded?.destroy()
        bannerView = null
        interstitial = null
        rewarded = null
    }

    /** The bid the mediation ad unit left under the response id of the MAX request, if its keywords match the network's. */
    private fun takeBid(parameters: MaxAdapterResponseParameters?, onError: (MaxAdapterError) -> Unit): MediationBid? {
        val extras = parameters?.localExtraParameters
        val custom = parameters?.customParameters
        if (extras == null || custom == null) {
            onError(MaxAdapterError(1001, "Parameters are empty!"))
            return null
        }
        val responseId = extras[EXTRA_RESPONSE_ID] as? String
        val result = PrebidMediation.takeBid(responseId, custom.toStrings())
        result.error?.let {
            onError(
                when (it) {
                    MediationError.EMPTY_RESPONSE_ID -> MaxAdapterError(1002, "Response id is null")
                    MediationError.PARAMETERS_DO_NOT_MATCH -> MaxAdapterError(1003, "Parameters don't match")
                    MediationError.NO_RESPONSE -> MaxAdapterError(1004, "There's no response for id: $responseId")
                },
            )
        }
        return result.bid
    }

    override fun loadAdViewAd(parameters: MaxAdapterResponseParameters?, format: MaxAdFormat, activity: Activity, listener: MaxAdViewAdapterListener) {
        if (format != MaxAdFormat.BANNER && format != MaxAdFormat.MREC) {
            listener.onAdViewAdLoadFailed(MaxAdapterError(1005, "Unknown type of MAX ad!"))
            return
        }
        val bid = takeBid(parameters, listener::onAdViewAdLoadFailed) ?: return
        activity.runOnUiThread {
            val view = BannerView(activity, bid)
            bannerView = view
            view.listener = object : BannerViewListener {
                override fun onAdLoaded() = listener.onAdViewAdLoaded(view)
                override fun onAdDisplayed() = listener.onAdViewAdDisplayed()
                override fun onAdFailed(error: PrebidAdError) = listener.onAdViewAdLoadFailed(MaxAdapterError(2001, "Ad failed: ${error.message}"))
                override fun onAdClicked() {
                    listener.onAdViewAdClicked()
                    listener.onAdViewAdExpanded()
                }
                override fun onAdClosed() {
                    listener.onAdViewAdCollapsed()
                    listener.onAdViewAdHidden()
                }
            }
            view.loadAd()
        }
    }

    override fun loadInterstitialAd(parameters: MaxAdapterResponseParameters?, activity: Activity, listener: MaxInterstitialAdapterListener) {
        val bid = takeBid(parameters, listener::onInterstitialAdLoadFailed) ?: return
        activity.runOnUiThread {
            val unit = InterstitialRenderingAdUnit(activity, bid)
            interstitial = unit
            var loaded = false
            unit.listener = object : InterstitialAdUnitListener {
                override fun onAdLoaded() {
                    loaded = true
                    listener.onInterstitialAdLoaded()
                }
                override fun onAdDisplayed() = listener.onInterstitialAdDisplayed()
                override fun onAdFailed(error: PrebidAdError) {
                    val maxError = MaxAdapterError(2002, "Ad failed: ${error.message}")
                    if (loaded) listener.onInterstitialAdDisplayFailed(maxError) else listener.onInterstitialAdLoadFailed(maxError)
                }
                override fun onAdClicked() = listener.onInterstitialAdClicked()
                override fun onAdClosed() = listener.onInterstitialAdHidden()
            }
            unit.loadAd()
        }
    }

    override fun showInterstitialAd(parameters: MaxAdapterResponseParameters?, activity: Activity, listener: MaxInterstitialAdapterListener) {
        val unit = interstitial
        if (unit == null || !unit.isLoaded) {
            listener.onInterstitialAdDisplayFailed(MaxAdapterError(2003, "Ad is not loaded"))
            return
        }
        activity.runOnUiThread { unit.show() }
    }

    override fun loadRewardedAd(parameters: MaxAdapterResponseParameters?, activity: Activity, listener: MaxRewardedAdapterListener) {
        val bid = takeBid(parameters, listener::onRewardedAdLoadFailed) ?: return
        activity.runOnUiThread {
            val unit = RewardedAdUnit(activity, bid)
            rewarded = unit
            var loaded = false
            unit.listener = object : RewardedAdUnitListener {
                override fun onAdLoaded() {
                    loaded = true
                    listener.onRewardedAdLoaded()
                }
                override fun onAdDisplayed() = listener.onRewardedAdDisplayed()
                override fun onAdFailed(error: PrebidAdError) {
                    val maxError = MaxAdapterError(2002, "Ad failed: ${error.message}")
                    if (loaded) listener.onRewardedAdDisplayFailed(maxError) else listener.onRewardedAdLoadFailed(maxError)
                }
                override fun onAdClicked() = listener.onRewardedAdClicked()
                override fun onAdClosed() = listener.onRewardedAdHidden()
                override fun onUserEarnedReward(reward: Reward?) {
                    listener.onUserRewarded(object : MaxReward {
                        override fun getLabel(): String = reward?.type ?: ""
                        override fun getAmount(): Int = reward?.count ?: 0
                    })
                }
            }
            unit.loadAd()
        }
    }

    override fun showRewardedAd(parameters: MaxAdapterResponseParameters?, activity: Activity, listener: MaxRewardedAdapterListener) {
        val unit = rewarded
        if (unit == null || !unit.isLoaded) {
            listener.onRewardedAdDisplayFailed(MaxAdapterError(2003, "Ad is not loaded"))
            return
        }
        activity.runOnUiThread { unit.show() }
    }

    override fun loadNativeAd(parameters: MaxAdapterResponseParameters?, activity: Activity, listener: MaxNativeAdAdapterListener) {
        val extras = parameters?.localExtraParameters
        val custom = parameters?.customParameters
        if (extras == null || custom == null) return listener.onNativeAdLoadFailed(MaxAdapterError(1001, "Parameters are empty!"))
        val cacheId = extras[EXTRA_RESPONSE_ID] as? String
            ?: return listener.onNativeAdLoadFailed(MaxAdapterError(1002, "Response id is null"))
        @Suppress("UNCHECKED_CAST")
        val keywords = (extras[EXTRA_KEYWORDS_ID] as? Map<String, String>)
            ?: return listener.onNativeAdLoadFailed(MaxAdapterError(1005, "Keywords are null"))
        if (!PrebidMediation.parametersMatch(custom.toStrings(), keywords)) {
            return listener.onNativeAdLoadFailed(MaxAdapterError(1006, "Parameters don't match"))
        }
        val ad = PrebidMediation.nativeAd(cacheId)
            ?: return listener.onNativeAdLoadFailed(MaxAdapterError(1007, "Can't get prebid native ad"))
        // Images are downloaded off the main thread; MAX gets the ad on it.
        Thread {
            val image = download(ad.imageUrl)
            val icon = download(ad.iconUrl)
            Handler(Looper.getMainLooper()).post {
                val builder = MaxNativeAd.Builder()
                    .setAdFormat(MaxAdFormat.NATIVE)
                    .setTitle(ad.title)
                    .setAdvertiser(ad.sponsoredBy)
                    .setBody(ad.description)
                    .setCallToAction(ad.callToAction)
                image?.let { builder.setMediaView(ImageView(activity).apply { setImageBitmap(it) }) }
                icon?.let { builder.setIcon(MaxNativeAd.MaxNativeAdImage(BitmapDrawable(activity.resources, it))) }
                listener.onNativeAdLoaded(PrebidMaxNativeAd(builder, ad, listener), Bundle())
            }
        }.start()
    }

    private fun download(url: String) = runCatching {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.inputStream.use { BitmapFactory.decodeStream(it) }
        } finally {
            connection.disconnect()
        }
    }.getOrNull()

    /** A MAX native ad whose views Prebid tracks: impressions and clicks go to the native bid's trackers. */
    private class PrebidMaxNativeAd(
        builder: Builder,
        private val prebidAd: PrebidNativeAd,
        listener: MaxNativeAdAdapterListener,
    ) : MaxNativeAd(builder) {
        private val listenerRef = WeakReference(listener)

        override fun prepareViewForInteraction(maxView: MaxNativeAdView) {
            super.prepareViewForInteraction(maxView)
            val views = listOfNotNull<View>(
                maxView.advertiserTextView, maxView.bodyTextView, maxView.titleTextView, maxView.mainView,
                maxView.iconImageView, maxView.callToActionButton, maxView.mediaContentViewGroup,
            )
            prebidAd.registerView(maxView, views, object : PrebidNativeAdEventListener {
                override fun onAdClicked() { listenerRef.get()?.onNativeAdClicked() }
                override fun onAdImpression() { listenerRef.get()?.onNativeAdDisplayed(Bundle()) }
                override fun onAdExpired() {}
            })
        }
    }

    public companion object {
        /** Local extra parameter of the MAX ad that holds the response id: set by the `MaxMediation…Utils` delegates. */
        public const val EXTRA_RESPONSE_ID: String = "PrebidMaxMediationAdapterExtraResponseId"
        public const val EXTRA_KEYWORDS_ID: String = "PrebidMaxMediationAdapterExtraKeywordsId"

        @Suppress("DEPRECATION")
        private fun Bundle.toStrings(): Map<String, String> =
            keySet().mapNotNull { key -> get(key)?.let { key to it.toString() } }.toMap()
    }
}
