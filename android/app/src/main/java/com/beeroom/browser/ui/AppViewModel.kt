package com.beeroom.browser.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.beeroom.browser.core.LocalStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.beeroom.browser.core.Bookmark
import com.beeroom.browser.core.ClearRange
import com.beeroom.browser.core.ConsoleEntry
import com.beeroom.browser.core.ConsoleLevel
import com.beeroom.browser.core.DownloadItem
import com.beeroom.browser.core.DownloadState
import com.beeroom.browser.core.ExtensionUi
import com.beeroom.browser.core.HistoryEntry
import com.beeroom.browser.core.ProxyProfileUi
import com.beeroom.browser.core.ProxyStatus
import com.beeroom.browser.core.RustBridge
import com.beeroom.browser.core.SettingsState
import com.beeroom.browser.core.SitePermission
import com.beeroom.browser.core.TabUi
import com.beeroom.browser.core.ThemeSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Whole-app UI state. One StateFlow keeps manual navigation simple. */
data class AppState(
    val screen: Screen = Screen.Start,
    // Real local data (LocalStore), not sample data.
    val tabs: List<TabUi> = listOf(TabUi(1, "BeeRoom — start", "beeroom://start")),
    val activeTabId: Long = 1L,
    val bookmarks: List<Bookmark> = emptyList(),
    val history: List<HistoryEntry> = emptyList(),
    val downloads: List<DownloadItem> = emptyList(),
    val proxies: List<ProxyProfileUi> = emptyList(),
    val extensions: List<ExtensionUi> = emptyList(),
    val settings: SettingsState = SettingsState(),
    val theme: ThemeSettings = ThemeSettings(),
    val consoleLog: List<ConsoleEntry> = emptyList(),
    val sitePermissions: List<SitePermission> = emptyList(),
    /** Browsing data is live/local; badge only for unlinked-core screens. */
    val usingSampleData: Boolean = false,
    val statusMessage: String? = null,
) {
    val activeTab: TabUi? get() = tabs.firstOrNull { it.id == activeTabId }
}

/**
 * State holder for every screen. Mutations update local state first
 * (optimistic UI) and then fire the matching RustBridge command; when
 * the core is not linked the bridge returns a failure Result which is
 * surfaced in [AppState.statusMessage] instead of being hidden.
 */
