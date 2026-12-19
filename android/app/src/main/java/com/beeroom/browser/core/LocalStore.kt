package com.beeroom.browser.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Real on-device storage (SharedPreferences + org.json) for everything
 * the user creates or configures: tabs + active tab, bookmarks,
 * history, downloads metadata, proxies, userscripts, recently closed
 * tabs, extensions, site permissions, every [SettingsState] field and
 * every [ThemeSettings] field. Private tabs are never persisted.
 * Missing/corrupt values load as the model defaults.
 */
class LocalStore(context: Context) {
    private val prefs = context.getSharedPreferences("beeroom", Context.MODE_PRIVATE)

    data class Snapshot(
        val tabs: List<TabUi> = emptyList(),
        val activeTabId: Long? = null,
        val bookmarks: List<Bookmark> = emptyList(),
        val history: List<HistoryEntry> = emptyList(),
        val downloads: List<DownloadItem> = emptyList(),
        val proxies: List<ProxyProfileUi> = emptyList(),
        val userscripts: List<UserScript> = emptyList(),
        val recentlyClosed: List<TabUi> = emptyList(),
        val extensions: List<ExtensionUi> = emptyList(),
        val sitePermissions: List<SitePermission> = emptyList(),
        val settings: SettingsState = SettingsState(),
        val theme: ThemeSettings = ThemeSettings(),
    )

    // ------------------------------------------------------------- load
    fun load(): Snapshot {
        val settings = loadSettings()
        return Snapshot(
            tabs = loadTabs("tabs"),
            activeTabId = if (prefs.contains(KEY_ACTIVE_TAB)) {
                prefs.getLong(KEY_ACTIVE_TAB, -1L).takeIf { it >= 0 }
            } else null,
            bookmarks = loadBookmarks(),
            history = loadHistory(),
            downloads = loadDownloads(),
            proxies = loadProxies(),
            userscripts = loadUserScripts(),
            recentlyClosed = loadTabs("recentlyClosed").filter { !it.isPrivate }.take(20),
            extensions = loadExtensions(),
            sitePermissions = loadSitePermissions(),
            settings = settings,
            theme = loadTheme(settings),
        )
    }

    private fun arr(key: String): JSONArray =
        runCatching { JSONArray(prefs.getString(key, "[]") ?: "[]") }
            .getOrDefault(JSONArray())

    private fun obj(key: String): JSONObject? =
        prefs.getString(key, null)?.let {
            runCatching { JSONObject(it) }.getOrNull()
        }

    private fun JSONObject.strOrNull(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key).ifBlank { null }

    private fun JSONObject.longOrNull(key: String): Long? =
        if (!has(key) || isNull(key)) null else optLong(key)

    private fun JSONObject.stringList(key: String): List<String> {
        val a = optJSONArray(key) ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optString(it).ifBlank { null } }
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        name?.let { runCatching { enumValueOf<T>(it) }.getOrNull() } ?: default

