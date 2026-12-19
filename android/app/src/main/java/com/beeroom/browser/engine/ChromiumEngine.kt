package com.beeroom.browser.engine

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.webkit.URLUtil
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * Engine boundary. The implementation arrives with the Chromium fork
 * (Phase 2, built on the VPS): it wraps Chromium Android's tab/content
 * view APIs from our patched tree.
 *
 * Chromium (full) mode uses the fork implementation (Phase 2, VPS).
 * Light mode ([LightEngine]) is the explicit user-chosen WebView
 * engine and is the default so browsing works immediately.
 * See docs/ARCHITECTURE.md §2.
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
 * Light mode engine (without Chromium): Android WebView, explicitly
 * chosen by the user in Settings > Browser > Engine. This is the
 * DEFAULT mode so browsing works on first open and on low-RAM
 * machines. HONEST LABEL: this is NOT BeeRoom's Chromium fork —
 * no Chromium extensions, no DevTools CDP, no proxy-in-engine.
 * The UI labels it "Light / without Chromium" everywhere.
 */
class LightEngine(private val context: Context) : ChromiumEngine {

    /** Page state callback: tabId, url, title, progress 0..100, canBack, canForward. */
    var onPageChanged: ((Long, String, String, Int, Boolean, Boolean) -> Unit)? = null

    private val views = mutableMapOf<Long, WebView>()
    private val lastRequested = mutableMapOf<Long, String>()
    private var desktopMode = false

    private fun notify(tabId: Long, view: WebView, progress: Int = 100) {
        onPageChanged?.invoke(
            tabId, view.url ?: "", view.title ?: "", progress,
            view.canGoBack(), view.canGoForward(),
        )
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun createContentView(tabId: Long): View =
        views.getOrPut(tabId) {
            WebView(context).apply {
                layoutParams = android.view.ViewGroup.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                )
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    loadWithOverviewMode = true
                    useWideViewPort = true
                    builtInZoomControls = true
                    displayZoomControls = false
                    setSupportZoom(true)
                    mediaPlaybackRequiresUserGesture = true
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    cacheMode = WebSettings.LOAD_DEFAULT
                }
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView, request: WebResourceRequest,
                    ): Boolean = false // stay inside BeeRoom

                    override fun onPageFinished(view: WebView, url: String) =
                        notify(tabId, view)

                    override fun doUpdateVisitedHistory(
                        view: WebView, url: String, isReload: Boolean,
                    ) = notify(tabId, view)
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView, newProgress: Int) =
                        notify(tabId, view, newProgress)

                    override fun onReceivedTitle(view: WebView, title: String?) =
                        notify(tabId, view)
                }
                // Real downloads via system DownloadManager.
                setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
                    runCatching {
                        val name = URLUtil.guessFileName(url, contentDisposition, mimeType)
                        val request = DownloadManager.Request(Uri.parse(url))
                            .setMimeType(mimeType)
                            .addRequestHeader("User-Agent", userAgent)
                            .setTitle(name)
                            .setNotificationVisibility(
                                DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED,
                            )
                            .setDestinationInExternalPublicDir(
                                Environment.DIRECTORY_DOWNLOADS, name,
                            )
                        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE)
                            as DownloadManager
                        dm.enqueue(request)
                    }
                }
                applyDesktopMode(this)
            }
        }

    private fun applyDesktopMode(view: WebView) {
        view.settings.userAgentString = if (desktopMode) {
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0 Safari/537.36 BeeRoom/0.1"
        } else {
            null // system default mobile UA
        }
        view.settings.loadWithOverviewMode = desktopMode
        view.settings.useWideViewPort = desktopMode
    }

    override fun loadUrl(tabId: Long, url: String) {
        if (url.isBlank() || url.startsWith("beeroom://")) return
        val view = views[tabId] ?: return
        if (lastRequested[tabId] == url || view.url == url) return
        lastRequested[tabId] = url
        view.loadUrl(url)
    }

    override fun goBack(tabId: Long) {
        views[tabId]?.takeIf { it.canGoBack() }?.goBack()
    }

    override fun goForward(tabId: Long) {
        views[tabId]?.takeIf { it.canGoForward() }?.goForward()
    }

    override fun reload(tabId: Long) { views[tabId]?.reload() }

    override fun stop(tabId: Long) { views[tabId]?.stopLoading() }

    override fun setDesktopMode(tabId: Long, enabled: Boolean) {
        desktopMode = enabled
        views.values.forEach { applyDesktopMode(it); it.reload() }
    }

    override fun findInPage(tabId: Long, query: String) {
        views[tabId]?.findAllAsync(query)
    }

    /** Honest no-op: WebView has no per-app proxy API. Proxy applies
     *  only in Chromium (full) mode; the UI says so. */
    override fun setProxy(proxyServer: String?, pacUrl: String?) = Unit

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
