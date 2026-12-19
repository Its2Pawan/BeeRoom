package com.beeroom.browser.core

/**
 * UI-side models for the whole app. Persisted as JSON by [LocalStore];
 * field names mirror the Rust core modules where they overlap.
 */

// ---------------------------------------------------------------- tabs
data class TabUi(
    val id: Long,
    val title: String,
    val url: String,
    val group: String? = null,
    val isPrivate: Boolean = false,
    val isPinned: Boolean = false,
    /** Engine thumbnail handle; null until Chromium snapshots exist. */
    val thumbnailKey: String? = null,
)

// ------------------------------------------------------------ bookmarks
data class Bookmark(
    val id: Long,
    val title: String,
    val url: String,
    val folder: String = "Bookmarks bar",
    val addedAtEpochMs: Long = 0L,
)

// -------------------------------------------------------------- history
data class HistoryEntry(
    val id: Long,
    val title: String,
    val url: String,
    val visitedAtEpochMs: Long,
    val visitCount: Int = 1,
)

// ------------------------------------------------------------ downloads
enum class DownloadState { QUEUED, DOWNLOADING, PAUSED, COMPLETED, FAILED, CANCELLED }

data class DownloadItem(
    val id: Long,
    val filename: String,
    val url: String,
    val state: DownloadState,
    val receivedBytes: Long = 0L,
    val totalBytes: Long? = null,
    val error: String? = null,
) {
    /** 0f..1f, or null when the server sent no Content-Length. */
    val progress: Float?
        get() = totalBytes?.takeIf { it > 0 }?.let {
            (receivedBytes.toFloat() / it.toFloat()).coerceIn(0f, 1f)
        }
}

// ---------------------------------------------------------------- proxy
enum class ProxyProtocol(val wire: String) {
    HTTP("http"), HTTPS("https"), SOCKS4("socks4"), SOCKS5("socks5");

    companion object {
        fun fromWire(value: String): ProxyProtocol =
            entries.firstOrNull { it.wire.equals(value, ignoreCase = true) } ?: SOCKS5
    }
}

enum class ProxyStatus { UNTESTED, TESTING, OK, FAILED }

data class ProxyProfileUi(
    val id: Long,
    val name: String,
    val protocol: ProxyProtocol,
    val host: String,
    val port: Int,
    val username: String = "",
    val enabled: Boolean = false,
    val status: ProxyStatus = ProxyStatus.UNTESTED,
    val latencyMs: Long? = null,
) {
    /** Password is never held in UI state; Rust core redacts it too. */
    val endpoint: String get() = "${protocol.wire}://$host:$port"
}

// ----------------------------------------------------------- extensions
enum class ExtensionCompatibility { FULL, PARTIAL, UNSUPPORTED }

data class ExtensionUi(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val enabled: Boolean,
    val permissions: List<String>,
    val hostPermissions: List<String> = emptyList(),
    val compatibility: ExtensionCompatibility = ExtensionCompatibility.FULL,
    val unsupportedApis: List<String> = emptyList(),
    val fromUnpacked: Boolean = false,
)

/**
 * Userscript (Light mode's extension mechanism): JS injected into pages
 * whose URL matches [matchPattern] (glob, e.g. "*://*.example.com/*").
 */
data class UserScript(
    val id: String,
    val name: String,
    val matchPattern: String,
    val code: String,
    val enabled: Boolean = true,
)

// ------------------------------------------------------------- devtools
enum class ConsoleLevel { LOG, INFO, WARN, ERROR, DEBUG }

data class ConsoleEntry(
    val id: Long,
    val level: ConsoleLevel,
    val message: String,
    val source: String = "",
    val timestampEpochMs: Long = 0L,
)

data class DomNode(
    val tag: String,
    val attributes: String = "",
    val text: String = "",
    val children: List<DomNode> = emptyList(),
)

data class NetworkRequest(
    val id: Long,
    val method: String,
    val url: String,
    val status: Int,
    val type: String,
    val sizeBytes: Long,
    val durationMs: Long,
)

data class StorageSection(
    val title: String,
    val entries: List<Pair<String, String>>,
)

// -------------------------------------------------------------- privacy
enum class TrackingProtection { STANDARD, STRICT, OFF }

enum class ClearRange(val label: String) {
    LAST_HOUR("Last hour"), LAST_24H("Last 24 hours"),
    LAST_7D("Last 7 days"), LAST_4W("Last 4 weeks"), ALL_TIME("All time"),
}

data class SitePermission(
    val origin: String,
    val camera: Boolean = false,
    val microphone: Boolean = false,
    val location: Boolean = false,
    val notifications: Boolean = false,
    val javascript: Boolean = true,
    val cookies: Boolean = true,
)

