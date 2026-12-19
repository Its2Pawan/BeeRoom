package com.beeroom.browser.ui

import android.app.Application
import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.beeroom.browser.core.Bookmark
import com.beeroom.browser.core.ClearRange
import com.beeroom.browser.core.ConsoleEntry
import com.beeroom.browser.core.ConsoleLevel
import com.beeroom.browser.core.DownloadItem
import com.beeroom.browser.core.DownloadState
import com.beeroom.browser.core.ExtensionUi
import com.beeroom.browser.core.HistoryEntry
import com.beeroom.browser.core.LocalStore
import com.beeroom.browser.core.NetworkRequest
import com.beeroom.browser.core.ProxyProfileUi
import com.beeroom.browser.core.ProxyStatus
import com.beeroom.browser.core.SearchEngine
import com.beeroom.browser.core.SettingsState
import com.beeroom.browser.core.SitePermission
import com.beeroom.browser.core.TabUi
import com.beeroom.browser.core.ThemeSettings
import com.beeroom.browser.core.UserScript
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

/** Whole-app UI state. One StateFlow keeps manual navigation simple. */
data class AppState(
    val screen: Screen = Screen.Start,
    // Real local data (LocalStore). Empty lists mean nothing saved yet.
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
    val recentlyClosed: List<TabUi> = emptyList(),
    val userscripts: List<UserScript> = emptyList(),
    val networkRequests: List<NetworkRequest> = emptyList(),
    val statusMessage: String? = null,
) {
    val activeTab: TabUi? get() = tabs.firstOrNull { it.id == activeTabId }
}

/**
 * State holder for every screen. Local-first: every mutation updates
 * state and is persisted by [LocalStore]; downloads go through the
 * system [DownloadManager], proxy tests are real socket connects, and
 * cookie/cache clearing uses the platform WebView stores directly.
 */
