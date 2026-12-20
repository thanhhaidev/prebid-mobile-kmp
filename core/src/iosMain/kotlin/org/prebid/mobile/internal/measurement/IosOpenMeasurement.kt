@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package org.prebid.mobile.internal.measurement

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import org.prebid.mobile.internal.PrebidLog
import org.prebid.mobile.internal.omsdk.OMIDCreativeTypeHtmlDisplay
import org.prebid.mobile.internal.omsdk.OMIDCreativeTypeVideo
import org.prebid.mobile.internal.omsdk.OMIDFriendlyObstructionType
import org.prebid.mobile.internal.omsdk.OMIDImpressionTypeOnePixel
import org.prebid.mobile.internal.omsdk.OMIDInteractionType
import org.prebid.mobile.internal.omsdk.OMIDNativeOwner
import org.prebid.mobile.internal.omsdk.OMIDNoneOwner
import org.prebid.mobile.internal.omsdk.OMIDPlayerState
import org.prebid.mobile.internal.omsdk.OMIDPosition
import org.prebid.mobile.internal.omsdk.OMIDPrebidorgAdEvents
import org.prebid.mobile.internal.omsdk.OMIDPrebidorgAdSession
import org.prebid.mobile.internal.omsdk.OMIDPrebidorgAdSessionConfiguration
import org.prebid.mobile.internal.omsdk.OMIDPrebidorgAdSessionContext
import org.prebid.mobile.internal.omsdk.OMIDPrebidorgMediaEvents
import org.prebid.mobile.internal.omsdk.OMIDPrebidorgPartner
import org.prebid.mobile.internal.omsdk.OMIDPrebidorgSDK
import org.prebid.mobile.internal.omsdk.OMIDPrebidorgScriptInjector
import org.prebid.mobile.internal.omsdk.OMIDPrebidorgVASTProperties
import org.prebid.mobile.internal.omsdk.OMIDPrebidorgVerificationScriptResource
import platform.Foundation.NSError
import platform.Foundation.NSURL
import platform.UIKit.UIView
import platform.WebKit.WKWebView

private const val TAG = "OpenMeasurement"

/** Calls an OM SDK method that reports failure through an `NSError**`; false (logged) when it failed. */
private inline fun omCall(what: String, block: (CPointer<ObjCObjectVar<NSError?>>) -> Boolean): Boolean = memScoped {
    val error = alloc<ObjCObjectVar<NSError?>>()
    val ok = block(error.ptr)
    if (!ok) PrebidLog.error(TAG, "$what failed: ${error.value?.localizedDescription}")
    ok
}

/** [OpenMeasurement] with `OMSDK_Prebidorg.framework`, like iOS `OpenMeasurementWrapper`. */
internal object IosOpenMeasurement : OpenMeasurement {
    private val active: Boolean by lazy {
        OMIDPrebidorgSDK.sharedInstance.activate().also {
            if (!it) PrebidLog.error(TAG, "Prebid SDK can't initialize Open Measurement SDK")
        }
    }

    private fun partner(): OMIDPrebidorgPartner? = OMIDPrebidorgPartner(name = OmPartner.name, versionString = OmPartner.version)

    override fun injectScript(html: String): String = memScoped {
        val error = alloc<ObjCObjectVar<NSError?>>()
        OMIDPrebidorgScriptInjector.injectScriptContent(OmsdkJs.script, intoHTML = html, error = error.ptr)
            ?: html.also { PrebidLog.error(TAG, "Can't inject the OM SDK JS service: ${error.value?.localizedDescription}") }
    }

    override fun createHtmlSession(webView: Any): MeasurementSession? {
        val view = webView as? WKWebView ?: return null
        if (!active) return null
        val partner = partner() ?: return null
        val context = memScoped {
            val error = alloc<ObjCObjectVar<NSError?>>()
            OMIDPrebidorgAdSessionContext(partner, webView = view, contentUrl = null, customReferenceIdentifier = "", error = error.ptr)
                .also { if (it == null) PrebidLog.error(TAG, "Unable to create the session context: ${error.value?.localizedDescription}") }
        } ?: return null
        return session(context, OMIDCreativeTypeHtmlDisplay, OMIDNoneOwner, view)
    }

    override fun createVideoSession(videoView: Any, verifications: List<VerificationScript>): MeasurementSession? {
        val view = videoView as? UIView ?: return null
        val resources = verifications.mapNotNull { script ->
            val url = NSURL.URLWithString(script.url) ?: return@mapNotNull null
            val vendor = script.vendor
            val parameters = script.parameters
            if (vendor != null && parameters != null) {
                OMIDPrebidorgVerificationScriptResource(url, vendorKey = vendor, parameters = parameters)
            } else {
                OMIDPrebidorgVerificationScriptResource(url)
            }
        }
        if (resources.isEmpty()) {
            if (verifications.isNotEmpty()) PrebidLog.warn(TAG, "None of the video's verification scripts can be loaded: not measured.")
            return null
        }
        if (!active) return null
        val partner = partner() ?: return null
        val context = memScoped {
            val error = alloc<ObjCObjectVar<NSError?>>()
            OMIDPrebidorgAdSessionContext(
                partner,
                script = OmsdkJs.script,
                resources = resources,
                contentUrl = null,
                customReferenceIdentifier = null,
                error = error.ptr,
            ).also { if (it == null) PrebidLog.error(TAG, "Unable to create the session context: ${error.value?.localizedDescription}") }
        } ?: return null
        return session(context, OMIDCreativeTypeVideo, OMIDNativeOwner, view)
    }

