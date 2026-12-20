@file:OptIn(ExperimentalForeignApi::class)

package org.prebid.mobile.internal.skadn

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import org.prebid.mobile.internal.IosViewInspector
import org.prebid.mobile.internal.PrebidLog
import platform.Foundation.NSNumber
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSUUID
import platform.StoreKit.SKAdImpression
import platform.StoreKit.SKAdNetwork
import platform.StoreKit.SKOverlay
import platform.StoreKit.SKOverlayAppConfiguration
import platform.StoreKit.SKOverlayPositionBottom
import platform.StoreKit.SKOverlayPositionBottomRaised
import platform.StoreKit.SKStoreProductParameterAdNetworkAttributionSignature
import platform.StoreKit.SKStoreProductParameterAdNetworkCampaignIdentifier
import platform.StoreKit.SKStoreProductParameterAdNetworkIdentifier
import platform.StoreKit.SKStoreProductParameterAdNetworkNonce
import platform.StoreKit.SKStoreProductParameterAdNetworkSourceAppStoreIdentifier
import platform.StoreKit.SKStoreProductParameterAdNetworkSourceIdentifier
import platform.StoreKit.SKStoreProductParameterAdNetworkTimestamp
import platform.StoreKit.SKStoreProductParameterAdNetworkVersion
import platform.StoreKit.SKStoreProductParameterITunesItemIdentifier
import platform.StoreKit.SKStoreProductViewController
import platform.UIKit.UIView
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.UIKit.UIWindowScene

private const val TAG = "SKAdNetwork"

private fun osAtLeast(major: Long, minor: Long): Boolean =
    NSProcessInfo.processInfo.operatingSystemVersion.useContents {
        majorVersion > major || (majorVersion == major && minorVersion >= minor)
    }

private fun Long.number() = NSNumber(longLong = this)

/** [StoreKitBridge] with StoreKit, like iOS `SkadnEventTracker`, `SKStoreProductViewControllerPresenter` and `SKOverlayManager`. */
internal object IosStoreKit : StoreKitBridge {
    override fun startImpression(signature: SkadnSignature): Any? {
        if (!osAtLeast(14, 5)) return null
        val impression = SKAdImpression().apply {
            sourceAppStoreItemIdentifier = signature.sourceApp.number()
            advertisedAppStoreItemIdentifier = signature.itunesItem.number()
            adNetworkIdentifier = signature.network
            adImpressionIdentifier = signature.nonce
            timestamp = signature.timestamp.number()
            this.signature = signature.signature
            version = signature.version
            signature.campaign?.let { adCampaignIdentifier = it.number() }
            if (osAtLeast(16, 1)) signature.sourceIdentifier?.let { sourceIdentifier = it.number() }
        }
        SKAdNetwork.startImpression(impression) { error ->
            error?.let { PrebidLog.error(TAG, "startImpression: ${it.localizedDescription}") }
        }
        return impression
    }

    override fun endImpression(impression: Any) {
        val skImpression = impression as? SKAdImpression ?: return
        SKAdNetwork.endImpression(skImpression) { error ->
            error?.let { PrebidLog.error(TAG, "endImpression: ${it.localizedDescription}") }
        }
    }

    override fun openProductPage(signature: SkadnSignature): Boolean {
        if (!osAtLeast(14, 5)) return false
        val presenter = IosViewInspector.topViewController() ?: return false
        val nonce = NSUUID(uUIDString = signature.nonce)
        val parameters = buildMap<Any?, Any?> {
            put(SKStoreProductParameterITunesItemIdentifier, signature.itunesItem.number())
            put(SKStoreProductParameterAdNetworkIdentifier, signature.network)
            put(SKStoreProductParameterAdNetworkVersion, signature.version)
            put(SKStoreProductParameterAdNetworkSourceAppStoreIdentifier, signature.sourceApp.number())
            put(SKStoreProductParameterAdNetworkTimestamp, signature.timestamp.number())
            put(SKStoreProductParameterAdNetworkNonce, nonce)
            put(SKStoreProductParameterAdNetworkAttributionSignature, signature.signature)
            signature.campaign?.let { put(SKStoreProductParameterAdNetworkCampaignIdentifier, it.number()) }
            if (osAtLeast(16, 1)) signature.sourceIdentifier?.let { put(SKStoreProductParameterAdNetworkSourceIdentifier, it.number()) }
        }
        val controller = SKStoreProductViewController()
        presenter.presentViewController(controller, animated = true, completion = null)
        controller.loadProductWithParameters(parameters) { _, error ->
            if (error != null) {
                PrebidLog.error(TAG, "Loading the product page failed: ${error.localizedDescription}")
                // Unlike the native SDK, an empty product page doesn't stay over the ad.
                dispatch_async(dispatch_get_main_queue()) {
                    controller.presentingViewController?.dismissViewControllerAnimated(true, completion = null)
                }
            }
        }
        return true
    }

    override fun presentOverlay(itunesItem: String, overlay: SkOverlayInfo, anchorView: Any): Any? {
        if (!osAtLeast(14, 0)) return null
        val scene = (anchorView as? UIView)?.window?.windowScene ?: run {
            PrebidLog.warn(TAG, "SKOverlay couldn't be presented because there is no window scene.")
            return null
        }
        val position = if (overlay.bottomRaised) SKOverlayPositionBottomRaised else SKOverlayPositionBottom
        val configuration = SKOverlayAppConfiguration(appIdentifier = itunesItem, position = position).apply {
            userDismissible = overlay.dismissible
        }
        SKOverlay(configuration = configuration).presentInScene(scene)
        return scene
    }

    override fun dismissOverlay(handle: Any) {
        val scene = handle as? UIWindowScene ?: return
        SKOverlay.dismissOverlayInScene(scene)
    }
}