class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val store = LocalStore(app.applicationContext)
    private val nextId = AtomicLong(10_000L)

    /**
     * Engine hook for clearing WebView-level cache (WebView.clearCache
     * needs a live view). Set by the engine/UI layer; cookie and web
     * storage clearing already happen here via the platform stores.
     */
    var onClearWebData: (() -> Unit)? = null

    private val _state = MutableStateFlow(loadInitial())
    val state: StateFlow<AppState> = _state.asStateFlow()

    private var persistJob: Job? = null

    private fun loadInitial(): AppState {
        val snap = store.load()
        val maxId = listOf(
            snap.tabs, snap.recentlyClosed,
        ).flatten().maxOfOrNull { it.id } ?: 0L
        val maxOtherId = listOf(
            snap.bookmarks.map { it.id }, snap.history.map { it.id },
            snap.downloads.map { it.id }, snap.proxies.map { it.id },
        ).flatten().maxOrNull() ?: 0L
        nextId.set(maxOf(10_000L, maxId + 1, maxOtherId + 1))

        val restore = snap.settings.restoreSession && !snap.settings.closeTabsOnExit
        val restoredTabs = if (restore) snap.tabs.filter { !it.isPrivate } else emptyList()
        val tabs = restoredTabs.ifEmpty {
            listOf(TabUi(1, "BeeRoom — start", "beeroom://start"))
        }
        val retentionDays = snap.settings.historyRetentionDays
        val history = snap.history
            .filter {
                retentionDays <= 0 ||
                    it.visitedAtEpochMs >=
                    System.currentTimeMillis() - retentionDays * 86_400_000L
            }
            .take(500)
        return AppState(
            tabs = tabs,
            activeTabId = snap.activeTabId?.takeIf { id -> tabs.any { it.id == id } }
                ?: tabs.first().id,
            bookmarks = snap.bookmarks,
            history = history,
            downloads = snap.downloads,
            proxies = snap.proxies,
            extensions = snap.extensions,
            settings = snap.settings,
            theme = snap.theme,
            sitePermissions = snap.sitePermissions,
            recentlyClosed = snap.recentlyClosed.filter { !it.isPrivate }.take(20),
            userscripts = snap.userscripts,
        )
    }

    init {
        // Persist real user data (debounced). Private tabs excluded in store.
        viewModelScope.launch {
            _state.collect { s ->
                persistJob?.cancel()
                persistJob = launch {
                    delay(400)
                    persist(s)
                }
            }
        }
        // Restored download rows may have finished while we were gone.
        updateDownloadsFromSystem()
    }

    override fun onCleared() {
        persistJob?.cancel()
        val s = _state.value
        if (s.settings.clearOnExit || s.settings.closeTabsOnExit) {
            if (s.settings.clearOnExit) clearCookiesAndCache()
            persist(
                s.copy(
                    tabs = if (s.settings.closeTabsOnExit) emptyList() else s.tabs,
                    history = if (s.settings.clearOnExit) emptyList() else s.history,
                    recentlyClosed = if (s.settings.clearOnExit) {
                        emptyList()
                    } else s.recentlyClosed,
                ),
            )
        }
        super.onCleared()
    }

    private fun persist(s: AppState) {
        store.save(
            LocalStore.Snapshot(
                tabs = s.tabs,
                activeTabId = s.activeTabId,
                bookmarks = s.bookmarks,
                history = s.history,
                downloads = s.downloads,
                proxies = s.proxies,
                userscripts = s.userscripts,
                recentlyClosed = s.recentlyClosed,
                extensions = s.extensions,
                sitePermissions = s.sitePermissions,
                settings = s.settings,
                theme = s.theme,
            ),
        )
    }

    private fun newId(): Long = nextId.getAndIncrement()

    fun setStatus(msg: String) = _state.update { it.copy(statusMessage = msg) }

    fun clearStatus() = _state.update { it.copy(statusMessage = null) }

    // ---------------------------------------------------------- navigation
    fun navigate(screen: Screen) = _state.update { it.copy(screen = screen) }

    /**
     * Open [url] (or a search query) in the active tab. History is NOT
     * written here — the engine calls [recordVisit] for the page that
     * actually loads, so redirects/searches are recorded once, for real.
     */
    fun openUrl(url: String) {
        if (url.isBlank()) return
        val target = guessUrl(url)
        _state.update { s ->
            val tabs = if (s.tabs.isEmpty()) {
                listOf(TabUi(newId(), hostOf(target), target))
            } else {
                s.tabs.map {
                    if (it.id == s.activeTabId) {
                        it.copy(
                            url = target,
                            title = if (target == "beeroom://start") {
                                "New tab"
                            } else hostOf(target),
                        )
                    } else it
                }
            }
            s.copy(
                tabs = tabs,
                activeTabId = tabs.firstOrNull { it.id == s.activeTabId }?.id
                    ?: tabs.first().id,
                screen = if (target == "beeroom://start") Screen.Start else Screen.Browser,
            )
        }
    }

    /** Home button: configured homepage, or the start page when unset. */
    fun goHome() {
        val homepage = _state.value.settings.homepage.trim()
        if (homepage.isBlank()) {
            _state.update { s ->
                s.copy(
                    tabs = s.tabs.map {
                        if (it.id == s.activeTabId) {
                            it.copy(url = "beeroom://start", title = "New tab")
                        } else it
                    },
                    screen = Screen.Start,
                )
            }
        } else {
            openUrl(homepage)
        }
    }

    private fun guessUrl(input: String): String {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return "beeroom://start"
        val lower = trimmed.lowercase()
        when {
            lower.startsWith("beeroom://") || lower.startsWith("about:") ||
                lower.startsWith("data:") || lower.startsWith("blob:") ||
                lower.startsWith("file://") -> return trimmed
            lower.startsWith("https://") -> return trimmed
            lower.startsWith("http://") -> {
                val host = hostOf(trimmed).substringBefore(':')
                return if (_state.value.settings.httpsOnly && !isLocalHost(host)) {
                    "https://" + trimmed.substring("http://".length)
                } else trimmed
            }
        }
        if (!trimmed.contains(' ') && !trimmed.contains('\n')) {
            val host = trimmed.substringBefore('/').substringBefore('?')
                .substringBefore('#').substringBefore(':')
            val looksDomain = host.contains('.') &&
                host.substringAfterLast('.').let { tld ->
                    tld.length >= 2 && tld.all { it.isLetter() }
                }
            if (isLocalHost(host)) return "http://$trimmed"
            if (looksDomain || isIpv4(host)) return "https://$trimmed"
        }
        val settings = _state.value.settings
        val template = when (settings.searchEngine) {
            SearchEngine.CUSTOM -> settings.customSearchTemplate.trim()
                .ifBlank { SearchEngine.DUCKDUCKGO.template }
            SearchEngine.SEARXNG -> {
                val instance = settings.searxngInstance.trim()
                when {
                    instance.isBlank() -> SearchEngine.SEARXNG.template
                    instance.contains("%s") -> instance
                    else -> instance.removeSuffix("/") + "/search?q=%s"
                }
            }
            else -> settings.searchEngine.template
        }
        val query = URLEncoder.encode(trimmed, "UTF-8")
        return if (template.contains("%s")) template.replace("%s", query)
        else template + query
    }

    private fun isLocalHost(host: String): Boolean {
        val h = host.lowercase()
        return h == "localhost" || h.endsWith(".local") || h == "127.0.0.1" ||
            h.startsWith("192.168.") || h.startsWith("10.") ||
            Regex("""172\.(1[6-9]|2\d|3[01])\..*""").matches(h)
    }

    private fun isIpv4(host: String): Boolean {
        val parts = host.split('.')
        return parts.size == 4 && parts.all {
            it.toIntOrNull()?.let { n -> n in 0..255 } == true
        }
    }

    private fun hostOf(url: String): String =
        url.removePrefix("https://").removePrefix("http://").substringBefore('/')

    /** Live page state from the engine (url/title after navigation). */
    fun updateTabPage(tabId: Long, url: String, title: String) {
        if (url.isBlank() || url == "about:blank") return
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
        val isPrivate = private || _state.value.settings.privateByDefault
        val tab = TabUi(
            newId(), if (isPrivate) "Private tab" else "New tab",
            "beeroom://start", isPrivate = isPrivate,
        )
        _state.update {
            it.copy(tabs = it.tabs + tab, activeTabId = tab.id, screen = Screen.Start)
        }
    }

    fun selectTab(id: Long) = _state.update {
        it.copy(activeTabId = id, screen = Screen.Browser)
    }

    fun closeTab(id: Long) {
        _state.update { s ->
            val closed = s.tabs.firstOrNull { it.id == id } ?: return@update s
            val index = s.tabs.indexOf(closed)
            val remaining = s.tabs.filterNot { it.id == id }
            val recentlyClosed = if (closed.isPrivate) {
                s.recentlyClosed
            } else {
                (listOf(closed) + s.recentlyClosed.filterNot { it.url == closed.url })
                    .take(20)
            }
            if (remaining.isEmpty()) {
                // Never leave the browser with zero tabs.
                val fresh = TabUi(newId(), "New tab", "beeroom://start")
                s.copy(
                    tabs = listOf(fresh),
                    activeTabId = fresh.id,
                    recentlyClosed = recentlyClosed,
                    screen = Screen.Start,
                )
            } else {
                s.copy(
                    tabs = remaining,
                    activeTabId = if (s.activeTabId == id) {
                        remaining[minOf(index, remaining.lastIndex)].id
                    } else s.activeTabId,
                    recentlyClosed = recentlyClosed,
                )
            }
        }
    }

    /** Reopen a recently closed tab (fresh id; the old WebView is gone). */
    fun reopenClosedTab(tab: TabUi) {
        val reopened = tab.copy(id = newId(), isPrivate = false)
        _state.update { s ->
            s.copy(
                tabs = s.tabs + reopened,
                activeTabId = reopened.id,
                recentlyClosed = s.recentlyClosed.filterNot { it.id == tab.id },
                screen = Screen.Browser,
            )
        }
    }

    /** Reopen the most recently closed tab, if any. */
    fun reopenClosedTab() {
        _state.value.recentlyClosed.firstOrNull()?.let { reopenClosedTab(it) }
            ?: setStatus("No recently closed tabs")
    }

    fun setTabGroup(id: Long, group: String?) {
        _state.update { s ->
            s.copy(tabs = s.tabs.map { if (it.id == id) it.copy(group = group) else it })
        }
    }

    fun setTabPinned(id: Long, pinned: Boolean) {
        _state.update { s ->
            s.copy(tabs = s.tabs.map {
                if (it.id == id) it.copy(isPinned = pinned) else it
            })
        }
    }

    // ----------------------------------------------------------- bookmarks
    fun addBookmark(title: String, url: String, folder: String = "Bookmarks bar") {
        if (url.isBlank() || url.startsWith("beeroom://")) {
            setStatus("Nothing to bookmark on this page")
            return
        }
        if (_state.value.bookmarks.any { it.url == url }) {
            setStatus("Already bookmarked")
            return
        }
        _state.update {
            it.copy(
                bookmarks = listOf(
                    Bookmark(
                        newId(), title.ifBlank { hostOf(url) }, url, folder,
                        System.currentTimeMillis(),
                    ),
                ) + it.bookmarks,
                statusMessage = "Bookmark added",
            )
        }
    }

    fun removeBookmark(id: Long) =
        _state.update { s -> s.copy(bookmarks = s.bookmarks.filterNot { it.id == id }) }

    /** Star button: bookmark the active tab, or un-bookmark it. */
    fun toggleBookmarkCurrent() {
        val tab = _state.value.activeTab
        if (tab == null || tab.url.isBlank() || tab.url.startsWith("beeroom://")) {
            setStatus("Nothing to bookmark on this page")
            return
        }
        val existing = _state.value.bookmarks.firstOrNull { it.url == tab.url }
        if (existing != null) {
            _state.update { s ->
                s.copy(
                    bookmarks = s.bookmarks.filterNot { it.id == existing.id },
                    statusMessage = "Bookmark removed",
                )
            }
        } else {
            addBookmark(tab.title, tab.url)
        }
    }

    // ------------------------------------------------------------- history
    /**
     * Record a real page visit (called by the engine when a page
     * finishes loading). Private tabs and internal pages never enter
     * history; revisiting a URL bumps its count/time instead of
     * duplicating the row. Capped at 500 entries, newest first.
     */
    fun recordVisit(tabId: Long, url: String, title: String) {
        if (url.isBlank() || url.startsWith("beeroom://") ||
            url == "about:blank" || url.startsWith("data:") || url.startsWith("blob:")
        ) return
        val tab = _state.value.tabs.firstOrNull { it.id == tabId } ?: return
        if (tab.isPrivate) return
        val now = System.currentTimeMillis()
        val cleanTitle = title.ifBlank { hostOf(url) }
        _state.update { s ->
            val existing = s.history.firstOrNull { it.url == url }
            val history = if (existing != null) {
                listOf(
                    existing.copy(
                        title = cleanTitle,
                        visitedAtEpochMs = now,
                        visitCount = existing.visitCount + 1,
                    ),
                ) + s.history.filterNot { it.id == existing.id }
            } else {
                listOf(HistoryEntry(newId(), cleanTitle, url, now)) + s.history
            }
            s.copy(
                history = history.take(500),
                tabs = s.tabs.map {
                    if (it.id == tabId) it.copy(url = url, title = cleanTitle) else it
                },
            )
        }
    }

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
            s.copy(
                history = s.history.filter { it.visitedAtEpochMs < cutoff },
                recentlyClosed = if (range == ClearRange.ALL_TIME) {
                    emptyList()
                } else s.recentlyClosed,
                statusMessage = "History cleared (${range.label})",
            )
        }
    }

    // ----------------------------------------------------------- downloads
    private fun downloadManager(): DownloadManager =
        getApplication<Application>().applicationContext
            .getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    /** Register a download the engine enqueued with DownloadManager. */
    fun addDownload(item: DownloadItem) {
        _state.update { s ->
            val downloads = if (s.downloads.any { it.id == item.id }) {
                s.downloads.map { if (it.id == item.id) item else it }
            } else {
                listOf(item) + s.downloads
            }
            s.copy(
                downloads = downloads,
                statusMessage = "Download started: ${item.filename}",
            )
        }
    }

    /** Refresh rows from the system DownloadManager (state + bytes). */
    fun updateDownloadsFromSystem() {
        val current = _state.value.downloads
        if (current.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val byId = current.associateBy { it.id }
            val found = mutableMapOf<Long, DownloadItem>()
            runCatching {
                val query = DownloadManager.Query()
                    .setFilterById(*current.map { it.id }.toLongArray())
                downloadManager().query(query)?.use { cursor ->
                    val idIdx = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
                    val statusIdx =
                        cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
                    val bytesIdx = cursor.getColumnIndexOrThrow(
                        DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR,
                    )
                    val totalIdx = cursor.getColumnIndexOrThrow(
                        DownloadManager.COLUMN_TOTAL_SIZE_BYTES,
                    )
                    val reasonIdx =
                        cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idIdx)
                        val existing = byId[id] ?: continue
                        val total = cursor.getLong(totalIdx)
                        val status = cursor.getInt(statusIdx)
                        found[id] = existing.copy(
                            state = when (status) {
                                DownloadManager.STATUS_PENDING -> DownloadState.QUEUED
                                DownloadManager.STATUS_RUNNING -> DownloadState.DOWNLOADING
                                DownloadManager.STATUS_PAUSED -> DownloadState.PAUSED
                                DownloadManager.STATUS_SUCCESSFUL -> DownloadState.COMPLETED
                                DownloadManager.STATUS_FAILED -> DownloadState.FAILED
                                else -> existing.state
                            },
                            receivedBytes = cursor.getLong(bytesIdx)
                                .coerceAtLeast(0L),
                            totalBytes = if (total > 0) total else existing.totalBytes,
                            error = if (status == DownloadManager.STATUS_FAILED) {
                                downloadReason(cursor.getInt(reasonIdx))
                            } else null,
                        )
                    }
                }
            }
            _state.update { s ->
                val updated = s.downloads.map { item ->
                    found[item.id] ?: if (
                        item.state == DownloadState.DOWNLOADING ||
                        item.state == DownloadState.QUEUED
                    ) {
                        // Gone from DownloadManager: cancelled/removed
                        // externally. (PAUSED rows are absent by design:
                        // pause removes the system download.)
                        item.copy(state = DownloadState.CANCELLED, error = null)
                    } else item
                }
                if (updated == s.downloads) s else s.copy(downloads = updated)
            }
        }
    }

    private fun downloadReason(reason: Int): String = when (reason) {
        DownloadManager.ERROR_CANNOT_RESUME -> "Cannot resume this download"
        DownloadManager.ERROR_DEVICE_NOT_FOUND -> "Storage not found"
        DownloadManager.ERROR_FILE_ALREADY_EXISTS -> "File already exists"
        DownloadManager.ERROR_FILE_ERROR -> "File error"
        DownloadManager.ERROR_HTTP_DATA_ERROR -> "Network data error"
        DownloadManager.ERROR_INSUFFICIENT_SPACE -> "Not enough storage space"
        DownloadManager.ERROR_TOO_MANY_REDIRECTS -> "Too many redirects"
        DownloadManager.ERROR_UNHANDLED_HTTP_CODE -> "Server returned an error"
        else -> "Download failed"
    }

    /**
     * Pause/cancel are real: DownloadManager has no pause API, so both
     * remove the system download (pause keeps the row; resume
     * re-enqueues the URL as a fresh system download).
     */
    fun setDownloadState(id: Long, state: DownloadState) {
        val item = _state.value.downloads.firstOrNull { it.id == id } ?: return
        when (state) {
            DownloadState.PAUSED, DownloadState.CANCELLED -> {
                runCatching { downloadManager().remove(id) }
                _state.update { s ->
                    s.copy(
                        downloads = s.downloads.map {
                            if (it.id == id) it.copy(state = state, error = null) else it
                        },
                        statusMessage = if (state == DownloadState.PAUSED) {
                            "Download paused: ${item.filename}"
                        } else "Download cancelled: ${item.filename}",
                    )
                }
            }
            DownloadState.DOWNLOADING -> {
                if (item.state == DownloadState.DOWNLOADING ||
                    item.state == DownloadState.QUEUED
                ) return
                resumeDownload(item)
            }
            else -> _state.update { s ->
                s.copy(downloads = s.downloads.map {
                    if (it.id == id) it.copy(state = state, error = null) else it
                })
            }
        }
    }

    private fun resumeDownload(item: DownloadItem) {
        val safeName = item.filename.substringAfterLast('/')
            .substringAfterLast('\\').ifBlank { "download" }
        val result = runCatching {
            val request = DownloadManager.Request(Uri.parse(item.url))
                .setTitle(safeName)
                .setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED,
                )
                .setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS, safeName,
                )
            if (_state.value.settings.downloadWifiOnly) {
                request.setAllowedNetworkTypes(DownloadManager.Request.NETWORK_WIFI)
            }
            downloadManager().enqueue(request)
        }
        _state.update { s ->
            s.copy(
                downloads = s.downloads.map {
                    if (it.id != item.id) it else result.fold(
                        onSuccess = { newSystemId ->
                            it.copy(
                                id = newSystemId,
                                state = DownloadState.DOWNLOADING,
                                receivedBytes = 0L,
                                totalBytes = null,
                                error = null,
                            )
                        },
                        onFailure = { e ->
                            it.copy(
                                state = DownloadState.FAILED,
                                error = e.message ?: "Could not restart download",
                            )
                        },
                    )
                },
                statusMessage = result.fold(
                    onSuccess = { "Download resumed: ${item.filename}" },
                    onFailure = { e -> "Resume failed: ${e.message}" },
                ),
            )
        }
    }

    fun removeDownload(id: Long) {
        val item = _state.value.downloads.firstOrNull { it.id == id }
        // Stop an in-flight download; a completed file stays on disk.
        if (item != null && item.state != DownloadState.COMPLETED) {
            runCatching { downloadManager().remove(id) }
        }
        _state.update { s -> s.copy(downloads = s.downloads.filterNot { it.id == id }) }
    }

    // --------------------------------------------------------------- proxy
    fun upsertProxy(profile: ProxyProfileUi) {
        if (profile.host.isBlank() || profile.port !in 1..65535) {
            setStatus("Proxy needs a host and a port between 1 and 65535")
            return
        }
        _state.update { s ->
            val existing = s.proxies.firstOrNull { it.id == profile.id }
            val saved = when {
                existing == null -> profile.copy(
                    id = newId(), status = ProxyStatus.UNTESTED, latencyMs = null,
                )
                existing.host != profile.host || existing.port != profile.port ||
                    existing.protocol != profile.protocol -> profile.copy(
                    status = ProxyStatus.UNTESTED, latencyMs = null,
                )
                else -> profile
            }
            s.copy(
                proxies = if (existing == null) {
                    s.proxies + saved
                } else {
                    s.proxies.map { if (it.id == saved.id) saved else it }
                },
                statusMessage = "Proxy saved: ${saved.name}",
            )
        }
    }

    fun removeProxy(id: Long) {
        _state.update { s ->
            s.copy(
                proxies = s.proxies.filterNot { it.id == id },
                statusMessage = "Proxy removed",
            )
        }
    }

    fun setProxyEnabled(id: Long, enabled: Boolean) {
        // One active proxy at a time.
        _state.update { s ->
            s.copy(
                proxies = s.proxies.map { it.copy(enabled = enabled && it.id == id) },
                settings = s.settings.copy(proxyEnabled = enabled),
                statusMessage = if (enabled) "Proxy enabled" else "Proxy disabled",
            )
        }
    }

    /** Real TCP connect to the proxy endpoint, timed, 5s timeout. */
    fun testProxy(id: Long) {
        val profile = _state.value.proxies.firstOrNull { it.id == id } ?: return
        if (profile.status == ProxyStatus.TESTING) return
        if (profile.host.isBlank() || profile.port !in 1..65535) {
            _state.update { s ->
                s.copy(
                    proxies = s.proxies.map {
                        if (it.id == id) {
                            it.copy(status = ProxyStatus.FAILED, latencyMs = null)
                        } else it
                    },
                    statusMessage = "Proxy test failed: invalid host/port",
                )
            }
            return
        }
        _state.update { s ->
            s.copy(proxies = s.proxies.map {
                if (it.id == id) {
                    it.copy(status = ProxyStatus.TESTING, latencyMs = null)
                } else it
            })
        }
        viewModelScope.launch(Dispatchers.IO) {
            val started = System.nanoTime()
            val result = runCatching {
                Socket().use { socket ->
                    socket.connect(
                        InetSocketAddress(profile.host, profile.port), 5_000,
                    )
                }
                (System.nanoTime() - started) / 1_000_000L
            }
            _state.update { s ->
                s.copy(
                    proxies = s.proxies.map {
                        if (it.id != id) it else result.fold(
                            onSuccess = { latency ->
                                it.copy(status = ProxyStatus.OK, latencyMs = latency)
                            },
                            onFailure = {
                                it.copy(status = ProxyStatus.FAILED, latencyMs = null)
                            },
                        )
                    },
                    statusMessage = result.fold(
                        onSuccess = { latency ->
                            "Proxy OK: ${profile.name} (${latency} ms)"
                        },
                        onFailure = { e ->
                            "Proxy test failed: ${profile.name} — " +
                                (e.message ?: e.javaClass.simpleName)
                        },
                    ),
                )
            }
        }
    }

    // ---------------------------------------------------------- extensions
    fun setExtensionEnabled(id: String, enabled: Boolean) {
        _state.update { s ->
            s.copy(extensions = s.extensions.map {
                if (it.id == id) it.copy(enabled = enabled) else it
            })
        }
    }

    fun removeExtension(id: String) {
        _state.update { s ->
            s.copy(
                extensions = s.extensions.filterNot { it.id == id },
                statusMessage = "Extension removed",
            )
        }
    }

    // ----------------------------------------------------------- userscripts
    fun addUserScript(name: String, pattern: String, code: String) {
        if (name.isBlank() || code.isBlank()) {
            setStatus("Userscript needs a name and code")
            return
        }
        val script = UserScript(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            matchPattern = pattern.trim().ifBlank { "*://*/*" },
            code = code,
            enabled = true,
        )
        _state.update { s ->
            s.copy(
                userscripts = s.userscripts + script,
                statusMessage = "Userscript added: ${script.name}",
            )
        }
    }

    fun setUserScriptEnabled(id: String, enabled: Boolean) {
        _state.update { s ->
            s.copy(userscripts = s.userscripts.map {
                if (it.id == id) it.copy(enabled = enabled) else it
            })
        }
    }

    fun removeUserScript(id: String) {
        _state.update { s ->
            s.copy(
                userscripts = s.userscripts.filterNot { it.id == id },
                statusMessage = "Userscript removed",
            )
        }
    }

    /**
     * Install from a local file path: the file is parsed as a
     * userscript (==UserScript== @name/@match metadata when present).
     * A folder is searched for its first *.user.js file.
     */
    fun installUnpacked(path: String) {
        if (path.isBlank()) {
            setStatus("Enter a userscript file path")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val file = runCatching {
                val f = File(path.trim())
                when {
                    f.isFile -> f
                    f.isDirectory -> f.listFiles()
                        ?.firstOrNull { it.isFile && it.name.endsWith(".user.js") }
                        ?: f.listFiles()?.firstOrNull { it.isFile && it.extension == "js" }
                    else -> null
                }
            }.getOrNull()
            if (file == null) {
                setStatus("Userscript file not found: $path")
                return@launch
            }
            val code = runCatching { file.readText() }.getOrNull()
            if (code.isNullOrBlank()) {
                setStatus("Userscript file is empty or unreadable: ${file.name}")
                return@launch
            }
            val header = code.lineSequence().take(100).joinToString("\n")
            val name = Regex("""(?m)^//\s*@name\s+(.+)$""")
                .find(header)?.groupValues?.get(1)?.trim()
                ?: file.name.removeSuffix(".user.js").removeSuffix(".js")
            val pattern = Regex("""(?m)^//\s*@(?:match|include)\s+(\S+)""")
                .find(header)?.groupValues?.get(1)?.trim()
                ?: "*://*/*"
            addUserScript(name, pattern, code)
            setStatus("Userscript installed: $name")
        }
    }

    // ------------------------------------------------------ settings/theme
    fun updateSettings(transform: (SettingsState) -> SettingsState) {
        _state.update { s ->
            val settings = transform(s.settings)
                .let { it.copy(fontScale = it.fontScale.coerceIn(0.5f, 2.0f)) }
            s.copy(
                settings = settings,
                theme = s.theme.copy(toolbarPlacement = settings.toolbarPlacement),
            )
        }
    }

    fun updateTheme(transform: (ThemeSettings) -> ThemeSettings) {
        _state.update { s ->
            val theme = transform(s.theme)
            s.copy(
                theme = theme,
                settings = s.settings.copy(toolbarPlacement = theme.toolbarPlacement),
            )
        }
    }

    // ------------------------------------------------------------ devtools
    fun addConsole(level: ConsoleLevel, message: String) {
        _state.update {
            it.copy(
                consoleLog = (it.consoleLog + ConsoleEntry(
                    newId(), level, message, "console", System.currentTimeMillis(),
                )).takeLast(500),
            )
        }
    }

    fun clearConsole() = _state.update { it.copy(consoleLog = emptyList()) }

    /** Real request observed by the engine; newest last, capped at 200. */
    fun addNetworkRequest(req: NetworkRequest) {
        val request = if (req.id == 0L) req.copy(id = newId()) else req
        _state.update { s ->
            s.copy(networkRequests = (s.networkRequests + request).takeLast(200))
        }
    }

    fun clearNetworkRequests() =
        _state.update { it.copy(networkRequests = emptyList()) }

    // ------------------------------------------------------------- privacy
    fun updateSitePermission(updated: SitePermission) {
        _state.update { s ->
            s.copy(
                sitePermissions = if (s.sitePermissions.any {
                        it.origin == updated.origin
                    }
                ) {
                    s.sitePermissions.map {
                        if (it.origin == updated.origin) updated else it
                    }
                } else {
                    s.sitePermissions + updated
                },
            )
        }
    }

    /**
     * Clear browsing data for real: history rows (and recently closed)
     * from local state, cookies + web storage from the platform
     * stores, plus the engine cache hook when one is registered.
     */
    fun clearBrowsingData(history: Boolean, cookiesCache: Boolean) {
        if (!history && !cookiesCache) {
            setStatus("Nothing selected to clear")
            return
        }
        if (history) {
            _state.update { s ->
                s.copy(history = emptyList(), recentlyClosed = emptyList())
            }
        }
        val webDataOk = if (cookiesCache) clearCookiesAndCache() else true
        val cleared = listOfNotNull(
            if (history) "history" else null,
            if (cookiesCache) "cookies and cache" else null,
        ).joinToString(" and ")
        setStatus(
            if (webDataOk) "Cleared $cleared"
            else "Cleared $cleared (cookie/cache store reported an error)",
        )
    }

    /** Returns false only if a platform store threw. */
    private fun clearCookiesAndCache(): Boolean {
        var ok = true
        runCatching {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        }.onFailure { ok = false }
        runCatching { WebStorage.getInstance().deleteAllData() }
            .onFailure { ok = false }
        runCatching { onClearWebData?.invoke() }.onFailure { ok = false }
        return ok
    }

    /**
     * Privacy-screen clear plan (JSON). History range clearing is done
     * by the caller via [clearHistory]; this handles cookies/cache and
     * the download list for real.
     */
    fun clearSiteData(planJson: String, label: String) {
        val plan = runCatching { JSONObject(planJson) }.getOrNull()
        if (plan?.optBoolean("cookies") == true || plan?.optBoolean("cache") == true) {
            clearCookiesAndCache()
        }
        if (plan?.optBoolean("downloads") == true) {
            _state.value.downloads
                .filter { it.state != DownloadState.COMPLETED }
                .forEach { runCatching { downloadManager().remove(it.id) } }
            _state.update { it.copy(downloads = emptyList()) }
        }
        setStatus("Cleared: $label")
    }
}
