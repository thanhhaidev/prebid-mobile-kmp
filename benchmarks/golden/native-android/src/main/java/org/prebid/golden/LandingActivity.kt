package org.prebid.golden

import android.app.Activity
import android.os.Bundle

/** Where the golden ads' clicks lead (golden://landing): closes at once, back to the scenario. */
class LandingActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finish()
    }
}
