package org.prebid.mobile.admob

import android.content.Context
import android.os.Bundle
import android.view.View
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.VersionInfo
import com.google.android.gms.ads.mediation.Adapter
import com.google.android.gms.ads.mediation.InitializationCompleteCallback
import com.google.android.gms.ads.mediation.MediationAdConfiguration
import com.google.android.gms.ads.mediation.MediationAdLoadCallback
import com.google.android.gms.ads.mediation.MediationBannerAd
import com.google.android.gms.ads.mediation.MediationBannerAdCallback
import com.google.android.gms.ads.mediation.MediationBannerAdConfiguration
import com.google.android.gms.ads.mediation.MediationConfiguration
import com.google.android.gms.ads.mediation.MediationInterstitialAd
import com.google.android.gms.ads.mediation.MediationInterstitialAdCallback
import com.google.android.gms.ads.mediation.MediationInterstitialAdConfiguration
import com.google.android.gms.ads.mediation.MediationRewardedAd
import com.google.android.gms.ads.mediation.MediationRewardedAdCallback
import com.google.android.gms.ads.mediation.MediationRewardedAdConfiguration
import org.prebid.mobile.BannerView
import org.prebid.mobile.BannerViewListener
import org.prebid.mobile.InterstitialAdUnitListener
import org.prebid.mobile.InterstitialRenderingAdUnit
import org.prebid.mobile.MediationBid
import org.prebid.mobile.MediationError
import org.prebid.mobile.PrebidAdError
import org.prebid.mobile.PrebidMediation
import org.prebid.mobile.PrebidMediationDelegate
import org.prebid.mobile.PrebidMobile
import org.prebid.mobile.Reward
import org.prebid.mobile.RewardedAdUnit
import org.prebid.mobile.RewardedAdUnitListener
import java.lang.ref.WeakReference

private const val ERROR_DOMAIN = "org.prebid.mobile.admob"

/** Android `AdErrors`: the same codes. */
private fun adError(code: Int, message: String) = AdError(code, message, ERROR_DOMAIN)

private fun MediationError.toAdError(responseId: String?) = when (this) {
    MediationError.EMPTY_RESPONSE_ID -> adError(1, "Response id is null")
    MediationError.PARAMETERS_DO_NOT_MATCH -> adError(2, "Parameters are different")
    MediationError.NO_RESPONSE -> adError(3, "There's no response for the current response id: $responseId")
}

private fun failedToLoad(error: PrebidAdError) = adError(4, "Failed to load ad: ${error.message}")

/**
 * Base of the Prebid adapters AdMob calls for the Prebid line items of a mediation group (custom event class
 * `org.prebid.mobile.admob.PrebidBannerAdapter`… with the bid's keywords as the JSON `parameter`).
 */
public abstract class PrebidBaseAdapter : Adapter() {
    override fun initialize(context: Context, callback: InitializationCompleteCallback, configurations: List<MediationConfiguration>) {
        if (PrebidMobile.isSdkInitialized) callback.onInitializationSucceeded()
        else callback.onInitializationFailed("Please initialize Prebid Mobile SDK")
    }

    override fun getVersionInfo(): VersionInfo = prebidVersion()
    override fun getSDKVersionInfo(): VersionInfo = prebidVersion()

    private fun prebidVersion(): VersionInfo {
        val parts = PrebidMobile.sdkVersion.split(".").mapNotNull { it.toIntOrNull() }
        return if (parts.size >= 3) VersionInfo(parts[0], parts[1], parts[2]) else VersionInfo(0, 0, 0)
    }

    /** The bid the mediation ad unit left under the request's response id, if the line item's parameters match it. */
    internal fun takeBid(configuration: MediationAdConfiguration, extraKey: String, onFailure: (AdError) -> Unit): MediationBid? {
        val responseId = configuration.mediationExtras.getString(extraKey)
        val serverParameters = PrebidMediation.parseServerParameters(
            configuration.serverParameters.getString(MediationConfiguration.CUSTOM_EVENT_SERVER_PARAMETER_FIELD),
        )
        val result = PrebidMediation.takeBid(responseId, serverParameters)
        result.error?.let { onFailure(it.toAdError(responseId)) }
        return result.bid
    }
}

public class PrebidBannerAdapter : PrebidBaseAdapter() {
    private var bannerView: BannerView? = null
    private var callback: MediationBannerAdCallback? = null

    override fun loadBannerAd(
        configuration: MediationBannerAdConfiguration,
        loadCallback: MediationAdLoadCallback<MediationBannerAd, MediationBannerAdCallback>,
    ) {
        val bid = takeBid(configuration, EXTRA_RESPONSE_ID, loadCallback::onFailure) ?: return
        val view = BannerView(configuration.context, bid)
        bannerView = view
        view.listener = object : BannerViewListener {
            override fun onAdLoaded() {
                callback = loadCallback.onSuccess(MediationBannerAd { view })
            }
            override fun onAdDisplayed() { callback?.reportAdImpression() }
            override fun onAdFailed(error: PrebidAdError) = loadCallback.onFailure(failedToLoad(error))
            override fun onAdClicked() {
                callback?.onAdOpened()
                callback?.reportAdClicked()
            }
            override fun onAdClosed() { callback?.onAdClosed() }
        }
        view.loadAd()
    }

