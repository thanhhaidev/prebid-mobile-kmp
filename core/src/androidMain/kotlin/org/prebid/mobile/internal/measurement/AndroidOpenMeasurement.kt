package org.prebid.mobile.internal.measurement

import android.content.Context
import android.view.View
import android.webkit.WebView
import com.iab.omid.library.prebidorg.Omid
import com.iab.omid.library.prebidorg.ScriptInjector
import com.iab.omid.library.prebidorg.adsession.AdEvents
import com.iab.omid.library.prebidorg.adsession.AdSession
import com.iab.omid.library.prebidorg.adsession.AdSessionConfiguration
import com.iab.omid.library.prebidorg.adsession.AdSessionContext
import com.iab.omid.library.prebidorg.adsession.CreativeType
import com.iab.omid.library.prebidorg.adsession.FriendlyObstructionPurpose
import com.iab.omid.library.prebidorg.adsession.ImpressionType
import com.iab.omid.library.prebidorg.adsession.Owner
import com.iab.omid.library.prebidorg.adsession.Partner
import com.iab.omid.library.prebidorg.adsession.VerificationScriptResource
import com.iab.omid.library.prebidorg.adsession.media.InteractionType
import com.iab.omid.library.prebidorg.adsession.media.MediaEvents
import com.iab.omid.library.prebidorg.adsession.media.PlayerState
import com.iab.omid.library.prebidorg.adsession.media.Position
import com.iab.omid.library.prebidorg.adsession.media.VastProperties
import org.prebid.mobile.internal.PrebidLog
import java.net.URL

private const val TAG = "OpenMeasurement"

/** Runs an OM SDK call: what it throws is logged, never passed on. */
private inline fun <T> om(what: String, block: () -> T): T? = try {
    block()
} catch (e: Exception) {
    PrebidLog.error(TAG, "$what failed: ${e.message}")
    null
}

/** [OpenMeasurement] with the OM SDK library, like Android `OmAdSessionManager`. */
internal class AndroidOpenMeasurement(private val appContext: Context) : OpenMeasurement {
    private val active: Boolean by lazy {
        om("Omid.activate") { Omid.activate(appContext) }
        Omid.isActive().also { if (!it) PrebidLog.error(TAG, "Prebid SDK can't initialize Open Measurement SDK") }
    }

    private fun partner(): Partner? = om("createPartner") { Partner.createPartner(OmPartner.name, OmPartner.version) }

    override fun injectScript(html: String): String =
        om("injectScriptContentIntoHtml") { ScriptInjector.injectScriptContentIntoHtml(OmsdkJs.script, html) } ?: html

    override fun createHtmlSession(webView: Any): MeasurementSession? {
        val view = webView as? WebView ?: return null
        if (!active) return null
        val partner = partner() ?: return null
        val context = om("createHtmlAdSessionContext") { AdSessionContext.createHtmlAdSessionContext(partner, view, null, "") } ?: return null
        return session(context, CreativeType.HTML_DISPLAY, null, view)
    }

    override fun createVideoSession(videoView: Any, verifications: List<VerificationScript>): MeasurementSession? {
        val view = videoView as? View ?: return null
        val resources = verifications.mapNotNull { script ->
            om("VerificationScriptResource") {
                val url = URL(script.url)
                if (script.vendor != null && script.parameters != null) {
                    VerificationScriptResource.createVerificationScriptResourceWithParameters(script.vendor, url, script.parameters)
                } else {
                    VerificationScriptResource.createVerificationScriptResourceWithoutParameters(url)
                }
            }
        }
        if (resources.isEmpty()) {
            if (verifications.isNotEmpty()) PrebidLog.warn(TAG, "None of the video's verification scripts can be loaded: not measured.")
            return null
        }
        if (!active) return null
        val partner = partner() ?: return null
        val context = om("createNativeAdSessionContext") {
            AdSessionContext.createNativeAdSessionContext(partner, OmsdkJs.script, resources, null, null)
        } ?: return null
        return session(context, CreativeType.VIDEO, Owner.NATIVE, view)
    }

    private fun session(context: AdSessionContext, type: CreativeType, mediaOwner: Owner?, view: View): MeasurementSession? {
        val adSession = om("createAdSession") {
            val configuration = AdSessionConfiguration.createAdSessionConfiguration(
                type,
                ImpressionType.ONE_PIXEL,
                Owner.NATIVE,
                mediaOwner ?: Owner.NONE,
                false,
            )
            AdSession.createAdSession(configuration, context)
        } ?: return null
        om("registerAdView") { adSession.registerAdView(view) }
        return AndroidMeasurementSession(adSession, video = type == CreativeType.VIDEO)
    }
}

private class AndroidMeasurementSession(private val session: AdSession, video: Boolean) : MeasurementSession {
    private val adEvents: AdEvents? = om("createAdEvents") { AdEvents.createAdEvents(session) }
    private val mediaEvents: MediaEvents? = if (video) om("createMediaEvents") { MediaEvents.createMediaEvents(session) } else null
    private var finished = false

    override fun start() {
        om("start") { session.start() }
    }

    override fun addFriendlyObstruction(obstruction: FriendlyObstruction) {
        val view = obstruction.view as? View ?: return
        val purpose = when (obstruction.purpose) {
            ObstructionPurpose.CLOSE_AD -> FriendlyObstructionPurpose.CLOSE_AD
            ObstructionPurpose.MEDIA_CONTROLS -> FriendlyObstructionPurpose.VIDEO_CONTROLS
            ObstructionPurpose.OTHER -> FriendlyObstructionPurpose.OTHER
        }
        om("addFriendlyObstruction") { session.addFriendlyObstruction(view, purpose, obstruction.reason) }
    }

    override fun loaded() {
        om("loaded") { adEvents?.loaded() }
    }

    override fun videoLoaded(autoPlay: Boolean) {
        om("loaded") { adEvents?.loaded(VastProperties.createVastPropertiesForNonSkippableMedia(autoPlay, Position.STANDALONE)) }
    }

    override fun impression() {
        om("impressionOccurred") { adEvents?.impressionOccurred() }
    }

    override fun videoStarted(durationSeconds: Double, volume: Float) {
        if (durationSeconds <= 0) return
        om("start") { mediaEvents?.start(durationSeconds.toFloat(), volume) }
    }

    override fun mediaEvent(event: MediaEvent) {
        val media = mediaEvents ?: return
        om(event.name) {
            when (event) {
                MediaEvent.FIRST_QUARTILE -> media.firstQuartile()
                MediaEvent.MIDPOINT -> media.midpoint()
                MediaEvent.THIRD_QUARTILE -> media.thirdQuartile()
                MediaEvent.COMPLETE -> media.complete()
                MediaEvent.PAUSE -> media.pause()
                MediaEvent.RESUME -> media.resume()
                MediaEvent.SKIPPED -> media.skipped()
                MediaEvent.CLICK -> media.adUserInteraction(InteractionType.CLICK)
            }
        }
    }

    override fun volumeChanged(volume: Float) {
        om("volumeChange") { mediaEvents?.volumeChange(volume) }
    }

    override fun playerStateChanged(fullScreen: Boolean) {
        om("playerStateChange") { mediaEvents?.playerStateChange(if (fullScreen) PlayerState.FULLSCREEN else PlayerState.NORMAL) }
    }

    override fun finish() {
        if (finished) return
        finished = true
        om("finish") { session.finish() }
    }
}
