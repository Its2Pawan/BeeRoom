package com.beeroom.browser.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.beeroom.browser.core.NetworkRequest
import com.beeroom.browser.core.ToolbarPlacement
import com.beeroom.browser.engine.ChromiumEngine
import com.beeroom.browser.engine.LightEngine

/**
 * Browser chrome: content view + glass address bar (top or bottom per
 * theme settings) + overflow menu into every power screen.
 * Light mode (default): real browsing via WebView, labeled as such.
 * Chromium (full) mode: honest not-linked placeholder until the
 * fork build is linked.
 */
@Composable
fun BrowserScreen(
    engine: ChromiumEngine?,
    state: AppState,
    viewModel: AppViewModel,
) {
    val context = LocalContext.current
    val tab = state.activeTab
    val tabId = tab?.id ?: 1L
    var address by remember(tabId) { mutableStateOf(tab?.url ?: "") }
    var addressFocused by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var findOpen by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var recentlyClosedOpen by remember { mutableStateOf(false) }
    val toolbarBottom = state.theme.toolbarPlacement == ToolbarPlacement.BOTTOM
    val tokens = LocalBeeRoomTokens.current
    val isBookmarked = state.bookmarks.any { it.url == tab?.url }
    var progress by remember(tabId) { mutableStateOf(100) }
    var canBack by remember(tabId) { mutableStateOf(false) }
    var canForward by remember(tabId) { mutableStateOf(false) }
    var desktopMode by remember { mutableStateOf(state.settings.desktopModeDefault) }
    val loading = progress in 1..99

    // Latest state for engine callbacks (they outlive recompositions).
    val latestState by rememberUpdatedState(state)
    val enabledProxy = state.proxies.firstOrNull { it.enabled }
    val latestProxyEndpoint by rememberUpdatedState(enabledProxy?.endpoint)

    // Keep the address bar on the current page unless the user is typing.
    LaunchedEffect(tab?.url) {
        val url = tab?.url ?: return@LaunchedEffect
        if (!addressFocused && url.isNotBlank()) address = url
    }

    // Wire Light engine callbacks -> ViewModel (history/console/network/downloads).
    LaunchedEffect(engine) {
        val light = engine as? LightEngine ?: return@LaunchedEffect
        viewModel.onClearWebData = { light.clearCacheAndCookies() }
        light.onPageChanged = { id, url, title, prog, back, forward ->
            if (url.isNotBlank()) {
                viewModel.updateTabPage(id, url, title)
                if (prog == 100 && (url.startsWith("http://") || url.startsWith("https://"))) {
                    val isPrivate = latestState.tabs
                        .firstOrNull { it.id == id }?.isPrivate == true
                    if (!isPrivate) viewModel.recordVisit(id, url, title)
                }
            }
            if (id == latestState.activeTabId) {
                progress = prog
                canBack = back
                canForward = forward
                if (!addressFocused && url.isNotBlank()) address = url
            }
        }
        light.onConsole = { level, message, source ->
            viewModel.addConsole(
                level,
                if (source.isBlank()) message else "$message ($source)",
            )
        }
        light.onNetwork = { url, method ->
            // Background thread: only a StateFlow update via the VM.
            viewModel.addNetworkRequest(
                NetworkRequest(
                    id = System.nanoTime(),
                    method = method,
                    url = url,
                    status = 0,
                    type = "",
                    sizeBytes = 0L,
                    durationMs = 0L,
                ),
            )
        }
        light.onDownload = { item ->
            viewModel.addDownload(item)
            viewModel.setStatus("Downloading ${item.filename}")
        }
        light.onProxyResult = { ok, message ->
            // Don't spam "Proxy cleared" on every start; always show failures.
            if (!ok || latestProxyEndpoint != null) viewModel.setStatus(message)
        }
    }

    // Apply settings + userscripts + private-tab set to the engine.
    val privateTabIds = state.tabs.filter { it.isPrivate }.map { it.id }.toSet()
    LaunchedEffect(engine, state.settings, state.userscripts, privateTabIds) {
        val light = engine as? LightEngine ?: return@LaunchedEffect
        light.setPrivateTabs(privateTabIds)
        light.applySettings(state.settings)
        light.setUserscripts(state.userscripts)
        desktopMode = light.isDesktopMode()
    }

    // Apply the enabled proxy profile (or clear when none enabled).
    LaunchedEffect(engine, enabledProxy?.endpoint) {
        val light = engine as? LightEngine ?: return@LaunchedEffect
        light.setProxy(enabledProxy?.endpoint, null)
    }

    // Sync download states from the system DownloadManager on entry.
    LaunchedEffect(Unit) { viewModel.updateDownloadsFromSystem() }

    fun sharePage() {
        val url = tab?.url?.takeIf { it.startsWith("http") } ?: address
        if (url.isBlank() || url.startsWith("beeroom://")) {
            viewModel.setStatus("Nothing to share on this page")
            return
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, tab?.title ?: url)
            putExtra(Intent.EXTRA_TEXT, url)
        }
        context.startActivity(Intent.createChooser(send, "Share page"))
    }

    fun copyUrl() {
        val url = tab?.url?.takeIf { it.isNotBlank() } ?: address
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
            as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("BeeRoom URL", url))
        viewModel.setStatus("URL copied")
    }

    val toolbar: @Composable () -> Unit = {
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = tokens.glassAlpha + 0.2f),
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {
                    val homepage = state.settings.homepage.trim()
                    if (homepage.isBlank() || homepage == "beeroom://start") {
                        viewModel.navigate(Screen.Start)
                    } else {
                        viewModel.openUrl(homepage)
                    }
                }) {
                    Icon(Icons.Filled.Home, contentDescription = "Home")
                }
                IconButton(
                    onClick = { engine?.goBack(tabId) },
                    enabled = engine != null && canBack,
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                IconButton(
                    onClick = { engine?.goForward(tabId) },
                    enabled = engine != null && canForward,
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Forward")
                }
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    singleLine = true,
                    placeholder = { Text("Search or type URL") },
                    leadingIcon = {
                        Icon(
                            if (tab?.isPrivate == true) Icons.Filled.Lock else Icons.Filled.Language,
                            contentDescription = if (tab?.isPrivate == true) "Private tab" else null,
                        )
                    },
                    shape = RoundedCornerShape(24.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { viewModel.openUrl(address) }),
                    modifier = Modifier.weight(1f)
                        .onFocusChanged { addressFocused = it.isFocused },
                )
                if (loading) {
                    IconButton(onClick = { engine?.stop(tabId) }, enabled = engine != null) {
                        Icon(Icons.Filled.Close, contentDescription = "Stop loading")
                    }
                } else {
                    IconButton(onClick = { engine?.reload(tabId) }, enabled = engine != null) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Reload")
                    }
                }
                IconButton(onClick = { viewModel.navigate(Screen.Tabs) }) {
                    BadgedBox(badge = { Badge { Text("${state.tabs.size}") } }) {
                        Icon(Icons.Filled.Tab, contentDescription = "Tabs")
                    }
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Menu")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        @Composable
                        fun item(label: String, icon: @Composable () -> Unit, action: () -> Unit) {
                            DropdownMenuItem(
                                text = { Text(label) },
                                leadingIcon = icon,
                                onClick = { menuOpen = false; action() },
                            )
                        }
                        item(
                            if (isBookmarked) "Remove bookmark" else "Bookmark this page",
                            { Icon(Icons.Filled.Star, contentDescription = null) },
                        ) { viewModel.toggleBookmarkCurrent() }
                        item("Find in page",
                            { Icon(Icons.Filled.Search, contentDescription = null) }) {
                            findOpen = true
                        }
                        item("Share page",
                            { Icon(Icons.Filled.Share, contentDescription = null) }) {
                            sharePage()
                        }
                        item("Copy URL",
                            { Icon(Icons.Filled.ContentCopy, contentDescription = null) }) {
                            copyUrl()
                        }
                        item("Recently closed",
                            { Icon(Icons.Filled.History, contentDescription = null) }) {
                            recentlyClosedOpen = true
                        }
                        HorizontalDivider()
                        item("New tab", { Icon(Icons.Filled.Add, contentDescription = null) }) {
                            viewModel.newTab()
                        }
                        item("New private tab", { Icon(Icons.Filled.Lock, contentDescription = null) }) {
                            viewModel.newTab(private = true)
                        }
                        item("Bookmarks", { Icon(Icons.Filled.Bookmark, contentDescription = null) }) {
                            viewModel.navigate(Screen.Bookmarks)
                        }
                        item("History", { Icon(Icons.Filled.History, contentDescription = null) }) {
                            viewModel.navigate(Screen.History)
                        }
                        item("Downloads", { Icon(Icons.Filled.Download, contentDescription = null) }) {
                            viewModel.updateDownloadsFromSystem()
                            viewModel.navigate(Screen.Downloads)
                        }
                        item("Proxy manager", { Icon(Icons.Filled.Language, contentDescription = null) }) {
                            viewModel.navigate(Screen.Proxy)
                        }
                        item("Extensions", { Icon(Icons.Filled.Extension, contentDescription = null) }) {
                            viewModel.navigate(Screen.Extensions)
                        }
                        item("DevTools", { Icon(Icons.Filled.Code, contentDescription = null) }) {
                            viewModel.navigate(Screen.DevTools)
                        }
                        item("Privacy center", { Icon(Icons.Filled.Security, contentDescription = null) }) {
                            viewModel.navigate(Screen.Privacy)
                        }
                        item(
                            if (desktopMode) "Desktop mode: ON" else "Desktop mode: OFF",
                            { Icon(Icons.Filled.Language, contentDescription = null) },
                        ) {
                            desktopMode = !desktopMode
                            engine?.setDesktopMode(tabId, desktopMode)
                        }
                        item("Settings", { Icon(Icons.Filled.Settings, contentDescription = null) }) {
                            viewModel.navigate(Screen.Settings)
                        }
                    }
                }
            }
        }
    }

    val findBar: @Composable () -> Unit = {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 8.dp),
            ) {
                OutlinedTextField(
                    value = findQuery,
                    onValueChange = {
                        findQuery = it
                        engine?.findInPage(tabId, it)
                    },
                    singleLine = true,
                    placeholder = { Text("Find in page") },
                    shape = RoundedCornerShape(20.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = { (engine as? LightEngine)?.findNext(tabId) },
                    ),
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { (engine as? LightEngine)?.findPrev(tabId) },
                    enabled = engine != null && findQuery.isNotBlank(),
                ) {
                    Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Previous match")
                }
                IconButton(
                    onClick = { (engine as? LightEngine)?.findNext(tabId) },
                    enabled = engine != null && findQuery.isNotBlank(),
                ) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Next match")
                }
                IconButton(onClick = {
                    findOpen = false
                    findQuery = ""
                    (engine as? LightEngine)?.clearFind(tabId)
                }) {
                    Icon(Icons.Filled.Close, contentDescription = "Close find")
                }
            }
        }
    }

    if (recentlyClosedOpen) {
        AlertDialog(
            onDismissRequest = { recentlyClosedOpen = false },
            title = { Text("Recently closed") },
            text = {
                if (state.recentlyClosed.isEmpty()) {
                    Text("No recently closed tabs.")
                } else {
                    Column(
                        Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    ) {
                        state.recentlyClosed.forEach { closed ->
                            Column(
                                Modifier.fillMaxWidth()
                                    .clickable {
                                        recentlyClosedOpen = false
                                        viewModel.reopenClosedTab(closed)
                                    }
                                    .padding(vertical = 10.dp),
                            ) {
                                Text(
                                    closed.title.ifBlank { "Untitled" },
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                )
                                Text(
                                    closed.url,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                                    maxLines = 1,
                                )
                            }
                            HorizontalDivider()
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { recentlyClosedOpen = false }) { Text("Close") }
            },
        )
    }

    Column(Modifier.fillMaxSize()) {
        if (!toolbarBottom) {
            toolbar()
            if (findOpen) findBar()
        }
        if (engine != null) {
            Column(Modifier.fillMaxWidth().weight(1f)) {
                if (loading) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                // key(tabId): switching tabs must attach that tab's own
                // WebView, not keep showing the previous tab's view.
                key(tabId, tab?.isPrivate == true) {
                    AndroidView(
                        factory = {
                            (engine as? LightEngine)
                                ?.createContentView(tabId, tab?.isPrivate == true)
                                ?: engine.createContentView(tabId)
                        },
                        update = { tab?.url?.let { engine.loadUrl(tabId, it) } },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        } else {
            Column(
                Modifier.fillMaxWidth().weight(1f).padding(24.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                if (tab?.isPrivate == true) {
                    PillBadge("PRIVATE TAB")
                    Spacer(Modifier.height(12.dp))
                }
                Text(
                    tab?.title?.ifBlank { "New tab" } ?: "New tab",
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    tab?.url ?: "",
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(20.dp))
                GlassCard(Modifier.fillMaxWidth()) {
                    Text(
                        "Chromium engine not linked yet.",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Chromium (full) mode needs the fork build from the VPS " +
                            "(scripts/build-chromium.sh). Switch to Light mode in " +
                            "Settings > Browser > Engine to browse right now.",
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                    )
                }
            }
        }
        if (toolbarBottom) {
            if (findOpen) findBar()
            toolbar()
        }
    }
}
