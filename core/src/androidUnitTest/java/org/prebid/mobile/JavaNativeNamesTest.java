package org.prebid.mobile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Collections;
import org.junit.Before;
import org.junit.Test;

/** Java written for prebid-mobile-android: static calls on PrebidMobile and TargetingParams, setters on ad units. */
public class JavaNativeNamesTest {
    @Before
    public void setUp() {
        FakesKt.setUpSdk();
    }

    @Test
    public void staticCallsCompileAndSetTheSettings() {
        PrebidMobile.setPrebidServerAccountId("0689a263-318d-448b-a3d4-b02e8a709d9d");
        PrebidMobile.setTimeoutMillis(3_000);
        PrebidMobile.setShareGeoLocation(true);
        PrebidMobile.setPbsDebug(true);
        PrebidMobile.setDisableStatusCheck(true);
        PrebidMobile.setIncludeWinnersFlag(true);
        PrebidMobile.setStoredAuctionResponse("response-prebid-banner-320-50");
        PrebidMobile.addStoredBidResponse("appnexus", "221144");
        PrebidMobile.initializeSdk(null, "https://prebid-server-test-j.prebid.org/openrtb2/auction", null);

        assertEquals("0689a263-318d-448b-a3d4-b02e8a709d9d", PrebidMobile.getPrebidServerAccountId());
        assertEquals("https://prebid-server-test-j.prebid.org/openrtb2/auction", PrebidMobile.getPrebidServerHost());
        assertEquals(3_000, PrebidMobile.getTimeoutMillis());
        assertTrue(PrebidMobile.getShareGeoLocation() && PrebidMobile.getIncludeWinnersFlag());
        assertEquals(30_000, PrebidMobile.AUTO_REFRESH_DELAY_MIN);

        TargetingParams.setSubjectToGDPR(true);
        TargetingParams.setGdprConsentString("BOMyQRvOMyQRvABABBAAABAAAAAAEA");
        TargetingParams.addUserKeyword("news");
        TargetingParams.addExtData("category", "sports");
        TargetingParams.addExternalUserId(new ExternalUserId("adserver.org",
            Collections.singletonList(new ExternalUserId.UniqueId("111111", 1))));
        assertEquals(Boolean.TRUE, TargetingParams.getSubjectToGDPR());
        assertEquals(Collections.singleton("news"), TargetingParams.getUserKeywordsSet());
        assertEquals(1, TargetingParams.getExternalUserIds().size());
    }

    @Test
    public void adUnitSettersCompile() {
        NativeAdUnit nativeAdUnit = new NativeAdUnit("native");
        nativeAdUnit.setContextType(NativeParameters.ContextType.SOCIAL_CENTRIC);
        nativeAdUnit.setPlacementType(NativeParameters.PlacementType.CONTENT_FEED);
        nativeAdUnit.setPlacementCount(1);
        NativeTitleAsset title = new NativeTitleAsset();
        title.setLength(90);
        title.setRequired(true);
        nativeAdUnit.addAsset(title);
        assertTrue(title.isRequired());

        BannerAdUnit banner = new BannerAdUnit("prebid-demo-banner-320-50", 320, 50);
        banner.addAdditionalSize(300, 250);
        banner.setAutoRefreshInterval(30);
        NativeImageAsset image = new NativeImageAsset(20, 20);
        image.setImageType(NativeImageAsset.ImageType.ICON);
        image.addMime("image/png");
        nativeAdUnit.addAsset(image);
        VideoParameters video = new VideoParameters(Collections.singletonList("video/mp4"));
        video.setMaxDuration(30);
        banner.setVideoParameters(video);

        InterstitialAdUnit interstitial = new InterstitialAdUnit("interstitial");
        interstitial.setMinSizePercentage(50, 70);
        interstitial.fetchDemandBidInfo(bidInfo -> { });
        interstitial.stopAutoRefresh();

        assertEquals(2, nativeAdUnit.getNativeParameters().getAssets().size());
        assertEquals(2, banner.getSizes().size());
    }

    /** The Java example of website/docs/migration.mdx, as written there (context is null on the JVM). */
    @Test
    public void migrationDocExample() {
        // the callbacks run on the main dispatcher, which a JVM test has to provide
        kotlinx.coroutines.test.TestDispatchers.setMain(kotlinx.coroutines.Dispatchers.INSTANCE,
                kotlinx.coroutines.test.TestCoroutineDispatchersKt.UnconfinedTestDispatcher(null, null));
        try {
            runMigrationDocExample();
        } finally {
            kotlinx.coroutines.test.TestDispatchers.resetMain(kotlinx.coroutines.Dispatchers.INSTANCE);
        }
    }

    private void runMigrationDocExample() {
        android.content.Context context = null;
        java.util.HashMap<String, String> request = new java.util.HashMap<>();

        PrebidMobile.setPrebidServerAccountId("0689a263-318d-448b-a3d4-b02e8a709d9d");
        PrebidMobile.initializeSdk(context, "https://prebid-server-test-j.prebid.org/openrtb2/auction", status -> {});
        TargetingParams.setSubjectToGDPR(true);
        TargetingParams.addExternalUserId(new ExternalUserId("adserver.org", Collections.singletonList(new ExternalUserId.UniqueId("111", 1))));

        BannerAdUnit adUnit = new BannerAdUnit("prebid-demo-banner-320-50", 320, 50);
        adUnit.setAutoRefreshInterval(30);
        adUnit.fetchDemand(request, resultCode -> {});

        assertEquals("https://prebid-server-test-j.prebid.org/openrtb2/auction", PrebidMobile.getPrebidServerHost());
        assertEquals(Boolean.TRUE, TargetingParams.getSubjectToGDPR());
    }

    /** prebid-mobile-android's ExtendedIdProvider, written in Java: getProviderInfo() and List<ExtendedId>. */
    static final class JavaIdProvider implements org.prebid.mobile.api.eid.ExtendedIdProvider {
        @Override
        public Info getProviderInfo() {
            return new Info("java-provider", "2.0");
        }

        @Override
        public java.util.List<org.prebid.mobile.api.eid.ExtendedId> getExtendedIds() {
            return Collections.singletonList(
                new ExternalUserId("java.example", Collections.singletonList(new ExternalUserId.UniqueId("j", 1))));
        }
    }

    @Test
    public void nativeShapedApisCompile() {
        JavaIdProvider provider = new JavaIdProvider();
        TargetingParams.registerExtendedIdProvider(provider);
        boolean found = false;
        for (org.prebid.mobile.api.eid.ExtendedId id : TargetingParams.getExtendedIds()) {
            found |= id.getSource().equals("java.example");
        }
        assertTrue(found);
        TargetingParams.unregisterExtendedIdProvider(provider);

        VideoParameters video = new VideoParameters(Collections.singletonList("video/mp4"));
        video.setApi(java.util.Arrays.asList(Signals.Api.VPAID_1, new Signals.Api(7)));
        video.setProtocols(Collections.singletonList(new Signals.Protocols(11)));
        assertEquals(Signals.Api.OMID_1, video.getApi().get(1));
        assertEquals(11, video.getProtocols().get(0).getValue());
        assertEquals("25.5.0", PrebidMobile.TESTED_GOOGLE_SDK_VERSION);
        assertEquals("1.2.1", PrebidMobile.TESTED_GOOGLE_NEXT_GEN_SDK_VERSION);
        PrebidMobile.checkGoogleMobileAdsNextGenCompatibility("1.2.1");
    }
}