    private fun session(context: OMIDPrebidorgAdSessionContext, creativeType: ULong, mediaOwner: ULong, view: UIView): MeasurementSession? {
        val adSession = memScoped {
            val error = alloc<ObjCObjectVar<NSError?>>()
            val configuration = OMIDPrebidorgAdSessionConfiguration(
                creativeType = creativeType,
                impressionType = OMIDImpressionTypeOnePixel,
                impressionOwner = OMIDNativeOwner,
                mediaEventsOwner = mediaOwner,
                isolateVerificationScripts = false,
                error = error.ptr,
            ) ?: return@memScoped null.also { PrebidLog.error(TAG, "Unable to create the configuration: ${error.value?.localizedDescription}") }
            OMIDPrebidorgAdSession(configuration, adSessionContext = context, error = error.ptr)
                .also { if (it == null) PrebidLog.error(TAG, "Unable to create the session: ${error.value?.localizedDescription}") }
        } ?: return null
        adSession.mainAdView = view
        return IosMeasurementSession(adSession, video = creativeType == OMIDCreativeTypeVideo)
    }
}

private class IosMeasurementSession(private val session: OMIDPrebidorgAdSession, video: Boolean) : MeasurementSession {
    private val adEvents: OMIDPrebidorgAdEvents? = memScoped {
        val error = alloc<ObjCObjectVar<NSError?>>()
        OMIDPrebidorgAdEvents(adSession = session, error = error.ptr)
    }
    private val mediaEvents: OMIDPrebidorgMediaEvents? = if (!video) null else memScoped {
        val error = alloc<ObjCObjectVar<NSError?>>()
        OMIDPrebidorgMediaEvents(adSession = session, error = error.ptr)
    }
    private var finished = false

    override fun start() = session.start()

    override fun addFriendlyObstruction(obstruction: FriendlyObstruction) {
        val view = obstruction.view as? UIView ?: return
        val purpose = when (obstruction.purpose) {
            ObstructionPurpose.CLOSE_AD -> OMIDFriendlyObstructionType.OMIDFriendlyObstructionCloseAd
            ObstructionPurpose.MEDIA_CONTROLS -> OMIDFriendlyObstructionType.OMIDFriendlyObstructionMediaControls
            ObstructionPurpose.OTHER -> OMIDFriendlyObstructionType.OMIDFriendlyObstructionOther
        }
        omCall("addFriendlyObstruction") { session.addFriendlyObstruction(view, purpose, obstruction.reason, it) }
    }

    override fun loaded() {
        val events = adEvents ?: return
        omCall("loaded") { events.loadedWithError(it) }
    }

    override fun videoLoaded(autoPlay: Boolean) {
        val events = adEvents ?: return
        val properties = OMIDPrebidorgVASTProperties(autoPlay = autoPlay, position = OMIDPosition.OMIDPositionStandalone)
        omCall("loaded") { events.loadedWithVastProperties(properties, it) }
    }

    override fun impression() {
        val events = adEvents ?: return
        omCall("impressionOccurred") { events.impressionOccurredWithError(it) }
    }

    override fun videoStarted(durationSeconds: Double, volume: Float) {
        if (durationSeconds <= 0) return
        mediaEvents?.startWithDuration(durationSeconds, mediaPlayerVolume = volume.toDouble())
    }

    override fun mediaEvent(event: MediaEvent) {
        val media = mediaEvents ?: return
        when (event) {
            MediaEvent.FIRST_QUARTILE -> media.firstQuartile()
            MediaEvent.MIDPOINT -> media.midpoint()
            MediaEvent.THIRD_QUARTILE -> media.thirdQuartile()
            MediaEvent.COMPLETE -> media.complete()
            MediaEvent.PAUSE -> media.pause()
            MediaEvent.RESUME -> media.resume()
            MediaEvent.SKIPPED -> media.skipped()
            MediaEvent.CLICK -> media.adUserInteractionWithType(OMIDInteractionType.OMIDInteractionTypeClick)
        }
    }

    override fun volumeChanged(volume: Float) {
        mediaEvents?.volumeChangeTo(volume.toDouble())
    }

    override fun playerStateChanged(fullScreen: Boolean) {
        mediaEvents?.playerStateChangeTo(if (fullScreen) OMIDPlayerState.OMIDPlayerStateFullscreen else OMIDPlayerState.OMIDPlayerStateNormal)
    }

    override fun finish() {
        if (finished) return
        finished = true
        session.finish()
    }
}
