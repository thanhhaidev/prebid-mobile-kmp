package org.prebid.mobile

import org.prebid.mobile.internal.skAdNetworkVersions
import kotlin.test.Test
import kotlin.test.assertEquals

class SkAdNetworkVersionsTest {
    @Test
    fun versionsFollowTheOsVersion() {
        assertEquals(emptyList(), skAdNetworkVersions("14.4"))
        assertEquals(listOf("2.2"), skAdNetworkVersions("14.5.1"))
        assertEquals(listOf("2.2", "3.0"), skAdNetworkVersions("16.1"))
        assertEquals(listOf("2.2", "3.0", "4.0"), skAdNetworkVersions("16.2"))
        assertEquals(listOf("2.2", "3.0", "4.0"), skAdNetworkVersions("18"))
    }
}
