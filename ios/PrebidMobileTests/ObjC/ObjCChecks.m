// Runtime checks of the `PrebidMobile` module as Objective-C sees it (the native SDK's Objective-C names):
// scripts/test_swift_compat.sh compiles this against the module's generated header and runs it from main.swift.

#import "ObjCChecks.h"
#import <UIKit/UIKit.h>
#import "PrebidMobile-Swift.h"

static int checks = 0;

#define CHECK(condition, message) do { \
    checks += 1; \
    if (!(condition)) { printf("FAILED ObjCChecks.m line %d: %s\n", __LINE__, message); exit(1); } \
} while (0)

@interface ObjCEventDelegate : NSObject <PrebidEventDelegate>
@end

@implementation ObjCEventDelegate
- (void)prebidBidRequestDidFinishWithRequestData:(NSData *)requestData responseData:(NSData *)responseData {}
@end

int PBMRunObjCChecks(void) {
    // Class names.
    CHECK([NSStringFromClass(BannerAdUnit.class) isEqualToString:@"BannerAdUnit"], "BannerAdUnit");
    CHECK([NSStringFromClass(Prebid.class) isEqualToString:@"Prebid"], "Prebid");
    CHECK([NSStringFromClass(PBMBidInfo.class) isEqualToString:@"PBMBidInfo"], "PBMBidInfo");

    // Native enums.
    NativeAssetData *data = [[NativeAssetData alloc] initWithType:DataAssetCtatext required:YES];
    CHECK(data.type == DataAssetCtatext, "NativeAssetData initWithType:required: and type");
    CHECK(ResultCodePrebidDemandFetchSuccess == 0 && ResultCodePrebidInvalidRequest == 8002, "ResultCode values");

    // Members whose Swift version replaces a Kotlin one in Objective-C: each must read back what it wrote, without
    // calling itself.
    BannerParameters *banner = [[BannerParameters alloc] init];
    banner.adSizes = @[[NSValue valueWithCGSize:CGSizeMake(300, 250)]];
    CHECK(banner.adSizes.count == 1 && banner.adSizes.firstObject.CGSizeValue.width == 300, "BannerParameters.adSizes");
    VideoParameters *video = [[VideoParameters alloc] initWithMimes:@[@"video/mp4"]];
    video.minDuration = [[SingleContainerInt alloc] initWithIntegerLiteral:5];
    video.maxBitrate = [[SingleContainerInt alloc] initWithIntegerLiteral:1500];
    CHECK(video.minDuration.value == 5 && video.maxBitrate.value == 1500, "VideoParameters SingleContainerInt");
    video.placement = PBPlacement.InBanner;
    CHECK(video.placement.value == 2, "PBPlacement.InBanner");
    ObjCEventDelegate *eventDelegate = [[ObjCEventDelegate alloc] init];
    Prebid.shared.eventDelegate = eventDelegate;
    CHECK(Prebid.shared.eventDelegate == eventDelegate, "Prebid.eventDelegate");
    Prebid.shared.eventDelegate = nil;

    // Original API ad units.
    BannerAdUnit *bannerUnit = [[BannerAdUnit alloc] initWithConfigId:@"config" size:CGSizeMake(320, 50)];
    CHECK([bannerUnit.configId isEqualToString:@"config"], "BannerAdUnit initWithConfigId:size:");
    bannerUnit.bannerParameters = banner;
    CHECK(bannerUnit.bannerParameters.adSizes.firstObject.CGSizeValue.height == 250, "BannerAdUnit.bannerParameters");
    NativeRequest *native = [[NativeRequest alloc] initWithConfigId:@"native"
                                                             assets:@[data]
                                                      eventTrackers:@[]];
    native.context = ContextType.Social;
    CHECK(native.assets.count == 1, "NativeRequest initWithConfigId:assets:eventTrackers:");

    // Rendering and mediation ad units.
    InterstitialRenderingAdUnit *interstitial = [[InterstitialRenderingAdUnit alloc] initWithConfigID:@"interstitial"
                                                                                    minSizePercentage:CGSizeMake(50, 70)
                                                                                         eventHandler:nil];
    CHECK(!interstitial.isReady, "InterstitialRenderingAdUnit initWithConfigID:minSizePercentage:eventHandler:");

    // Targeting and logging.
    Targeting.shared.coppa = @1;
    CHECK(Targeting.shared.coppa.intValue == 1, "Targeting.coppa");
    Targeting.shared.coppa = nil;
    [PBMLog info:@"Objective-C checks" filename:@(__FILE__) line:__LINE__ function:@(__PRETTY_FUNCTION__)];

    return checks;
}