// ------------------------------------------------------------- settings
enum class ToolbarPlacement { BOTTOM, TOP }
/**
 * Search engines — DuckDuckGo default; Brave Search, Mojeek and
 * SearXNG (own instance) next; Google/Bing only if the user wants
 * them. User's mood, user's choice.
 */
enum class SearchEngine(val label: String, val template: String) {
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q=%s"),
    BRAVE("Brave Search", "https://search.brave.com/search?q=%s"),
    MOJEEK("Mojeek", "https://www.mojeek.com/search?q=%s"),
    SEARXNG("SearXNG", "https://searx.be/search?q=%s"),
    GOOGLE("Google", "https://www.google.com/search?q=%s"),
    BING("Bing", "https://www.bing.com/search?q=%s"),
    CUSTOM("Custom", ""),
}

/**
 * Engine mode — user's choice.
 * CHROMIUM_FULL: BeeRoom's own Chromium fork (extensions, DevTools).
 * LIGHT: without Chromium — prebuilt/system engine, low-RAM build.
 * HONEST LABEL: Light is NOT full Chromium; the UI says so plainly.
 */
enum class EngineMode(val label: String, val description: String) {
    CHROMIUM_FULL(
        "Chromium (full)",
        "BeeRoom Chromium fork — extensions, DevTools, proxy in engine",
    ),
    LIGHT(
        "Light / without Chromium",
        "WebView engine, browsing works now, low RAM. Not full Chromium: " +
            "no Chromium extensions or DevTools",
    ),
}

data class SettingsState(
    // appearance
    val toolbarPlacement: ToolbarPlacement = ToolbarPlacement.BOTTOM,
    val showStartClock: Boolean = true,
    val compactTabs: Boolean = false,
    val fontScale: Float = 1.0f,
    // browser
    val engineMode: EngineMode = EngineMode.LIGHT, // default: browsing works on first open
    val restoreSession: Boolean = true,
    val openLinksInNewTab: Boolean = false,
    val desktopModeDefault: Boolean = false,
    val pullToRefresh: Boolean = true,
    val closeTabsOnExit: Boolean = false,
    /** Home page URL; "" means the BeeRoom start page. */
    val homepage: String = "",
    // search
    val searchEngine: SearchEngine = SearchEngine.DUCKDUCKGO,
    val customSearchTemplate: String = "",
    /** User's own SearXNG instance base URL ("" = public default). */
    val searxngInstance: String = "",
    val searchSuggestions: Boolean = true,
    val showRecentSearches: Boolean = true,
    // privacy
    val trackingProtection: TrackingProtection = TrackingProtection.STANDARD,
    val blockThirdPartyCookies: Boolean = true,
    val sendDoNotTrack: Boolean = false,
    val clearOnExit: Boolean = false,
    val privateByDefault: Boolean = false,
    // security
    val httpsOnly: Boolean = true,
    val safeBrowsing: Boolean = true,
    val warnOnInsecureForms: Boolean = true,
    val blockMixedContent: Boolean = true,
    // extensions
    val extensionsEnabled: Boolean = true,
    val extensionDevMode: Boolean = false,
    val autoUpdateExtensions: Boolean = true,
    // devtools
    val devToolsEnabled: Boolean = false,
    val devToolsLocalhostOnly: Boolean = true,
    val consolePersistLog: Boolean = false,
    val networkThrottling: String = "No throttling",
    // proxy
    val proxyEnabled: Boolean = false,
    val proxyDnsThroughProxy: Boolean = true,
    val proxyBypassLocal: Boolean = true,
    // downloads
    val askDownloadLocation: Boolean = false,
    val downloadWifiOnly: Boolean = false,
    val maxParallelDownloads: Int = 3,
    // advanced
    val hardwareAcceleration: Boolean = true,
    val preloadPages: Boolean = false,
    val javascriptEnabled: Boolean = true,
    val webGlEnabled: Boolean = true,
    val userAgentOverride: String = "",
    // storage
    val cacheLimitMb: Int = 512,
    val historyRetentionDays: Int = 90,
)

// ---------------------------------------------------------------- theme
enum class ThemeMode { AMOLED, DARK, LIGHT, SYSTEM }

data class ThemeSettings(
    // Default theme: white + sky blue (Boss's choice). AMOLED/dark stay options.
    val mode: ThemeMode = ThemeMode.LIGHT,
    val amoled: Boolean = false,
    /** ARGB accent (sky blue #2E9BE6). Stored as Long for JSON round-trip. */
    val accentArgb: Long = 0xFF2E9BE6,
    val glassBlurDp: Float = 18f,
    val glassTransparency: Float = 0.35f,
    val cornerRadiusDp: Float = 20f,
    val wallpaperPreset: String = "Sky blue",
    val toolbarPlacement: ToolbarPlacement = ToolbarPlacement.BOTTOM,
    val dynamicColor: Boolean = false,
)
