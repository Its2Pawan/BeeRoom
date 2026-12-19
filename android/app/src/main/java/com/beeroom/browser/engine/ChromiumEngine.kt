package com.beeroom.browser.engine

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.beeroom.browser.core.ConsoleLevel
import com.beeroom.browser.core.DownloadItem
import com.beeroom.browser.core.DownloadState
import com.beeroom.browser.core.SettingsState
import com.beeroom.browser.core.UserScript
import java.util.concurrent.Executor
import kotlin.math.roundToInt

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
 * no Chromium extensions, no DevTools CDP. Proxy IS real here via
 * AndroidX WebKit [ProxyController] (process-wide WebView proxy
 * override) when the device WebView supports it; the result is
 * reported through [onProxyResult], never faked.
 * The UI labels it "Light / without Chromium" everywhere.
 */
class LightEngine(private val context: Context) : ChromiumEngine {

    /** Page state callback: tabId, url, title, progress 0..100, canBack, canForward. */
    var onPageChanged: ((Long, String, String, Int, Boolean, Boolean) -> Unit)? = null

    /** Console callback: level, message, source ("url:line"). UI thread. */
    var onConsole: ((ConsoleLevel, String, String) -> Unit)? = null

    /**
     * Network callback: url, method for every subresource/main request.
     * Called on a WebView background thread — handlers must be
     * thread-safe (StateFlow updates are; Compose state writes are not
     * done from here).
     */
    var onNetwork: ((String, String) -> Unit)? = null

    /** Fired after a download is really enqueued in DownloadManager. */
    var onDownload: ((DownloadItem) -> Unit)? = null

    /** Proxy apply/clear result: success, human-readable message. */
    var onProxyResult: ((Boolean, String) -> Unit)? = null

    private val views = mutableMapOf<Long, WebView>()
    private val viewIsPrivate = mutableMapOf<Long, Boolean>()
    private val lastRequested = mutableMapOf<Long, String>()
    private var privateTabIds: Set<Long> = emptySet()
    private var userscripts: List<UserScript> = emptyList()

    // Applied settings (defaults mirror SettingsState).
    private var javascriptEnabled = true
    private var blockThirdPartyCookies = true
    private var httpsOnly = true
    private var fontScale = 1.0f
    private var desktopMode = false
    private var lastDesktopDefault: Boolean? = null
    private var userAgentOverride = ""

    private fun notify(tabId: Long, view: WebView, progress: Int = 100) {
        onPageChanged?.invoke(
            tabId, view.url ?: "", view.title ?: "", progress,
            view.canGoBack(), view.canGoForward(),
        )
    }