    private fun loadTabs(key: String): List<TabUi> {
        val a = arr(key)
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            TabUi(
                id = o.optLong("id", i + 1L),
                title = o.optString("title", "New tab"),
                url = o.optString("url", "beeroom://start"),
                group = o.strOrNull("group"),
                isPrivate = o.optBoolean("isPrivate", false),
                isPinned = o.optBoolean("isPinned", false),
                thumbnailKey = o.strOrNull("thumbnailKey"),
            )
        }
    }

    private fun loadBookmarks(): List<Bookmark> {
        val a = arr("bookmarks")
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            Bookmark(
                id = o.optLong("id"),
                title = o.optString("title"),
                url = o.optString("url"),
                folder = o.optString("folder", "Bookmarks bar"),
                addedAtEpochMs = o.optLong("addedAt"),
            )
        }.filter { it.url.isNotBlank() }
    }

    private fun loadHistory(): List<HistoryEntry> {
        val a = arr("history")
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            HistoryEntry(
                id = o.optLong("id"),
                title = o.optString("title"),
                url = o.optString("url"),
                visitedAtEpochMs = o.optLong("at"),
                visitCount = o.optInt("count", 1).coerceAtLeast(1),
            )
        }.filter { it.url.isNotBlank() }.take(500)
    }

    private fun loadDownloads(): List<DownloadItem> {
        val a = arr("downloads")
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            DownloadItem(
                id = o.optLong("id"),
                filename = o.optString("filename"),
                url = o.optString("url"),
                state = enumOr(o.optString("state"), DownloadState.QUEUED),
                receivedBytes = o.optLong("receivedBytes"),
                totalBytes = o.longOrNull("totalBytes"),
                error = o.strOrNull("error"),
            )
        }.filter { it.url.isNotBlank() }
    }

    private fun loadProxies(): List<ProxyProfileUi> {
        val a = arr("proxies")
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            ProxyProfileUi(
                id = o.optLong("id"),
                name = o.optString("name"),
                protocol = ProxyProtocol.fromWire(o.optString("protocol", "socks5")),
                host = o.optString("host"),
                port = o.optInt("port"),
                username = o.optString("username"),
                enabled = o.optBoolean("enabled", false),
                // A test never survives process death.
                status = enumOr(o.optString("status"), ProxyStatus.UNTESTED)
                    .takeIf { it != ProxyStatus.TESTING } ?: ProxyStatus.UNTESTED,
                latencyMs = o.longOrNull("latencyMs"),
            )
        }.filter { it.host.isNotBlank() }
    }

    private fun loadUserScripts(): List<UserScript> {
        val a = arr("userscripts")
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            UserScript(
                id = o.optString("id"),
                name = o.optString("name"),
                matchPattern = o.optString("matchPattern", "*://*/*"),
                code = o.optString("code"),
                enabled = o.optBoolean("enabled", true),
            )
        }.filter { it.id.isNotBlank() && it.code.isNotBlank() }
    }

    private fun loadExtensions(): List<ExtensionUi> {
        val a = arr("extensions")
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            ExtensionUi(
                id = o.optString("id"),
                name = o.optString("name"),
                version = o.optString("version"),
                description = o.optString("description"),
                enabled = o.optBoolean("enabled", true),
                permissions = o.stringList("permissions"),
                hostPermissions = o.stringList("hostPermissions"),
                compatibility = enumOr(
                    o.optString("compatibility"), ExtensionCompatibility.FULL,
                ),
                unsupportedApis = o.stringList("unsupportedApis"),
                fromUnpacked = o.optBoolean("fromUnpacked", false),
            )
        }.filter { it.id.isNotBlank() }
    }

    private fun loadSitePermissions(): List<SitePermission> {
        val a = arr("sitePermissions")
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val d = SitePermission(o.optString("origin"))
            d.copy(
                camera = o.optBoolean("camera", d.camera),
                microphone = o.optBoolean("microphone", d.microphone),
                location = o.optBoolean("location", d.location),
                notifications = o.optBoolean("notifications", d.notifications),
                javascript = o.optBoolean("javascript", d.javascript),
                cookies = o.optBoolean("cookies", d.cookies),
            )
        }.filter { it.origin.isNotBlank() }
    }

    private fun loadSettings(): SettingsState {
        val d = SettingsState()
        val o = obj("settings") ?: return d.copy(
            // Pre-JSON installs only stored these two keys.
            engineMode = enumOr(prefs.getString("engineMode", null), d.engineMode),
            searchEngine = enumOr(prefs.getString("searchEngine", null), d.searchEngine),
        )
        return SettingsState(
            toolbarPlacement = enumOr(o.optString("toolbarPlacement"), d.toolbarPlacement),
            showStartClock = o.optBoolean("showStartClock", d.showStartClock),
            compactTabs = o.optBoolean("compactTabs", d.compactTabs),
            fontScale = o.optDouble("fontScale", d.fontScale.toDouble()).toFloat(),
            engineMode = enumOr(o.optString("engineMode"), d.engineMode),
            restoreSession = o.optBoolean("restoreSession", d.restoreSession),
            openLinksInNewTab = o.optBoolean("openLinksInNewTab", d.openLinksInNewTab),
            desktopModeDefault = o.optBoolean("desktopModeDefault", d.desktopModeDefault),
            pullToRefresh = o.optBoolean("pullToRefresh", d.pullToRefresh),
            closeTabsOnExit = o.optBoolean("closeTabsOnExit", d.closeTabsOnExit),
            homepage = o.optString("homepage", d.homepage),
            searchEngine = enumOr(o.optString("searchEngine"), d.searchEngine),
            customSearchTemplate = o.optString("customSearchTemplate", d.customSearchTemplate),
            searxngInstance = o.optString("searxngInstance", d.searxngInstance),
            searchSuggestions = o.optBoolean("searchSuggestions", d.searchSuggestions),
            showRecentSearches = o.optBoolean("showRecentSearches", d.showRecentSearches),
            trackingProtection = enumOr(o.optString("trackingProtection"), d.trackingProtection),
            blockThirdPartyCookies = o.optBoolean(
                "blockThirdPartyCookies", d.blockThirdPartyCookies,
            ),
            sendDoNotTrack = o.optBoolean("sendDoNotTrack", d.sendDoNotTrack),
            clearOnExit = o.optBoolean("clearOnExit", d.clearOnExit),
            privateByDefault = o.optBoolean("privateByDefault", d.privateByDefault),
            httpsOnly = o.optBoolean("httpsOnly", d.httpsOnly),
            safeBrowsing = o.optBoolean("safeBrowsing", d.safeBrowsing),
            warnOnInsecureForms = o.optBoolean("warnOnInsecureForms", d.warnOnInsecureForms),
            blockMixedContent = o.optBoolean("blockMixedContent", d.blockMixedContent),
            extensionsEnabled = o.optBoolean("extensionsEnabled", d.extensionsEnabled),
            extensionDevMode = o.optBoolean("extensionDevMode", d.extensionDevMode),
            autoUpdateExtensions = o.optBoolean("autoUpdateExtensions", d.autoUpdateExtensions),
            devToolsEnabled = o.optBoolean("devToolsEnabled", d.devToolsEnabled),
            devToolsLocalhostOnly = o.optBoolean("devToolsLocalhostOnly", d.devToolsLocalhostOnly),
            consolePersistLog = o.optBoolean("consolePersistLog", d.consolePersistLog),
            networkThrottling = o.optString("networkThrottling", d.networkThrottling),
            proxyEnabled = o.optBoolean("proxyEnabled", d.proxyEnabled),
            proxyDnsThroughProxy = o.optBoolean("proxyDnsThroughProxy", d.proxyDnsThroughProxy),
            proxyBypassLocal = o.optBoolean("proxyBypassLocal", d.proxyBypassLocal),
            askDownloadLocation = o.optBoolean("askDownloadLocation", d.askDownloadLocation),
            downloadWifiOnly = o.optBoolean("downloadWifiOnly", d.downloadWifiOnly),
            maxParallelDownloads = o.optInt("maxParallelDownloads", d.maxParallelDownloads),
            hardwareAcceleration = o.optBoolean("hardwareAcceleration", d.hardwareAcceleration),
            preloadPages = o.optBoolean("preloadPages", d.preloadPages),
            javascriptEnabled = o.optBoolean("javascriptEnabled", d.javascriptEnabled),
            webGlEnabled = o.optBoolean("webGlEnabled", d.webGlEnabled),
            userAgentOverride = o.optString("userAgentOverride", d.userAgentOverride),
            cacheLimitMb = o.optInt("cacheLimitMb", d.cacheLimitMb),
            historyRetentionDays = o.optInt("historyRetentionDays", d.historyRetentionDays),
        )
    }

    private fun loadTheme(settings: SettingsState): ThemeSettings {
        val d = ThemeSettings()
        val o = obj("theme") ?: return d.copy(
            // Pre-JSON installs only stored these two keys.
            mode = enumOr(prefs.getString("themeMode", null), d.mode),
            accentArgb = prefs.getString("accentArgb", null)?.toLongOrNull() ?: d.accentArgb,
            toolbarPlacement = settings.toolbarPlacement,
        )
        return ThemeSettings(
            mode = enumOr(o.optString("mode"), d.mode),
            amoled = o.optBoolean("amoled", d.amoled),
            accentArgb = o.optLong("accentArgb", d.accentArgb),
            glassBlurDp = o.optDouble("glassBlurDp", d.glassBlurDp.toDouble()).toFloat(),
            glassTransparency = o.optDouble(
                "glassTransparency", d.glassTransparency.toDouble(),
            ).toFloat(),
            cornerRadiusDp = o.optDouble("cornerRadiusDp", d.cornerRadiusDp.toDouble()).toFloat(),
            wallpaperPreset = o.optString("wallpaperPreset", d.wallpaperPreset),
            toolbarPlacement = enumOr(o.optString("toolbarPlacement"), d.toolbarPlacement),
            dynamicColor = o.optBoolean("dynamicColor", d.dynamicColor),
        )
    }

    // ------------------------------------------------------------- save
    fun save(snapshot: Snapshot) {
        val editor = prefs.edit()
        editor.putString("tabs", tabsJson(snapshot.tabs.filter { !it.isPrivate }).toString())
        // Never persist a private tab as the one to restore into.
        val persistedActive = snapshot.tabs
            .firstOrNull { it.id == snapshot.activeTabId && !it.isPrivate }?.id
            ?: snapshot.tabs.firstOrNull { !it.isPrivate }?.id
        if (persistedActive != null) {
            editor.putLong(KEY_ACTIVE_TAB, persistedActive)
        } else {
            editor.remove(KEY_ACTIVE_TAB)
        }
        editor.putString("bookmarks", JSONArray().apply {
            snapshot.bookmarks.forEach {
                put(JSONObject().put("id", it.id).put("title", it.title).put("url", it.url)
                    .put("folder", it.folder).put("addedAt", it.addedAtEpochMs))
            }
        }.toString())
        editor.putString("history", JSONArray().apply {
            snapshot.history.take(500).forEach {
                put(JSONObject().put("id", it.id).put("title", it.title).put("url", it.url)
                    .put("at", it.visitedAtEpochMs).put("count", it.visitCount))
            }
        }.toString())
        editor.putString("downloads", JSONArray().apply {
            snapshot.downloads.forEach {
                put(JSONObject().put("id", it.id).put("filename", it.filename)
                    .put("url", it.url).put("state", it.state.name)
                    .put("receivedBytes", it.receivedBytes)
                    .put("totalBytes", it.totalBytes ?: JSONObject.NULL)
                    .put("error", it.error ?: JSONObject.NULL))
            }
        }.toString())
        editor.putString("proxies", JSONArray().apply {
            snapshot.proxies.forEach {
                put(JSONObject().put("id", it.id).put("name", it.name)
                    .put("protocol", it.protocol.wire).put("host", it.host)
                    .put("port", it.port).put("username", it.username)
                    .put("enabled", it.enabled).put("status", it.status.name)
                    .put("latencyMs", it.latencyMs ?: JSONObject.NULL))
            }
        }.toString())
        editor.putString("userscripts", JSONArray().apply {
            snapshot.userscripts.forEach {
                put(JSONObject().put("id", it.id).put("name", it.name)
                    .put("matchPattern", it.matchPattern).put("code", it.code)
                    .put("enabled", it.enabled))
            }
        }.toString())
        editor.putString(
            "recentlyClosed",
            tabsJson(snapshot.recentlyClosed.filter { !it.isPrivate }.take(20)).toString(),
        )
        editor.putString("extensions", JSONArray().apply {
            snapshot.extensions.forEach {
                put(JSONObject().put("id", it.id).put("name", it.name)
                    .put("version", it.version).put("description", it.description)
                    .put("enabled", it.enabled)
                    .put("permissions", JSONArray(it.permissions))
                    .put("hostPermissions", JSONArray(it.hostPermissions))
                    .put("compatibility", it.compatibility.name)
                    .put("unsupportedApis", JSONArray(it.unsupportedApis))
                    .put("fromUnpacked", it.fromUnpacked))
            }
        }.toString())
        editor.putString("sitePermissions", JSONArray().apply {
            snapshot.sitePermissions.forEach {
                put(JSONObject().put("origin", it.origin).put("camera", it.camera)
                    .put("microphone", it.microphone).put("location", it.location)
                    .put("notifications", it.notifications)
                    .put("javascript", it.javascript).put("cookies", it.cookies))
            }
        }.toString())
        editor.putString("settings", settingsJson(snapshot.settings).toString())
        editor.putString("theme", themeJson(snapshot.theme).toString())
        // Legacy keys, kept so older builds still read the basics.
        editor.putString("engineMode", snapshot.settings.engineMode.name)
        editor.putString("searchEngine", snapshot.settings.searchEngine.name)
        editor.putString("themeMode", snapshot.theme.mode.name)
        editor.putString("accentArgb", snapshot.theme.accentArgb.toString())
        editor.apply()
    }

    private fun tabsJson(tabs: List<TabUi>): JSONArray = JSONArray().apply {
        tabs.forEach {
            put(JSONObject().put("id", it.id).put("title", it.title).put("url", it.url)
                .put("group", it.group ?: JSONObject.NULL)
                .put("isPrivate", it.isPrivate).put("isPinned", it.isPinned)
                .put("thumbnailKey", it.thumbnailKey ?: JSONObject.NULL))
        }
    }

    private fun settingsJson(s: SettingsState): JSONObject = JSONObject()
        .put("toolbarPlacement", s.toolbarPlacement.name)
        .put("showStartClock", s.showStartClock)
        .put("compactTabs", s.compactTabs)
        .put("fontScale", s.fontScale.toDouble())
        .put("engineMode", s.engineMode.name)
        .put("restoreSession", s.restoreSession)
        .put("openLinksInNewTab", s.openLinksInNewTab)
        .put("desktopModeDefault", s.desktopModeDefault)
        .put("pullToRefresh", s.pullToRefresh)
        .put("closeTabsOnExit", s.closeTabsOnExit)
        .put("homepage", s.homepage)
        .put("searchEngine", s.searchEngine.name)
        .put("customSearchTemplate", s.customSearchTemplate)
        .put("searxngInstance", s.searxngInstance)
        .put("searchSuggestions", s.searchSuggestions)
        .put("showRecentSearches", s.showRecentSearches)
        .put("trackingProtection", s.trackingProtection.name)
        .put("blockThirdPartyCookies", s.blockThirdPartyCookies)
        .put("sendDoNotTrack", s.sendDoNotTrack)
        .put("clearOnExit", s.clearOnExit)
        .put("privateByDefault", s.privateByDefault)
        .put("httpsOnly", s.httpsOnly)
        .put("safeBrowsing", s.safeBrowsing)
        .put("warnOnInsecureForms", s.warnOnInsecureForms)
        .put("blockMixedContent", s.blockMixedContent)
        .put("extensionsEnabled", s.extensionsEnabled)
        .put("extensionDevMode", s.extensionDevMode)
        .put("autoUpdateExtensions", s.autoUpdateExtensions)
        .put("devToolsEnabled", s.devToolsEnabled)
        .put("devToolsLocalhostOnly", s.devToolsLocalhostOnly)
        .put("consolePersistLog", s.consolePersistLog)
        .put("networkThrottling", s.networkThrottling)
        .put("proxyEnabled", s.proxyEnabled)
        .put("proxyDnsThroughProxy", s.proxyDnsThroughProxy)
        .put("proxyBypassLocal", s.proxyBypassLocal)
        .put("askDownloadLocation", s.askDownloadLocation)
        .put("downloadWifiOnly", s.downloadWifiOnly)
        .put("maxParallelDownloads", s.maxParallelDownloads)
        .put("hardwareAcceleration", s.hardwareAcceleration)
        .put("preloadPages", s.preloadPages)
        .put("javascriptEnabled", s.javascriptEnabled)
        .put("webGlEnabled", s.webGlEnabled)
        .put("userAgentOverride", s.userAgentOverride)
        .put("cacheLimitMb", s.cacheLimitMb)
        .put("historyRetentionDays", s.historyRetentionDays)

    private fun themeJson(t: ThemeSettings): JSONObject = JSONObject()
        .put("mode", t.mode.name)
        .put("amoled", t.amoled)
        .put("accentArgb", t.accentArgb)
        .put("glassBlurDp", t.glassBlurDp.toDouble())
        .put("glassTransparency", t.glassTransparency.toDouble())
        .put("cornerRadiusDp", t.cornerRadiusDp.toDouble())
        .put("wallpaperPreset", t.wallpaperPreset)
        .put("toolbarPlacement", t.toolbarPlacement.name)
        .put("dynamicColor", t.dynamicColor)

    private companion object {
        const val KEY_ACTIVE_TAB = "activeTabId"
    }
}