    public companion object {
        /** Key of the response id in the network extras `Bundle` of the AdMob request. */
        public const val EXTRA_RESPONSE_ID: String = "PrebidBannerAdapterExtraId"
    }
}

public class PrebidInterstitialAdapter : PrebidBaseAdapter() {
    private var adUnit: InterstitialRenderingAdUnit? = null
    private var callback: MediationInterstitialAdCallback? = null

    override fun loadInterstitialAd(
        configuration: MediationInterstitialAdConfiguration,
        loadCallback: MediationAdLoadCallback<MediationInterstitialAd, MediationInterstitialAdCallback>,
    ) {
        val bid = takeBid(configuration, EXTRA_RESPONSE_ID, loadCallback::onFailure) ?: return
        val unit = InterstitialRenderingAdUnit(configuration.context, bid)
        adUnit = unit
        unit.listener = object : InterstitialAdUnitListener {
            override fun onAdLoaded() {
                callback = loadCallback.onSuccess(MediationInterstitialAd { unit.show() })
            }
            override fun onAdDisplayed() {
                callback?.reportAdImpression()
                callback?.onAdOpened()
            }
            override fun onAdFailed(error: PrebidAdError) {
                val loaded = callback
                if (loaded == null) loadCallback.onFailure(failedToLoad(error)) else loaded.onAdFailedToShow(failedToLoad(error))
            }
            override fun onAdClicked() { callback?.reportAdClicked() }
            override fun onAdClosed() { callback?.onAdClosed() }
        }
        unit.loadAd()
    }

    public companion object {
        public const val EXTRA_RESPONSE_ID: String = "PrebidInterstitialAdapterExtraId"
    }
}

public class PrebidRewardedAdapter : PrebidBaseAdapter() {
    private var adUnit: RewardedAdUnit? = null
    private var callback: MediationRewardedAdCallback? = null

    override fun loadRewardedAd(
        configuration: MediationRewardedAdConfiguration,
        loadCallback: MediationAdLoadCallback<MediationRewardedAd, MediationRewardedAdCallback>,
    ) {
        val bid = takeBid(configuration, EXTRA_RESPONSE_ID, loadCallback::onFailure) ?: return
        val unit = RewardedAdUnit(configuration.context, bid)
        adUnit = unit
        unit.listener = object : RewardedAdUnitListener {
            override fun onAdLoaded() {
                callback = loadCallback.onSuccess(MediationRewardedAd { unit.show() })
            }
            override fun onAdDisplayed() {
                callback?.reportAdImpression()
                callback?.onAdOpened()
                callback?.onVideoStart()
            }
            override fun onAdFailed(error: PrebidAdError) {
                val loaded = callback
                if (loaded == null) loadCallback.onFailure(failedToLoad(error)) else loaded.onAdFailedToShow(failedToLoad(error))
            }
            override fun onAdClicked() { callback?.reportAdClicked() }
            override fun onAdClosed() {
                callback?.onVideoComplete()
                callback?.onAdClosed()
            }
            override fun onUserEarnedReward(reward: Reward?) { callback?.onUserEarnedReward() }
        }
        unit.loadAd()
    }

    public companion object {
        public const val EXTRA_RESPONSE_ID: String = "PrebidRewardedAdapterExtraId"
    }
}

/**
 * The [PrebidMediationDelegate] of a `MediationBannerAdUnit` for an AdMob `AdView`:
 * `AdRequest.Builder().addNetworkExtrasBundle(PrebidBannerAdapter::class.java, extras)`.
 */
public class AdMobMediationBannerUtils(private val extras: Bundle, adView: AdView?) : PrebidMediationDelegate {
    private val adView = WeakReference(adView)

    override fun setResponseToLocalExtras(responseId: String, keywords: Map<String, String>) {
        extras.putString(PrebidBannerAdapter.EXTRA_RESPONSE_ID, responseId)
    }

    override fun handleKeywordsUpdate(keywords: Map<String, String>) {}

    override fun canPerformRefresh(): Boolean = adView.get()?.let(PrebidMediation::isOnScreen) ?: false
}

/** The [PrebidMediationDelegate] of a `MediationInterstitialAdUnit`: the request's network extras for [PrebidInterstitialAdapter]. */
public class AdMobMediationInterstitialUtils(private val extras: Bundle) : PrebidMediationDelegate {
    override fun setResponseToLocalExtras(responseId: String, keywords: Map<String, String>) {
        extras.putString(PrebidInterstitialAdapter.EXTRA_RESPONSE_ID, responseId)
    }

    override fun handleKeywordsUpdate(keywords: Map<String, String>) {}
    override fun canPerformRefresh(): Boolean = false
}

/** The [PrebidMediationDelegate] of a `MediationRewardedAdUnit`: the request's network extras for [PrebidRewardedAdapter]. */
public class AdMobMediationRewardedUtils(private val extras: Bundle) : PrebidMediationDelegate {
    override fun setResponseToLocalExtras(responseId: String, keywords: Map<String, String>) {
        extras.putString(PrebidRewardedAdapter.EXTRA_RESPONSE_ID, responseId)
    }

    override fun handleKeywordsUpdate(keywords: Map<String, String>) {}
    override fun canPerformRefresh(): Boolean = false
}
