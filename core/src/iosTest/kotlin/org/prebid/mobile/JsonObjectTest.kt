package org.prebid.mobile

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Android's `getJsonObject()` family, read here through the JSON text iOS keeps. */
class JsonObjectTest {
    @AfterTest
    fun tearDown() {
        PrebidMobile.shouldAssignNativeAssetID = false
    }

    @Test
    fun objectsGiveTheJsonTheRequestSends() {
        val title = NativeTitleAsset(25)
        assertEquals("""{"required":1,"title":{"len":25}}""", title.getJsonObject(3).json)
        PrebidMobile.shouldAssignNativeAssetID = true
        assertEquals("""{"id":3,"required":1,"title":{"len":25}}""", title.getJsonObject(3).json)

        val content = ContentObject().apply { id = "c1"; episode = 2 }
        assertEquals("""{"id":"c1","episode":2}""", content.getJsonObject().json)

        val tracker = NativeEventTracker(NativeEventTracker.EventType.IMPRESSION, listOf(NativeEventTracker.TrackingMethod.IMAGE))
        assertNull(tracker.getExtObject())
        tracker.ext = mapOf("a" to 1)
        assertEquals("""{"a":1}""", tracker.getExtObject()!!.json)

        assertNull(ExternalUserId.UniqueId("", 1).getJson())
        assertEquals("""{"id":"x","atype":1}""", ExternalUserId.UniqueId("x", 1).getJson()!!.json)
    }
}
