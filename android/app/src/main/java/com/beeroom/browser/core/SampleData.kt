package com.beeroom.browser.core

/**
 * SAMPLE DATA — clearly marked, replaceable.
 *
 * Everything in this file is placeholder content so every screen can be
 * exercised before the Rust core / Chromium engine are linked. When
 * [RustBridge.isAvailable] is true, [com.beeroom.browser.ui.AppViewModel]
 * should hydrate from the bridge instead (bookmarks.list, history.list,
 * proxy.list, extensions.list, settings.get, session.snapshot, ...) and
 * this file can be deleted. Nothing here pretends to be live data: the
 * UI shows a "sample data" badge whenever the bridge is unavailable.
 */
object SampleData {

    data class Shortcut(val title: String, val url: String)

    val shortcuts = listOf(
        Shortcut("DuckDuckGo", "https://duckduckgo.com"),
        Shortcut("Wikipedia", "https://wikipedia.org"),
        Shortcut("GitHub", "https://github.com"),
        Shortcut("YouTube", "https://youtube.com"),
        Shortcut("Hacker News", "https://news.ycombinator.com"),
        Shortcut("MDN", "https://developer.mozilla.org"),
        Shortcut("Rust", "https://www.rust-lang.org"),
        Shortcut("Kotlin", "https://kotlinlang.org"),
    )

    private const val NOW = 1_766_000_000_000L // fixed stamp; UI formats relatively
    private const val HOUR = 3_600_000L

    val tabs = listOf(
        TabUi(1, "BeeRoom — start", "beeroom://start", group = "Dev"),
        TabUi(2, "Rust Programming Language", "https://www.rust-lang.org", group = "Dev"),
        TabUi(3, "Jetpack Compose", "https://developer.android.com/jetpack/compose", group = "Dev"),
        TabUi(4, "Wikipedia", "https://wikipedia.org"),
        TabUi(5, "Private session", "https://duckduckgo.com", isPrivate = true),
        TabUi(6, "Chromium docs", "https://www.chromium.org/developers/", group = "Research", isPinned = true),
    )

    val bookmarks = listOf(
        Bookmark(1, "Rust book", "https://doc.rust-lang.org/book/", "Dev", NOW - 26 * HOUR),
        Bookmark(2, "Compose samples", "https://github.com/android/compose-samples", "Dev", NOW - 50 * HOUR),
        Bookmark(3, "Wikipedia", "https://wikipedia.org", "Bookmarks bar", NOW - 90 * HOUR),
        Bookmark(4, "DuckDuckGo", "https://duckduckgo.com", "Bookmarks bar", NOW - 120 * HOUR),
        Bookmark(5, "Chromium source search", "https://source.chromium.org", "Research", NOW - 200 * HOUR),
    )

    val history = listOf(
        HistoryEntry(1, "Rust Programming Language", "https://www.rust-lang.org", NOW - HOUR / 2, 4),
        HistoryEntry(2, "Jetpack Compose — Android Developers", "https://developer.android.com/jetpack/compose", NOW - 2 * HOUR, 7),
        HistoryEntry(3, "Wikipedia, the free encyclopedia", "https://wikipedia.org", NOW - 5 * HOUR, 2),
        HistoryEntry(4, "Hacker News", "https://news.ycombinator.com", NOW - 26 * HOUR, 11),
        HistoryEntry(5, "MDN Web Docs", "https://developer.mozilla.org", NOW - 50 * HOUR, 3),
    )

    val downloads = listOf(
        DownloadItem(1, "beeroom-core-arm64.tar.gz", "https://example.com/beeroom-core-arm64.tar.gz",
            DownloadState.DOWNLOADING, receivedBytes = 48_000_000, totalBytes = 120_000_000),
        DownloadItem(2, "chromium-notes.pdf", "https://example.com/chromium-notes.pdf",
            DownloadState.PAUSED, receivedBytes = 2_100_000, totalBytes = 8_400_000),
        DownloadItem(3, "wallpaper-pack.zip", "https://example.com/wallpaper-pack.zip",
            DownloadState.COMPLETED, receivedBytes = 25_000_000, totalBytes = 25_000_000),
        DownloadItem(4, "broken-mirror.iso", "https://example.com/broken-mirror.iso",
            DownloadState.FAILED, receivedBytes = 900_000, totalBytes = null, error = "Connection reset"),
        DownloadItem(5, "queued-fonts.zip", "https://example.com/queued-fonts.zip",
            DownloadState.QUEUED),
    )

