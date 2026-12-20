package org.prebid.mobile

import org.prebid.mobile.internal.isForeignObject
import platform.Foundation.NSDate
import platform.darwin.NSObject
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Swift plugins lack the Kotlin interfaces' hidden default methods: the SDK must tell them from Kotlin ones. */
class ForeignObjectTest {
    private class Plain

    @Test
    fun objectsMadeInKotlinAreNotForeign() {
        class Local
        assertFalse(Plain().isForeignObject())
        assertFalse(Local().isForeignObject())
        assertFalse(object : Any() {}.isForeignObject())
    }

    @Test
    fun objectiveCObjectsAreForeign() {
        assertTrue(NSObject().isForeignObject())
        assertTrue(NSDate().isForeignObject())
    }
}
