package org.prebid.bench

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.widget.TextView
import org.prebid.mobile.BannerAdUnit
import org.prebid.mobile.PrebidMobile
import org.prebid.mobile.OnFetchDemandResult
import org.prebid.mobile.ResultCode

/** Times BannerAdUnit.fetchDemand against a local Prebid Server stand-in, one call after another. */
class BenchActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val warmup = 30
    private val runs = 300
    private val wall = LongArray(runs)
    private var i = -warmup
    private var firstCallMs = 0.0
    private var initMs = 0.0
    private var cpuStart = 0L
    private var noBid = 0
    private lateinit var unit: BannerAdUnit

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply { text = "benchmark running" })
        val host = "http://10.0.2.2:8765/openrtb2/auction"
        val t0 = SystemClock.elapsedRealtimeNanos()
        PrebidMobile.prebidServerAccountId = "bench"
        PrebidMobile.prebidServerHost = host
        PrebidMobile.initializeSdk(applicationContext) { 
            initMs = (SystemClock.elapsedRealtimeNanos() - t0) / 1e6
            unit = BannerAdUnit("bench-banner", 320, 50)
            // `--ei gap 2000`: the first request, two seconds after initialization.
            handler.postDelayed({ next() }, intent.getIntExtra("gap", 0).toLong())
        }
    }

    private fun next() {
        if (i == 0) cpuStart = Process.getElapsedCpuTime()
        val start = SystemClock.elapsedRealtimeNanos()
        unit.fetchDemand(OnFetchDemandResult { info -> val ok = info.resultCode == ResultCode.SUCCESS
            val ns = SystemClock.elapsedRealtimeNanos() - start
            if (!ok) noBid++
            if (i == -warmup) firstCallMs = ns / 1e6
            if (i >= 0) wall[i] = ns
            i++
            if (i < runs) handler.post { next() } else report()
        })
    }

    private fun report() {
        val cpuMs = Process.getElapsedCpuTime() - cpuStart
        val sorted = wall.sorted()
        fun pct(p: Double) = sorted[((sorted.size - 1) * p).toInt()] / 1e6
        val mean = sorted.average() / 1e6
        val rt = Runtime.getRuntime()
        // The ten slowest calls, as [index, ms]: a tail at the start is start-up work, one spread out is the SDK's own.
        val slowest = wall.indices.sortedByDescending { wall[it] }.take(10).joinToString(",") { "[$it,${"%.1f".format(wall[it] / 1e6)}]" }
        val json = "{\"sdk\":\"kmp\",\"runs\":$runs,\"initMs\":${"%.2f".format(initMs)},\"firstCallMs\":${"%.2f".format(firstCallMs)}," +
            "\"meanMs\":${"%.3f".format(mean)},\"p50Ms\":${"%.3f".format(pct(0.5))},\"p90Ms\":${"%.3f".format(pct(0.9))},\"p99Ms\":${"%.3f".format(pct(0.99))}," +
            "\"cpuMsPerCall\":${"%.3f".format(cpuMs.toDouble() / runs)},\"heapUsedKb\":${(rt.totalMemory() - rt.freeMemory()) / 1024},\"noBid\":$noBid,\"slowest\":[$slowest]}"
        Log.i("PBBENCH", json)
        (findViewById<android.view.View>(android.R.id.content) as android.view.ViewGroup).removeAllViews()
        setContentView(TextView(this).apply { text = json })
    }
}
