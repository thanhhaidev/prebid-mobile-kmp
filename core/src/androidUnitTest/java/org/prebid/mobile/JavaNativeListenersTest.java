package org.prebid.mobile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.prebid.mobile.api.data.FetchDemandResult;
import org.prebid.mobile.api.data.VideoPlacementType;
import org.prebid.mobile.api.exceptions.AdException;
import org.prebid.mobile.api.mediation.listeners.OnFetchCompleteListener;
import org.prebid.mobile.api.rendering.BannerView;
import org.prebid.mobile.api.rendering.InterstitialAdUnit;
import org.prebid.mobile.api.rendering.RewardedAdUnit;
import org.prebid.mobile.api.rendering.listeners.BannerVideoListener;
import org.prebid.mobile.api.rendering.listeners.BannerViewListener;
import org.prebid.mobile.api.rendering.listeners.InterstitialAdUnitListener;
import org.prebid.mobile.api.rendering.listeners.RewardedAdUnitListener;

/** Java written for the prebid-mobile-android 3.5 listeners and data types. */
public class JavaNativeListenersTest {
    @Before
    public void setUp() {
        FakesKt.setUpSdk();
    }

    @Test
    public void nativeListenersNeedNoOnAdExpired() {
        // As in prebid-mobile-android, onAdExpired has a default body.
        BannerViewListener banner = new BannerViewListener() {
            @Override public void onAdLoaded(BannerView bannerView) {}
            @Override public void onAdDisplayed(BannerView bannerView) {}
            @Override public void onAdFailed(BannerView bannerView, AdException exception) {}
            @Override public void onAdClicked(BannerView bannerView) {}
            @Override public void onAdClosed(BannerView bannerView) {}
        };
        BannerVideoListener video = new BannerVideoListener() {
            @Override public void onVideoCompleted(BannerView bannerView) {}
            @Override public void onVideoPaused(BannerView bannerView) {}
            @Override public void onVideoResumed(BannerView bannerView) {}
            @Override public void onVideoUnMuted(BannerView bannerView) {}
            @Override public void onVideoMuted(BannerView bannerView) {}
        };
        InterstitialAdUnitListener interstitial = new InterstitialAdUnitListener() {
            @Override public void onAdLoaded(InterstitialAdUnit adUnit) {}
            @Override public void onAdDisplayed(InterstitialAdUnit adUnit) {}
            @Override public void onAdFailed(InterstitialAdUnit adUnit, AdException exception) {}
            @Override public void onAdClicked(InterstitialAdUnit adUnit) {}
            @Override public void onAdClosed(InterstitialAdUnit adUnit) {}
        };
        RewardedAdUnitListener rewarded = new RewardedAdUnitListener() {
            @Override public void onAdLoaded(RewardedAdUnit adUnit) {}
            @Override public void onAdDisplayed(RewardedAdUnit adUnit) {}
            @Override public void onAdFailed(RewardedAdUnit adUnit, AdException exception) {}
            @Override public void onAdClicked(RewardedAdUnit adUnit) {}
            @Override public void onAdClosed(RewardedAdUnit adUnit) {}
            @Override public void onUserEarnedReward(RewardedAdUnit adUnit, Reward reward) {}
        };
        assertTrue(banner != null && video != null && interstitial != null && rewarded != null);
    }

    @Test
    public void adExceptionFormatsLikeAndroid() {
        AdException exception = new AdException(AdException.SERVER_ERROR, "Timeout");
        assertEquals("Server error: Timeout", exception.getMessage());
        assertEquals("PrebidException: Server error: Timeout", exception.toString());
        assertEquals(new AdException("Server error", "Timeout"), exception);
    }

    @Test
    public void fetchDemandTypesHaveTheStaticCalls() {
        assertEquals(FetchDemandResult.NO_BIDS, FetchDemandResult.fromResultCode(ResultCode.NO_BIDS));
        assertEquals(FetchDemandResult.TIMEOUT, FetchDemandResult.parseErrorMessage("Timeout"));
        assertEquals(VideoPlacementType.IN_ARTICLE, VideoPlacementType.mapToVideoPlacementType(3));
        List<FetchDemandResult> results = new ArrayList<>();
        OnFetchCompleteListener listener = results::add;
        listener.onComplete(FetchDemandResult.SUCCESS);
        assertEquals(1, results.size());
    }

    @Test
    public void dataObjectsAndUtilitiesCompile() {
        ContentObject content = new ContentObject();
        content.setTitle("Pilot");
        content.addCategory("IAB1");
        TargetingParams.setAppContent(content);
        DataObject data = new DataObject();
        data.setId("dp");
        DataObject.SegmentObject segment = new DataObject.SegmentObject();
        segment.setId("seg");
        data.addSegment(segment);
        TargetingParams.addUserData(data);
        assertEquals(1, TargetingParams.getUserData().size());
        TargetingParams.clearUserData();
        assertTrue(TargetingParams.getUserData().isEmpty());

        String id = CacheManager.save("{}", 60L);
        assertTrue(CacheManager.isValid(id));
        CacheManager.setExpiry(id, 0);
        assertFalse(CacheManager.isValid(id));
        assertNull(CacheManager.get("missing"));

        LogUtil.setLogLevel(LogUtil.DEBUG);
        assertEquals(LogUtil.DEBUG, LogUtil.getLogLevel());
        PrebidMobile.setGeoCountryFormat(GeoCountryFormat.ALPHA3);
        assertEquals(GeoCountryFormat.ALPHA3, PrebidMobile.getGeoCountryFormat());
    }
}
