package org.prebid.mobile.internal

/**
 * The web view's user agent, saved between launches.
 *
 * [load] starts the WebView provider: hundreds of milliseconds, once per process. The value changes only with the
 * WebView or the OS, which [engine] names, so a later launch sends the saved one and [loadNow] checks it in the
 * background. Saved only while [mayStore] allows it (TCF purpose 1), as the SharedID.
 */
internal class WebViewUserAgent(
    private val store: KeyValueStore,
    private val engine: () -> String?,
    private val mayStore: () -> Boolean,
    private val load: () -> String?,
) {
    private val loaded = lazy {
        val userAgent = load()?.takeIf { it.isNotBlank() }
        val engine = engine().takeIf { userAgent != null && mayStore() }
        store.putString(KEY_ENGINE, engine)
        store.putString(KEY_USER_AGENT, userAgent.takeIf { engine != null })
        userAgent ?: System.getProperty("http.agent")
    }

    private val saved: String? by lazy {
        val engine = engine()
        if (engine != null && mayStore() && store.getString(KEY_ENGINE) == engine) store.getString(KEY_USER_AGENT) else null
    }

    /** Blocks when nothing is saved and [loadNow] hasn't finished: see [isReady]. */
    val value: String? get() = if (isLoaded) loaded.value else saved ?: loaded.value

    val isLoaded: Boolean get() = loaded.isInitialized()

    /** Whether [value] returns at once. Reads [store] the first time. */
    val isReady: Boolean get() = isLoaded || saved != null

    fun loadNow() { loaded.value }

    internal companion object {
        const val KEY_USER_AGENT = "PrebidMobileKmp_userAgent"
        const val KEY_ENGINE = "PrebidMobileKmp_userAgentEngine"
    }
}