    // ------------------------------------------------------------ settings
    /**
     * Apply user settings to every live WebView (and to views created
     * later): JavaScript toggle, third-party cookies, font scale
     * (textZoom), HTTPS-only upgrade, desktop-mode default.
     * Desktop default only re-applies when the *default itself*
     * changes, so a per-session menu toggle is not clobbered by an
     * unrelated settings change.
     */
    fun applySettings(settings: SettingsState) {
        val jsChanged = javascriptEnabled != settings.javascriptEnabled
        javascriptEnabled = settings.javascriptEnabled
        blockThirdPartyCookies = settings.blockThirdPartyCookies
        httpsOnly = settings.httpsOnly
        fontScale = settings.fontScale
        userAgentOverride = settings.userAgentOverride
        if (lastDesktopDefault != settings.desktopModeDefault) {
            lastDesktopDefault = settings.desktopModeDefault
            desktopMode = settings.desktopModeDefault
        }
        CookieManager.getInstance().setAcceptCookie(true)
        views.forEach { (tabId, view) ->
            applySettingsToView(view, viewIsPrivate[tabId] == true)
            if (jsChanged && view.url != null) view.reload()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun applySettingsToView(view: WebView, isPrivate: Boolean) {
        view.settings.apply {
            javaScriptEnabled = javascriptEnabled
            domStorageEnabled = !isPrivate
            databaseEnabled = !isPrivate
            textZoom = (fontScale * 100).roundToInt().coerceIn(50, 200)
            cacheMode = if (isPrivate) {
                WebSettings.LOAD_NO_CACHE
            } else {
                WebSettings.LOAD_DEFAULT
            }
        }
        CookieManager.getInstance()
            .setAcceptThirdPartyCookies(view, !blockThirdPartyCookies && !isPrivate)
        applyDesktopMode(view)
    }

    fun setUserscripts(scripts: List<UserScript>) {
        userscripts = scripts
    }

    /** Mark which tabs are private; mismatched live views are rebuilt. */
    fun setPrivateTabs(ids: Set<Long>) {
        privateTabIds = ids
        // Views already created with the wrong privacy mode are dropped
        // so the next createContentView rebuilds them correctly.
        val stale = viewIsPrivate.filter { (id, priv) -> priv != (id in ids) }.keys
        stale.forEach { destroyTab(it) }
    }

    fun isPrivateTab(tabId: Long): Boolean = tabId in privateTabIds

    // ------------------------------------------------------------ lifecycle
    override fun createContentView(tabId: Long): View =
        createContentView(tabId, tabId in privateTabIds)

    /**
     * Create (or reuse) the WebView for a tab. Private tabs get a
     * separate WebView with cache disabled, DOM storage off, no
     * third-party cookies; the UI layer must not record history for
     * them (it checks TabUi.isPrivate before recordVisit).
     */
    @SuppressLint("SetJavaScriptEnabled")
    fun createContentView(tabId: Long, isPrivate: Boolean): View {
        if (isPrivate) privateTabIds = privateTabIds + tabId
        views[tabId]?.let { existing ->
            if (viewIsPrivate[tabId] == isPrivate) return existing
            destroyTab(tabId) // privacy mode changed: rebuild clean
        }
        val view = WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            settings.apply {
                domStorageEnabled = !isPrivate
                databaseEnabled = !isPrivate
                builtInZoomControls = true
                displayZoomControls = false
                setSupportZoom(true)
                mediaPlaybackRequiresUserGesture = true
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }
            if (isPrivate) clearCache(true)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView, request: WebResourceRequest,
                ): Boolean {
                    val uri = request.url
                    when (uri.scheme?.lowercase()) {
                        "http" -> if (httpsOnly && request.isForMainFrame) {
                            val upgraded = uri.buildUpon().scheme("https").build()
                            lastRequested[tabId] = upgraded.toString()
                            view.loadUrl(upgraded.toString())
                            return true
                        }
                        "https", "about", "data", "blob" -> return false
                        else -> {
                            // tel:/mailto:/intent: etc. go to the system.
                            return runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, uri)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                                true
                            }.getOrDefault(true)
                        }
                    }
                    return false // stay inside BeeRoom
                }

                override fun shouldInterceptRequest(
                    view: WebView, request: WebResourceRequest,
                ): WebResourceResponse? {
                    // Record only; null = let WebView load it normally.
                    runCatching {
                        onNetwork?.invoke(request.url.toString(), request.method)
                    }
                    return null
                }

                override fun onPageFinished(view: WebView, url: String) {
                    injectUserscripts(view, url)
                    notify(tabId, view)
                }

