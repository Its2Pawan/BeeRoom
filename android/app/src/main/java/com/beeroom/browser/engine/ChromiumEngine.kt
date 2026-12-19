package com.beeroom.browser.engine

import android.view.View

/**
 * Engine boundary. The implementation arrives with the Chromium fork
 * (Phase 2, built on the VPS): it wraps Chromium Android's tab/content
 * view APIs from our patched tree.
 *
 * This is deliberately NOT an Android WebView wrapper. Until the fork
 * build exists there is no implementation, and the UI must say so
 * instead of faking browsing. See docs/ARCHITECTURE.md §2.
 */
interface ChromiumEngine {
    /** Create the native content view for a tab. */
    fun createContentView(tabId: Long): View

    fun loadUrl(tabId: Long, url: String)
    fun goBack(tabId: Long)
    fun goForward(tabId: Long)
    fun reload(tabId: Long)
    fun stop(tabId: Long)
    fun setDesktopMode(tabId: Long, enabled: Boolean)
    fun findInPage(tabId: Long, query: String)

    /**
     * Apply a proxy to the profile. Format from Rust core:
     * `socks5://host:port` / `http://host:port`, or a PAC URL.
     * Implemented by the Chromium bridge patch (ProxyConfigService),
     * never by faking a displayed IP.
     */
    fun setProxy(proxyServer: String?, pacUrl: String?)

    /** DevTools Protocol endpoint, localhost only. Null when disabled. */
    fun devToolsEndpoint(): String?
}

/**
 * Light mode engine (without Chromium): wraps a prebuilt / system
 * engine so BeeRoom can build and run on low-RAM machines.
 * HONEST LABEL: this is NOT full Chromium — no Chromium extensions,
 * no DevTools CDP, no proxy-in-engine. Until a prebuilt engine is
 * linked it fails loudly, same as [UnavailableEngine]; it never
 * pretends to be the Chromium fork. User picks the mode in
 * Settings > Browser > Engine.
 */
class LightEngine : ChromiumEngine {
    private fun fail(): Nothing =
        throw IllegalStateException(
            "Light engine (without Chromium) not linked yet. " +
                "Link a prebuilt/system engine, or switch to " +
                "Chromium (full) in Settings > Browser > Engine."
        )

    override fun createContentView(tabId: Long): View = fail()
    override fun loadUrl(tabId: Long, url: String) = fail()
    override fun goBack(tabId: Long) = fail()
    override fun goForward(tabId: Long) = fail()
    override fun reload(tabId: Long) = fail()
    override fun stop(tabId: Long) = fail()
    override fun setDesktopMode(tabId: Long, enabled: Boolean) = fail()
    override fun findInPage(tabId: Long, query: String) = fail()
    override fun setProxy(proxyServer: String?, pacUrl: String?) = fail()
    override fun devToolsEndpoint(): String? = null
}

/** Placeholder used until the fork build is linked. Every call fails
 *  loudly so missing engine support can never look like a working browser. */
class UnavailableEngine : ChromiumEngine {
    private fun fail(): Nothing =
        throw IllegalStateException(
            "Chromium engine not linked yet. Build it on the VPS " +
                "(scripts/build-chromium.sh) — BeeRoom does not fall back to WebView."
        )

    override fun createContentView(tabId: Long): View = fail()
    override fun loadUrl(tabId: Long, url: String) = fail()
    override fun goBack(tabId: Long) = fail()
    override fun goForward(tabId: Long) = fail()
    override fun reload(tabId: Long) = fail()
    override fun stop(tabId: Long) = fail()
    override fun setDesktopMode(tabId: Long, enabled: Boolean) = fail()
    override fun findInPage(tabId: Long, query: String) = fail()
    override fun setProxy(proxyServer: String?, pacUrl: String?) = fail()
    override fun devToolsEndpoint(): String? = null
}
