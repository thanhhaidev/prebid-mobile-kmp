package org.prebid.mobile.internal.rendering

import android.app.Activity
import android.content.Context
import android.content.Intent
import org.prebid.mobile.InterstitialUi
import org.prebid.mobile.PlatformContext
import org.prebid.mobile.internal.video.AndroidVideoPlayer
import org.prebid.mobile.internal.video.VideoPlayer

/** Interstitials and rewarded ads open [PrebidInterstitialActivity] from [launcher]. */
internal class AndroidInterstitialUi(private val launcher: Context) : InterstitialUi {
    private val appContext = launcher.applicationContext ?: launcher

    override val context: PlatformContext get() = launcher

    override fun createPlayer(url: String): VideoPlayer = AndroidVideoPlayer(appContext, url)

    override fun present(presenter: Any?, host: FullScreenHost): Boolean {
        val intent = PrebidInterstitialActivity.intent(appContext, host)
        if (launcher !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { launcher.startActivity(intent) }.isSuccess
    }
}