                override fun doUpdateVisitedHistory(
                    view: WebView, url: String, isReload: Boolean,
                ) = notify(tabId, view)
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, newProgress: Int) =
                    notify(tabId, view, newProgress)

                override fun onReceivedTitle(view: WebView, title: String?) =
                    notify(tabId, view)

                override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                    val level = when (message.messageLevel()) {
                        ConsoleMessage.MessageLevel.ERROR -> ConsoleLevel.ERROR
                        ConsoleMessage.MessageLevel.WARNING -> ConsoleLevel.WARN
                        ConsoleMessage.MessageLevel.DEBUG -> ConsoleLevel.DEBUG
                        ConsoleMessage.MessageLevel.TIP -> ConsoleLevel.INFO
                        else -> ConsoleLevel.LOG
                    }
                    val source = listOfNotNull(
                        message.sourceId()?.takeIf { it.isNotBlank() },
                        message.lineNumber().takeIf { it > 0 }?.toString(),
                    ).joinToString(":")
                    onConsole?.invoke(level, message.message() ?: "", source)
                    return true
                }
            }
            // Real downloads via system DownloadManager.
            setDownloadListener { url, userAgent, contentDisposition, mimeType, contentLength ->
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
                    CookieManager.getInstance().getCookie(url)?.let { cookie ->
                        request.addRequestHeader("Cookie", cookie)
                    }
                    val dm = context.getSystemService(Context.DOWNLOAD_SERVICE)
                        as DownloadManager
                    val id = dm.enqueue(request)
                    onDownload?.invoke(
                        DownloadItem(
                            id = id,
                            filename = name,
                            url = url,
                            state = DownloadState.QUEUED,
                            totalBytes = contentLength.takeIf { it > 0 },
                        ),
                    )
                }.onFailure { e ->
                    onConsole?.invoke(
                        ConsoleLevel.ERROR,
                        "Download failed to start: ${e.message}",
                        "beeroom-download",
                    )
                }
            }
        }
        applySettingsToView(view, isPrivate)
        views[tabId] = view
        viewIsPrivate[tabId] = isPrivate
        return view
    }

    /** Destroy a tab's WebView (private data cleared with it). */
    fun destroyTab(tabId: Long) {
        views.remove(tabId)?.apply {
            stopLoading()
            clearHistory()
            clearCache(true)
            (parent as? ViewGroup)?.removeView(this)
            destroy()
        }
        viewIsPrivate.remove(tabId)
        lastRequested.remove(tabId)
    }

    /** Clear cache + cookies + web storage for the whole profile. */
    fun clearCacheAndCookies() {
        views.values.forEach { it.clearCache(true) }
        CookieManager.getInstance().removeAllCookies { }
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
    }

    private fun injectUserscripts(view: WebView, url: String) {
        if (!javascriptEnabled || userscripts.isEmpty()) return
        val host = runCatching { Uri.parse(url).host }.getOrNull() ?: return
        userscripts
            .filter { it.enabled && it.code.isNotBlank() && matches(it.matchPattern, host) }
            .forEach { script ->
                val wrapped = "(function(){try{\n${script.code}\n}" +
                    "catch(e){console.error('[userscript ${script.name}] '+e);}})();"
                view.evaluateJavascript(wrapped, null)
            }
    }

    private fun matches(pattern: String, host: String): Boolean {
        val p = pattern.trim()
        if (p == "*" || p == "*://*/*" || p == "*://*") return true
        if (p.isBlank()) return false
        val bare = p.removePrefix("*.").substringBefore('/').substringBefore(':')
        return p.contains(host, ignoreCase = true) ||
            host.contains(bare, ignoreCase = true)
    }

    private fun applyDesktopMode(view: WebView) {
        view.settings.userAgentString = when {
            userAgentOverride.isNotBlank() -> userAgentOverride
            desktopMode ->
                "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/131.0 Safari/537.36 BeeRoom/0.1"
            else -> null // system default mobile UA
        }
        view.settings.loadWithOverviewMode = desktopMode
        view.settings.useWideViewPort = desktopMode
    }

    // ------------------------------------------------------------ navigation
    override fun loadUrl(tabId: Long, url: String) {
        if (url.isBlank() || url.startsWith("beeroom://")) return
        val view = views[tabId] ?: return
        val target = if (httpsOnly && url.startsWith("http://")) {
            "https://" + url.removePrefix("http://")
        } else {
            url
        }
        if (lastRequested[tabId] == target || view.url == target) return
        lastRequested[tabId] = target
        view.loadUrl(target)
    }

    override fun goBack(tabId: Long) {
        views[tabId]?.takeIf { it.canGoBack() }?.goBack()
    }

    override fun goForward(tabId: Long) {
        views[tabId]?.takeIf { it.canGoForward() }?.goForward()
    }

    override fun reload(tabId: Long) {
        lastRequested.remove(tabId)
        views[tabId]?.reload()
    }

    override fun stop(tabId: Long) { views[tabId]?.stopLoading() }

    override fun setDesktopMode(tabId: Long, enabled: Boolean) {
        desktopMode = enabled
        views.values.forEach { applyDesktopMode(it); it.reload() }
    }

    fun isDesktopMode(): Boolean = desktopMode

    // ------------------------------------------------------------ find / JS
    override fun findInPage(tabId: Long, query: String) {
        if (query.isBlank()) {
            clearFind(tabId)
            return
        }
        views[tabId]?.findAllAsync(query)
    }

    fun findNext(tabId: Long) { views[tabId]?.findNext(true) }

    fun findPrev(tabId: Long) { views[tabId]?.findNext(false) }

    fun clearFind(tabId: Long) { views[tabId]?.clearMatches() }

    /**
     * Evaluate JS in a tab (DevTools console / userscript test).
     * [callback] receives the JSON-encoded result string, or null
     * when the tab has no live view.
     */
    fun evaluateJs(tabId: Long, code: String, callback: ((String?) -> Unit)? = null) {
        val view = views[tabId]
        if (view == null) {
            callback?.invoke(null)
            return
        }
        view.evaluateJavascript(code) { result -> callback?.invoke(result) }
    }

    // ------------------------------------------------------------ proxy
    /**
     * Real proxy via AndroidX WebKit [ProxyController]: process-wide
     * override for all WebViews. Supports http/https/socks5 rules
     * (socks4 is normalised to socks, the scheme Chromium accepts).
     * PAC URLs are not supported by ProxyController — reported
     * honestly via [onProxyResult] instead of pretending.
     * Passing null/null clears the override.
     */
    override fun setProxy(proxyServer: String?, pacUrl: String?) {
        val mainExecutor = Executor { runnable ->
            Handler(Looper.getMainLooper()).post(runnable)
        }
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            onProxyResult?.invoke(
                false,
                "Proxy not supported by this device's WebView " +
                    "(PROXY_OVERRIDE unavailable) — traffic is direct.",
            )
            return
        }
        val controller = ProxyController.getInstance()
        when {
            !pacUrl.isNullOrBlank() -> onProxyResult?.invoke(
                false,
                "PAC proxy URLs are not supported in Light mode; " +
                    "use an http/https/socks5 proxy profile.",
            )
            proxyServer.isNullOrBlank() -> runCatching {
                controller.clearProxyOverride(mainExecutor) {
                    onProxyResult?.invoke(true, "Proxy cleared — direct connection.")
                }
            }.onFailure { e ->
                onProxyResult?.invoke(false, "Failed to clear proxy: ${e.message}")
            }
            else -> {
                val rule = normalizeProxyRule(proxyServer.trim())
                if (rule == null) {
                    onProxyResult?.invoke(
                        false,
                        "Unsupported proxy format: $proxyServer " +
                            "(use http://, https:// or socks5://host:port)",
                    )
                    return
                }
                runCatching {
                    val config = ProxyConfig.Builder()
                        .addProxyRule(rule)
                        .addBypassRule("localhost")
                        .addBypassRule("127.0.0.1")
                        .build()
                    controller.setProxyOverride(config, mainExecutor) {
                        onProxyResult?.invoke(true, "Proxy applied: $rule")
                        views.values.forEach { it.reload() }
                    }
                }.onFailure { e ->
                    onProxyResult?.invoke(false, "Failed to apply proxy: ${e.message}")
                }
            }
        }
    }

    private fun normalizeProxyRule(server: String): String? {
        val uri = runCatching { Uri.parse(server) }.getOrNull() ?: return null
        val host = uri.host ?: return null
        val scheme = when (uri.scheme?.lowercase()) {
            "http" -> "http"
            "https" -> "https"
            "socks5", "socks", "socks4" -> "socks5"
            else -> return null
        }
        val port = uri.port.takeIf { it > 0 }
            ?: when (scheme) { "https" -> 443; "socks5" -> 1080; else -> 80 }
        return "$scheme://$host:$port"
    }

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
