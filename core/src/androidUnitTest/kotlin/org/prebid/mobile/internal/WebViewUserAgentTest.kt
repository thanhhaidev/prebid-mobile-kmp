package org.prebid.mobile.internal

import org.prebid.mobile.FakeStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WebViewUserAgentTest {
    private val store = FakeStore()
    private var loads = 0

    /** A launch of the app: a new instance over the same store. */
    private fun launch(engine: String? = "webview/1", userAgent: String? = "UA/1", mayStore: Boolean = true) =
        WebViewUserAgent(store, { engine }, { mayStore }) { loads++; userAgent }

    @Test
    fun aLaterLaunchUsesTheSavedValueWithoutLoadingTheWebView() {
        val first = launch()
        assertFalse(first.isReady)
        assertEquals("UA/1", first.value)

        val second = launch()
        assertTrue(second.isReady)
        assertEquals("UA/1", second.value)
        assertEquals(1, loads)
    }

    @Test
    fun aWebViewOrSystemUpdateDropsTheSavedValue() {
        launch().loadNow()
        val updated = launch(engine = "webview/2", userAgent = "UA/2")
        assertFalse(updated.isReady)
        assertEquals("UA/2", updated.value)
        assertEquals("UA/2", launch(engine = "webview/2").value)
    }

    @Test
    fun loadingReplacesASavedValueThatIsOutOfDate() {
        launch().loadNow()
        val next = launch(userAgent = "UA/new")
        assertEquals("UA/1", next.value)
        next.loadNow()
        assertEquals("UA/new", next.value)
        assertEquals("UA/new", launch().value)
    }

    @Test
    fun nothingIsKeptWithoutConsentOrAnEngineVersion() {
        launch(engine = null).loadNow()
        assertTrue(store.values.isEmpty())

        launch().loadNow()
        assertFalse(launch(mayStore = false).isReady)
        launch(mayStore = false).loadNow()
        assertTrue(store.values.isEmpty())
    }

    @Test
    fun aFailedLoadIsNotSaved() {
        launch(userAgent = null).loadNow()
        assertTrue(store.values.isEmpty())
    }
}