    val proxies = listOf(
        ProxyProfileUi(1, "Home SOCKS5", ProxyProtocol.SOCKS5, "127.0.0.1", 1080,
            enabled = false, status = ProxyStatus.OK, latencyMs = 12),
        ProxyProfileUi(2, "VPS HTTP", ProxyProtocol.HTTP, "proxy.example.com", 8080,
            username = "bee", status = ProxyStatus.UNTESTED),
        ProxyProfileUi(3, "Old relay", ProxyProtocol.SOCKS4, "relay.example.net", 4145,
            status = ProxyStatus.FAILED),
    )

    val extensions = listOf(
        ExtensionUi(
            id = "ublock-lite-sample", name = "uBlock Origin Lite (sample)", version = "2024.1",
            description = "Content blocker. Sample entry until the extension runtime lands.",
            enabled = true,
            permissions = listOf("declarativeNetRequest", "storage"),
            hostPermissions = listOf("<all_urls>"),
            compatibility = ExtensionCompatibility.PARTIAL,
            unsupportedApis = listOf("webRequestBlocking"),
        ),
        ExtensionUi(
            id = "dark-reader-sample", name = "Dark Reader (sample)", version = "4.9",
            description = "Dark mode for every site. Sample entry.",
            enabled = false,
            permissions = listOf("storage", "scripting", "tabs"),
            hostPermissions = listOf("<all_urls>"),
            compatibility = ExtensionCompatibility.FULL,
        ),
        ExtensionUi(
            id = "unpacked-dev", name = "My unpacked extension", version = "0.1.0",
            description = "Loaded from a local folder in developer mode.",
            enabled = true,
            permissions = listOf("activeTab"),
            compatibility = ExtensionCompatibility.UNSUPPORTED,
            unsupportedApis = listOf("sidePanel", "offscreen"),
            fromUnpacked = true,
        ),
    )

    val consoleLog = listOf(
        ConsoleEntry(1, ConsoleLevel.INFO, "BeeRoom DevTools attached (sample session)", "beeroom", NOW),
        ConsoleEntry(2, ConsoleLevel.LOG, "document.title = \"Example Domain\"", "console", NOW),
        ConsoleEntry(3, ConsoleLevel.WARN, "Mixed content will be blocked by HTTPS-only mode", "security", NOW),
        ConsoleEntry(4, ConsoleLevel.ERROR, "Failed to load resource: net::ERR_NAME_NOT_RESOLVED", "network", NOW),
        ConsoleEntry(5, ConsoleLevel.DEBUG, "tab 2 layout 412x915 @2.625", "engine", NOW),
    )

    /** Sample DOM shown until the engine exposes a real tree via CDP. */
    val domTree = DomNode(
        tag = "html", attributes = "lang=\"en\"",
        children = listOf(
            DomNode("head", children = listOf(
                DomNode("title", text = "Example Domain"),
                DomNode("meta", attributes = "charset=\"utf-8\""),
            )),
            DomNode("body", children = listOf(
                DomNode("div", attributes = "id=\"app\" class=\"shell\"", children = listOf(
                    DomNode("h1", text = "Example Domain"),
                    DomNode("p", text = "This domain is for use in illustrative examples."),
                    DomNode("a", attributes = "href=\"https://www.iana.org/domains/example\"", text = "More information…"),
                )),
            )),
        ),
    )

    val networkRequests = listOf(
        NetworkRequest(1, "GET", "https://example.com/", 200, "document", 1_256, 84),
        NetworkRequest(2, "GET", "https://example.com/style.css", 200, "stylesheet", 4_096, 31),
        NetworkRequest(3, "GET", "https://example.com/app.js", 304, "script", 0, 12),
        NetworkRequest(4, "POST", "https://example.com/api/ping", 204, "fetch", 128, 47),
        NetworkRequest(5, "GET", "https://example.com/favicon.ico", 404, "image", 0, 19),
    )

    val storageSections = listOf(
        StorageSection("Local storage (sample origin)", listOf(
            "theme" to "amoled", "lastVisit" to "sample", "prefs.v1" to "{\"glass\":true}",
        )),
        StorageSection("Session storage", listOf("tabState" to "sample")),
        StorageSection("Cookies", listOf("session" to "•••• (HttpOnly)", "prefs" to "lang=en")),
        StorageSection("IndexedDB", listOf("beeroom-cache" to "3 stores, ~1.2 MB (sample)")),
        StorageSection("Cache storage", listOf("runtime-v1" to "42 entries (sample)")),
    )

    val sitePermissions = listOf(
        SitePermission("https://meet.example.com", camera = true, microphone = true, notifications = true),
        SitePermission("https://maps.example.com", location = true),
        SitePermission("https://news.example.com", notifications = false, cookies = false),
    )
}
