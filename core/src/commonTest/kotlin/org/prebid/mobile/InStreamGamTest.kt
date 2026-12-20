package org.prebid.mobile

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class InStreamGamTest {
    private val keywords = linkedMapOf("hb_pb" to "0.50", "hb_cache_id" to "a/b c")

    @Test
    fun androidUriIsBuiltAsPrebidMobileAndroidBuildsIt() {
        assertEquals(
            "https://pubads.g.doubleclick.net/gampad/ads?sz=640x480&iu=/1/video&impl=s&gdfp_req=1&env=vp" +
                "&output=xml_vast4&unviewed_position_start=1&cust_params=hb_pb%3D0.50%26hb_cache_id%3Da/b c%26",
            Util.generateInstreamUriForGam("/1/video", setOf(AdSize(640, 480)), keywords),
        )
        assertEquals(
            "https://pubads.g.doubleclick.net/gampad/ads?sz=400x300&iu=/1/video&impl=s&gdfp_req=1&env=vp" +
                "&output=xml_vast4&unviewed_position_start=1",
            Util.generateInstreamUriForGam("/1/video", setOf(AdSize(400, 300)), null),
        )
    }

    @Test
    fun androidUriRejectsWhatPrebidMobileAndroidRejects() {
        assertFailsWith<IllegalArgumentException> { Util.generateInstreamUriForGam("", setOf(AdSize(640, 480)), null) }
        assertFailsWith<IllegalArgumentException> { Util.generateInstreamUriForGam("/1/video", emptySet(), null) }
        assertFailsWith<IllegalArgumentException> { Util.generateInstreamUriForGam("/1/video", setOf(AdSize(320, 480)), null) }
    }

    @Test
    fun iosUriIsBuiltAsPrebidMobileIosBuildsIt() {
        assertEquals(
            "https://pubads.g.doubleclick.net/gampad/ads?output=xml_vast4&unviewed_position_start=1&gdfp_req=1&env=vp" +
                "&sz=400x300|320x480&iu=/1/video&cust_params=hb_pb%3D0.50%26hb_cache_id%3Da%2Fb c",
            InStreamGam.iosUri("/1/video", listOf("400x300", "320x480"), keywords),
        )
        assertEquals(
            "https://pubads.g.doubleclick.net/gampad/ads?output=xml_vast4&unviewed_position_start=1&gdfp_req=1&env=vp" +
                "&sz=640x480&iu=/1/video&cust_params=",
            InStreamGam.iosUri("/1/video", listOf("640x480"), null),
        )
    }
}