class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val store = LocalStore(app.applicationContext)

    private val _state = MutableStateFlow(loadInitial())
    val state: StateFlow<AppState> = _state.asStateFlow()

    private fun loadInitial(): AppState {
        val snap = store.load()
        val base = AppState()
        val tabs = snap.tabs.ifEmpty { base.tabs }
        return base.copy(
            tabs = tabs,
            activeTabId = tabs.first().id,
            bookmarks = snap.bookmarks,
            history = snap.history,
            settings = base.settings.copy(
                engineMode = snap.engineMode ?: base.settings.engineMode,
                searchEngine = snap.searchEngine ?: base.settings.searchEngine,
            ),
            theme = base.theme.copy(
                mode = snap.themeMode ?: base.theme.mode,
                accentArgb = snap.accentArgb ?: base.theme.accentArgb,
            ),
        )
    }

    init {
        // Persist real user data (debounced). Private tabs excluded in store.
        viewModelScope.launch {
            _state.collect { s ->
                delay(400)
                store.save(s.tabs, s.bookmarks, s.history, s.settings, s.theme)
            }
        }
    }

    private var nextId = 10_000L
    private fun newId(): Long = nextId++

    private fun report(result: Result<String>, ok: String) {
        _state.update {
            it.copy(
                statusMessage = result.fold(
                    onSuccess = { ok },
                    onFailure = { e -> "Core unavailable — change kept locally only. (${e.message})" },
                ),
            )
        }
    }

    fun clearStatus() = _state.update { it.copy(statusMessage = null) }

    // ---------------------------------------------------------- navigation
    fun navigate(screen: Screen) = _state.update { it.copy(screen = screen) }

    fun openUrl(url: String) {
        val target = RustBridge.omnibox(url).getOrNull()
            ?.let { runCatching { org.json.JSONObject(it).optString("url") }.getOrNull() }
            ?.takeIf { it.isNotBlank() } ?: guessUrl(url)
        _state.update { s ->
            val tabs = s.tabs.map {
                if (it.id == s.activeTabId) it.copy(url = target, title = hostOf(target)) else it
            }
            s.copy(
                tabs = tabs,
                screen = Screen.Browser,
                history = listOf(
                    HistoryEntry(newId(), hostOf(target), target, System.currentTimeMillis()),
                ) + s.history,
            )
        }
    }

    private fun guessUrl(input: String): String {
        val trimmed = input.trim()
        return when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") ||
                trimmed.startsWith("beeroom://") -> trimmed
            trimmed.contains('.') && !trimmed.contains(' ') -> "https://$trimmed"
            else -> {
                val template = _state.value.settings.searchEngine.template
                    .ifBlank { "https://duckduckgo.com/?q=%s" }
                template.replace("%s", java.net.URLEncoder.encode(trimmed, "UTF-8"))
            }
        }
    }

    private fun hostOf(url: String): String =
        url.removePrefix("https://").removePrefix("http://").substringBefore('/')

    /** Live page state from the engine (url/title after navigation). */
    fun updateTabPage(tabId: Long, url: String, title: String) {
        if (url.isBlank()) return
        _state.update { s ->
            s.copy(tabs = s.tabs.map {
                if (it.id == tabId) it.copy(
                    url = url,
                    title = title.ifBlank { hostOf(url) },
                ) else it
            })
        }
    }

    // ---------------------------------------------------------------- tabs
    fun newTab(private: Boolean = false) {
        val tab = TabUi(newId(), if (private) "Private tab" else "New tab",
            "beeroom://start", isPrivate = private)
        _state.update { it.copy(tabs = it.tabs + tab, activeTabId = tab.id, screen = Screen.Start) }
        report(RustBridge.tabOpen(tab.url, private), "Tab opened")
    }

    fun selectTab(id: Long) = _state.update {
        it.copy(activeTabId = id, screen = Screen.Browser)
    }

    fun closeTab(id: Long) {
        _state.update { s ->
            val remaining = s.tabs.filterNot { it.id == id }
            s.copy(
                tabs = remaining,
                activeTabId = if (s.activeTabId == id) {
                    remaining.lastOrNull()?.id ?: s.activeTabId
                } else s.activeTabId,
            )
        }
        RustBridge.tabClose(id)
    }

    fun setTabGroup(id: Long, group: String?) {
        _state.update { s ->
            s.copy(tabs = s.tabs.map { if (it.id == id) it.copy(group = group) else it })
        }
        RustBridge.tabSetGroup(id, group)
    }

    // ----------------------------------------------------------- bookmarks
    fun addBookmark(title: String, url: String, folder: String = "Bookmarks bar") {
        _state.update {
            it.copy(bookmarks = listOf(
                Bookmark(newId(), title, url, folder, System.currentTimeMillis()),
            ) + it.bookmarks)
        }
        report(RustBridge.bookmarkAdd(title, url, folder), "Bookmark added")
    }

    fun removeBookmark(id: Long) {
        _state.update { s -> s.copy(bookmarks = s.bookmarks.filterNot { it.id == id }) }
        RustBridge.bookmarkRemove(id)
    }

    // ------------------------------------------------------------- history
    fun removeHistory(id: Long) =
        _state.update { s -> s.copy(history = s.history.filterNot { it.id == id }) }

    fun clearHistory(range: ClearRange) {
        val cutoff = when (range) {
            ClearRange.LAST_HOUR -> System.currentTimeMillis() - 3_600_000L
            ClearRange.LAST_24H -> System.currentTimeMillis() - 86_400_000L
            ClearRange.LAST_7D -> System.currentTimeMillis() - 604_800_000L
            ClearRange.LAST_4W -> System.currentTimeMillis() - 2_419_200_000L
            ClearRange.ALL_TIME -> Long.MIN_VALUE
        }
        _state.update { s ->
            s.copy(history = s.history.filter { it.visitedAtEpochMs < cutoff })
        }
        report(RustBridge.historyClear(range), "History cleared (${range.label})")
    }

    // ----------------------------------------------------------- downloads
    fun setDownloadState(id: Long, state: DownloadState) {
        _state.update { s ->
            s.copy(downloads = s.downloads.map {
                if (it.id == id) it.copy(state = state, error = null) else it
            })
        }
        val result = when (state) {
            DownloadState.PAUSED -> RustBridge.downloadPause(id)
            DownloadState.DOWNLOADING -> RustBridge.downloadResume(id)
            DownloadState.CANCELLED -> RustBridge.downloadCancel(id)
            else -> Result.success("ok")
        }
        report(result, "Download ${state.name.lowercase()}")
    }

    fun removeDownload(id: Long) =
        _state.update { s -> s.copy(downloads = s.downloads.filterNot { it.id == id }) }

    // --------------------------------------------------------------- proxy
    fun upsertProxy(profile: ProxyProfileUi) {
        _state.update { s ->
            val exists = s.proxies.any { it.id == profile.id }
            s.copy(proxies = if (exists) {
                s.proxies.map { if (it.id == profile.id) profile else it }
            } else s.proxies + profile.copy(id = newId()))
        }
        report(
            RustBridge.proxyAdd(
                """{"name":"${profile.name}","protocol":"${profile.protocol.wire}",""" +
                    """"host":"${profile.host}","port":${profile.port}}""",
            ),
            "Proxy saved",
        )
    }

    fun removeProxy(id: Long) {
        _state.update { s -> s.copy(proxies = s.proxies.filterNot { it.id == id }) }
        RustBridge.proxyRemove(id)
    }

    fun setProxyEnabled(id: Long, enabled: Boolean) {
        // One active proxy at a time, matching proxy.rs `active` profile.
        _state.update { s ->
            s.copy(proxies = s.proxies.map {
                it.copy(enabled = enabled && it.id == id)
            })
        }
        report(RustBridge.proxySetEnabled(id, enabled),
            if (enabled) "Proxy enabled" else "Proxy disabled")
    }

    fun testProxy(id: Long) {
        _state.update { s ->
            s.copy(proxies = s.proxies.map {
                if (it.id == id) it.copy(status = ProxyStatus.TESTING) else it
            })
        }
        // Real latency comes from proxy.rs test_latency via the bridge.
        // Unlinked core => honest FAILED state, never a fake ping.
        val result = RustBridge.proxyTest(id)
        _state.update { s ->
            s.copy(proxies = s.proxies.map {
                if (it.id != id) it else if (result.isSuccess) {
                    it.copy(status = ProxyStatus.OK,
                        latencyMs = result.getOrNull()?.toLongOrNull())
                } else it.copy(status = ProxyStatus.FAILED, latencyMs = null)
            })
        }
        if (result.isFailure) report(result, "")
    }

    // ---------------------------------------------------------- extensions
    fun setExtensionEnabled(id: String, enabled: Boolean) {
        _state.update { s ->
            s.copy(extensions = s.extensions.map {
                if (it.id == id) it.copy(enabled = enabled) else it
            })
        }
        RustBridge.extensionSetEnabled(id, enabled)
    }

    fun removeExtension(id: String) {
        _state.update { s -> s.copy(extensions = s.extensions.filterNot { it.id == id }) }
        RustBridge.extensionRemove(id)
    }

    fun installUnpacked(path: String) {
        report(RustBridge.extensionInstallUnpacked(path), "Unpacked extension installed")
    }

    // ------------------------------------------------------ settings/theme
    fun updateSettings(transform: (SettingsState) -> SettingsState) {
        _state.update { it.copy(settings = transform(it.settings)) }
        RustBridge.settingsSet(_state.value.settings.toString())
    }

    fun updateTheme(transform: (ThemeSettings) -> ThemeSettings) {
        _state.update { s ->
            val theme = transform(s.theme)
            s.copy(
                theme = theme,
                settings = s.settings.copy(toolbarPlacement = theme.toolbarPlacement),
            )
        }
        RustBridge.themeSet(_state.value.theme.toString())
    }

    // ------------------------------------------------------------ devtools
    fun addConsole(level: ConsoleLevel, message: String) {
        _state.update {
            it.copy(consoleLog = it.consoleLog + ConsoleEntry(
                newId(), level, message, "console", System.currentTimeMillis(),
            ))
        }
    }

    fun clearConsole() = _state.update { it.copy(consoleLog = emptyList()) }

    // ------------------------------------------------------------- privacy
    fun updateSitePermission(updated: SitePermission) {
        _state.update { s ->
            s.copy(sitePermissions = s.sitePermissions.map {
                if (it.origin == updated.origin) updated else it
            })
        }
    }

    fun clearSiteData(planJson: String, label: String) {
        report(RustBridge.privacyClear(planJson), "Cleared: $label")
    }
}
