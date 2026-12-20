package org.prebid.mobile

// The public classes live in the packages of prebid-mobile-android (`org.prebid.mobile.api.data`,
// `api.mediation`, `api.original`, `api.rendering`...), so Android code written for it keeps its imports. These
// aliases keep the shorter `org.prebid.mobile.X` names working in Kotlin too. Swift sees neither: its names have no
// package.

public typealias AdUnitFormat = org.prebid.mobile.api.data.AdUnitFormat
public typealias InitializationStatus = org.prebid.mobile.api.data.InitializationStatus
public typealias Position = org.prebid.mobile.api.data.Position
public typealias BidInfo = org.prebid.mobile.api.data.BidInfo
public typealias OnFetchDemandResult = org.prebid.mobile.api.original.OnFetchDemandResult
public typealias PrebidAdUnit = org.prebid.mobile.api.original.PrebidAdUnit
public typealias PrebidRequest = org.prebid.mobile.api.original.PrebidRequest
public typealias ExtendedIdProvider = org.prebid.mobile.api.eid.ExtendedIdProvider
public typealias PrebidMediationDelegate = org.prebid.mobile.api.mediation.PrebidMediationDelegate
public typealias MediationBaseAdUnit = org.prebid.mobile.api.mediation.MediationBaseAdUnit
public typealias MediationBannerAdUnit = org.prebid.mobile.api.mediation.MediationBannerAdUnit
public typealias MediationInterstitialAdUnit = org.prebid.mobile.api.mediation.MediationInterstitialAdUnit
public typealias MediationRewardedAdUnit = org.prebid.mobile.api.mediation.MediationRewardedAdUnit
public typealias MediationBid = org.prebid.mobile.api.mediation.MediationBid
public typealias MediationError = org.prebid.mobile.api.mediation.MediationError
public typealias MediationBidResult = org.prebid.mobile.api.mediation.MediationBidResult
public typealias PrebidMediation = org.prebid.mobile.api.mediation.PrebidMediation
public typealias PrebidMobilePluginRenderer = org.prebid.mobile.api.rendering.pluginrenderer.PrebidMobilePluginRenderer
public typealias PrebidMobilePluginRegister = org.prebid.mobile.api.rendering.pluginrenderer.PrebidMobilePluginRegister
public typealias PluginAdUnit = org.prebid.mobile.api.rendering.pluginrenderer.PluginAdUnit
public typealias PluginBid = org.prebid.mobile.api.rendering.pluginrenderer.PluginBid
public typealias PluginInterstitialListener = org.prebid.mobile.api.rendering.pluginrenderer.PluginInterstitialListener
public typealias PluginInterstitialController = org.prebid.mobile.api.rendering.pluginrenderer.PluginInterstitialController
public typealias PluginEventListener = org.prebid.mobile.api.rendering.pluginrenderer.PluginEventListener
public typealias PluginEventSupport = org.prebid.mobile.api.rendering.pluginrenderer.PluginEventSupport
public typealias FetchDemandResult = org.prebid.mobile.api.data.FetchDemandResult
public typealias VideoPlacementType = org.prebid.mobile.api.data.VideoPlacementType
public typealias OnFetchCompleteListener = org.prebid.mobile.api.mediation.listeners.OnFetchCompleteListener
public typealias MediationBaseFullScreenAdUnit = org.prebid.mobile.api.mediation.MediationBaseFullScreenAdUnit
public typealias AdViewUtils = org.prebid.mobile.addendum.AdViewUtils
public typealias PbFindSizeError = org.prebid.mobile.addendum.PbFindSizeError
public typealias PluginCapability<P> = org.prebid.mobile.api.plugin.PluginCapability<P>
public typealias PluginRegistry<P> = org.prebid.mobile.api.plugin.PluginRegistry<P>
public typealias PrebidPluginInfo = org.prebid.mobile.api.plugin.PrebidPluginInfo
public typealias MediationNativeAdUnit = org.prebid.mobile.api.mediation.MediationNativeAdUnit
public typealias BannerView = org.prebid.mobile.api.rendering.BannerView
public typealias RewardedAdUnit = org.prebid.mobile.api.rendering.RewardedAdUnit
public typealias InterstitialRenderingAdUnit = org.prebid.mobile.api.rendering.InterstitialRenderingAdUnit
public typealias RenderingAds = org.prebid.mobile.api.rendering.RenderingAds
