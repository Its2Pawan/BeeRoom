package com.beeroom.browser.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.beeroom.browser.core.EngineMode
import com.beeroom.browser.core.SettingsState
import com.beeroom.browser.core.ThemeMode
import com.beeroom.browser.core.ThemeSettings
import com.beeroom.browser.core.SearchEngine
import com.beeroom.browser.core.ToolbarPlacement
import com.beeroom.browser.core.TrackingProtection
import kotlin.math.roundToInt

enum class SettingsCategory(val label: String, val subtitle: String) {
    APPEARANCE("Appearance", "Theme, toolbar, fonts, start page"),
    BROWSER("Browser", "Tabs, session restore, desktop mode"),
    SEARCH("Search", "Default engine and suggestions"),
    PRIVACY("Privacy", "Tracking protection, cookies, clear data"),
    SECURITY("Security", "HTTPS-only, safe browsing, mixed content"),
    EXTENSIONS("Extensions (userscripts)", "Userscripts in Light mode"),
    DEVTOOLS("DevTools", "Console, DOM, network, storage"),
    PROXY("Proxy", "Profiles, DNS, bypass rules"),
    DOWNLOADS("Downloads", "Location, parallel limit, Wi-Fi only"),
    ADVANCED("Advanced", "JavaScript, WebGL, user agent, preload"),
    STORAGE("Storage", "Cache limit, history retention, site data"),
    ABOUT("About", "Version, engine status, licenses"),
}

/** Settings home: category list + shortcuts to the power screens. */
@Composable
fun SettingsScreen(state: AppState, viewModel: AppViewModel) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        SectionHeader("Power tools")
        ClickableRow("Theme editor", "Accent, glass, wallpaper, live preview",
            onClick = { viewModel.navigate(Screen.ThemeEditor) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
        ClickableRow("Proxy manager", "SOCKS5 / HTTP profiles, latency test",
            onClick = { viewModel.navigate(Screen.Proxy) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
        ClickableRow("Extensions (userscripts)", "Add, enable and remove userscripts",
            onClick = { viewModel.navigate(Screen.Extensions) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
        ClickableRow("DevTools", "Console, DOM, network, storage",
            onClick = { viewModel.navigate(Screen.DevTools) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
        ClickableRow("Privacy center", "Clear data, cookies, site permissions",
            onClick = { viewModel.navigate(Screen.Privacy) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
        ClickableRow("Downloads", "Progress, open, cancel, delete",
            onClick = { viewModel.navigate(Screen.Downloads) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }

        SectionHeader("All settings")
        SettingsCategory.entries.forEach { category ->
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    settingsCategoryIcon(category), contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    ClickableRow(
                        title = category.label,
                        subtitle = category.subtitle,
                        onClick = { viewModel.navigate(Screen.SettingsDetail(category)) },
                    )
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** One detail screen per category; every control is state-bound. */
@Composable
fun SettingsDetailScreen(
    category: SettingsCategory,
    state: AppState,
    viewModel: AppViewModel,
) {
    val s = state.settings
    fun update(transform: (com.beeroom.browser.core.SettingsState) -> com.beeroom.browser.core.SettingsState) =
        viewModel.updateSettings(transform)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        when (category) {
            SettingsCategory.APPEARANCE -> {
                SettingSelector(
                    title = "Toolbar placement",
                    options = ToolbarPlacement.entries,
                    selected = s.toolbarPlacement,
                    label = { it.name.lowercase().replaceFirstChar { c -> c.uppercase() } },
                    onSelect = { v ->
                        update { it.copy(toolbarPlacement = v) }
                        viewModel.updateTheme { it.copy(toolbarPlacement = v) }
                    },
                )
                SettingToggle("Clock on start page", null, s.showStartClock) { v ->
                    update { it.copy(showStartClock = v) }
                }
                SettingToggle("Compact tabs", "Smaller cards in the tab manager",
                    s.compactTabs) { v -> update { it.copy(compactTabs = v) } }
                SettingSlider("Font scale", s.fontScale, 0.8f..1.4f,
                    "${(s.fontScale * 100).roundToInt()}%") { v ->
                    update { it.copy(fontScale = v) }
                }
                Spacer(Modifier.height(12.dp))
                Button(onClick = { viewModel.navigate(Screen.ThemeEditor) },
                    modifier = Modifier.fillMaxWidth()) {
                    Text("Open theme editor (live preview)")
                }
            }

            SettingsCategory.BROWSER -> {
                SettingSelector(
                    title = "Engine",
                    options = EngineMode.entries,
                    selected = s.engineMode,
                    label = { it.label },
                    onSelect = { v -> update { it.copy(engineMode = v) } },
                )
                Text(
                    s.engineMode.description +
                        if (s.engineMode == EngineMode.LIGHT)
                            ". Light mode is honestly not full Chromium."
                        else ".",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                )
                Spacer(Modifier.height(8.dp))
                SettingToggle("Restore session on launch", "Reopen tabs from last time",
                    s.restoreSession) { v -> update { it.copy(restoreSession = v) } }
                SettingToggle("Open links in new tab", null, s.openLinksInNewTab) { v ->
                    update { it.copy(openLinksInNewTab = v) }
                }
                SettingToggle("Desktop mode by default", "Request desktop sites",
                    s.desktopModeDefault) { v -> update { it.copy(desktopModeDefault = v) } }
                SettingToggle("Pull to refresh", null, s.pullToRefresh) { v ->
                    update { it.copy(pullToRefresh = v) }
                }
                SettingToggle("Close tabs on exit", "Overrides session restore",
                    s.closeTabsOnExit) { v -> update { it.copy(closeTabsOnExit = v) } }
                SettingToggle("Private by default", "New tabs open private",
                    s.privateByDefault) { v -> update { it.copy(privateByDefault = v) } }
                SectionHeader("Homepage")
                var homepage by remember(s.homepage) { mutableStateOf(s.homepage) }
                OutlinedTextField(
                    value = homepage, onValueChange = { homepage = it },
                    label = { Text("Homepage URL (blank = start page)") },
                    placeholder = { Text("https://example.com") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        update { it.copy(homepage = homepage.trim()) }
                        viewModel.setStatus("Homepage saved")
                    }) { Text("Save homepage") }
                    if (s.homepage.isNotBlank()) {
                        OutlinedButton(onClick = { viewModel.openUrl(s.homepage) }) {
                            Text("Open homepage")
                        }
                    }
                }
                SectionHeader("Web content")
                SettingToggle("JavaScript enabled", "Applies to pages in Light mode",
                    s.javascriptEnabled) { v -> update { it.copy(javascriptEnabled = v) } }
                SettingToggle("Block third-party cookies", "First-party cookies still work",
                    s.blockThirdPartyCookies) { v -> update { it.copy(blockThirdPartyCookies = v) } }
            }

            SettingsCategory.SEARCH -> {
                SettingSelector(
                    title = "Default search engine",
                    options = SearchEngine.entries,
                    selected = s.searchEngine,
                    label = { it.label },
                    onSelect = { v -> update { it.copy(searchEngine = v) } },
                )
                if (s.searchEngine == SearchEngine.SEARXNG) {
                    var instance by remember(s.searxngInstance) {
                        mutableStateOf(s.searxngInstance)
                    }
                    OutlinedTextField(
                        value = instance,
                        onValueChange = { instance = it },
                        label = { Text("Your SearXNG instance (optional)") },
                        placeholder = { Text("https://search.example.com") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { update { it.copy(searxngInstance = instance) } }) {
                        Text("Save instance")
                    }
                    Text(
                        "Empty = public instance. Your own instance = full control.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                    )
                } else if (s.searchEngine == SearchEngine.CUSTOM) {
                    var template by remember(s.customSearchTemplate) {
                        mutableStateOf(s.customSearchTemplate)
                    }
                    OutlinedTextField(
                        value = template,
                        onValueChange = { template = it },
                        label = { Text("Custom template, %s = query") },
                        placeholder = { Text("https://example.com/search?q=%s") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { update { it.copy(customSearchTemplate = template) } }) {
                        Text("Save template")
                    }
                } else {
                    Text("Template: ${s.searchEngine.template}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f))
                }
                SettingToggle("Search suggestions", "Sent to the search engine as you type",
                    s.searchSuggestions) { v -> update { it.copy(searchSuggestions = v) } }
                SettingToggle("Show recent searches", null, s.showRecentSearches) { v ->
                    update { it.copy(showRecentSearches = v) }
                }
            }

            SettingsCategory.PRIVACY -> {
                SettingSelector(
                    title = "Tracking protection",
                    options = TrackingProtection.entries,
                    selected = s.trackingProtection,
                    label = { it.name.lowercase().replaceFirstChar { c -> c.uppercase() } },
                    onSelect = { v -> update { it.copy(trackingProtection = v) } },
                )
                SettingToggle("Block third-party cookies", null,
                    s.blockThirdPartyCookies) { v -> update { it.copy(blockThirdPartyCookies = v) } }
                SettingToggle("Send Do Not Track", null, s.sendDoNotTrack) { v ->
                    update { it.copy(sendDoNotTrack = v) }
                }
                SettingToggle("Clear data on exit", "History, cookies and cache",
                    s.clearOnExit) { v -> update { it.copy(clearOnExit = v) } }
                Spacer(Modifier.height(12.dp))
                Button(onClick = { viewModel.navigate(Screen.Privacy) },
                    modifier = Modifier.fillMaxWidth()) { Text("Open privacy center") }
            }

            SettingsCategory.SECURITY -> {
                SettingToggle("HTTPS-only mode", "Upgrade or warn on plain HTTP",
                    s.httpsOnly) { v -> update { it.copy(httpsOnly = v) } }
                SettingToggle("Safe browsing", "Warn on known malicious sites",
                    s.safeBrowsing) { v -> update { it.copy(safeBrowsing = v) } }
                SettingToggle("Warn on insecure forms", null,
                    s.warnOnInsecureForms) { v -> update { it.copy(warnOnInsecureForms = v) } }
                SettingToggle("Block mixed content", null,
                    s.blockMixedContent) { v -> update { it.copy(blockMixedContent = v) } }
                SectionHeader("Certificates")
                Text(
                    "In Light mode certificates are verified by the Android " +
                        "WebView engine; invalid certificates block the page.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                )
            }

            SettingsCategory.EXTENSIONS -> {
                SettingToggle("Userscripts enabled", "Master switch for all userscripts",
                    s.extensionsEnabled) { v -> update { it.copy(extensionsEnabled = v) } }
                Text(
                    "Light mode runs userscripts (name + match pattern + JS). " +
                        "Full Chromium extensions need Chromium (full) mode, " +
                        "built on the VPS — they cannot run in Light mode.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                )
                Spacer(Modifier.height(12.dp))
                Button(onClick = { viewModel.navigate(Screen.Extensions) },
                    modifier = Modifier.fillMaxWidth()) { Text("Manage userscripts") }
            }

            SettingsCategory.DEVTOOLS -> {
                SettingToggle("DevTools enabled", "Console, DOM, network and storage inspection",
                    s.devToolsEnabled) { v -> update { it.copy(devToolsEnabled = v) } }
                Text(
                    "In Light mode DevTools inspect the active tab through the " +
                        "WebView engine: evaluate JS, read the DOM and storage, " +
                        "and list the requests the page made.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                )
                Spacer(Modifier.height(12.dp))
                Button(onClick = { viewModel.navigate(Screen.DevTools) },
                    modifier = Modifier.fillMaxWidth()) { Text("Open DevTools") }
            }

            SettingsCategory.PROXY -> {
                SettingToggle("Proxy enabled", "Route traffic through the active profile",
                    s.proxyEnabled) { v -> update { it.copy(proxyEnabled = v) } }
                SettingToggle("DNS through proxy", "Prevents DNS leaks (SOCKS5 remote DNS)",
                    s.proxyDnsThroughProxy) { v -> update { it.copy(proxyDnsThroughProxy = v) } }
                SettingToggle("Bypass proxy for local addresses", null,
                    s.proxyBypassLocal) { v -> update { it.copy(proxyBypassLocal = v) } }
                val active = state.proxies.firstOrNull { it.enabled }
                SectionHeader("Active profile")
                Text(active?.let { "${it.name} · ${it.endpoint}" } ?: "None selected",
                    style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                Button(onClick = { viewModel.navigate(Screen.Proxy) },
                    modifier = Modifier.fillMaxWidth()) { Text("Manage proxy profiles") }
            }

            SettingsCategory.DOWNLOADS -> {
                SettingToggle("Ask where to save each file", null,
                    s.askDownloadLocation) { v -> update { it.copy(askDownloadLocation = v) } }
                SettingToggle("Wi-Fi only downloads", null,
                    s.downloadWifiOnly) { v -> update { it.copy(downloadWifiOnly = v) } }
                SettingSlider("Parallel downloads", s.maxParallelDownloads.toFloat(),
                    1f..8f, "${s.maxParallelDownloads}") { v ->
                    update { it.copy(maxParallelDownloads = v.roundToInt()) }
                }
                Spacer(Modifier.height(12.dp))
                Button(onClick = { viewModel.navigate(Screen.Downloads) },
                    modifier = Modifier.fillMaxWidth()) { Text("View downloads") }
            }

            SettingsCategory.ADVANCED -> {
                SettingToggle("JavaScript enabled", null, s.javascriptEnabled) { v ->
                    update { it.copy(javascriptEnabled = v) }
                }
                SettingToggle("WebGL enabled", null, s.webGlEnabled) { v ->
                    update { it.copy(webGlEnabled = v) }
                }
                SettingToggle("Hardware acceleration", null,
                    s.hardwareAcceleration) { v -> update { it.copy(hardwareAcceleration = v) } }
                SettingToggle("Preload pages", "Faster, but uses data and may leak visits",
                    s.preloadPages) { v -> update { it.copy(preloadPages = v) } }
                var ua by remember(s.userAgentOverride) { mutableStateOf(s.userAgentOverride) }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = ua, onValueChange = { ua = it },
                    label = { Text("User-agent override (blank = default)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Button(onClick = { update { it.copy(userAgentOverride = ua) } }) {
                    Text("Save user agent")
                }
            }

            SettingsCategory.STORAGE -> {
                SettingSlider("Cache limit", s.cacheLimitMb.toFloat(), 64f..2048f,
                    "${s.cacheLimitMb} MB") { v ->
                    update { it.copy(cacheLimitMb = v.roundToInt()) }
                }
                SettingSlider("History retention", s.historyRetentionDays.toFloat(),
                    7f..365f, "${s.historyRetentionDays} days") { v ->
                    update { it.copy(historyRetentionDays = v.roundToInt()) }
                }
                SectionHeader("On-device data")
                Text("Bookmarks: ${state.bookmarks.size} · History entries: ${state.history.size} · " +
                    "Downloads tracked: ${state.downloads.size}",
                    style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Per-site storage for the active tab is in DevTools → Storage. " +
                        "Clearing cookies and cache is in the privacy center.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                )
                Spacer(Modifier.height(12.dp))
                Button(onClick = { viewModel.navigate(Screen.Privacy) },
                    modifier = Modifier.fillMaxWidth()) { Text("Clear site data") }
            }

            SettingsCategory.ABOUT -> {
                val context = LocalContext.current
                val clipboard = LocalClipboardManager.current
                var showImport by remember { mutableStateOf(false) }
                var showReset by remember { mutableStateOf(false) }
                val version = remember {
                    runCatching {
                        val info = context.packageManager.getPackageInfo(context.packageName, 0)
                        "${info.versionName} (${info.versionCode})"
                    }.getOrDefault("unknown")
                }
                SectionHeader("BeeRoom")
                Text("Version $version", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(8.dp))
                Text("Engine: ${s.engineMode.label}", style = MaterialTheme.typography.bodyMedium)
                Text(
                    s.engineMode.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "On this device: ${state.bookmarks.size} bookmarks · " +
                        "${state.history.size} history entries · " +
                        "${state.downloads.size} downloads · " +
                        "${state.userscripts.size} userscripts",
                    style = MaterialTheme.typography.bodyMedium,
                )
                SectionHeader("Backup settings")
                Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            clipboard.setText(AnnotatedString(exportSettingsJson(state)))
                            viewModel.setStatus("Settings JSON copied to clipboard")
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("Export (copy JSON)") }
                    OutlinedButton(
                        onClick = { showImport = true },
                        modifier = Modifier.weight(1f),
                    ) { Text("Import (paste JSON)") }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { showReset = true },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Reset settings & theme to defaults") }
                SectionHeader("Licenses")
                Text(
                    "BeeRoom is open source. Chromium and Rust dependency licenses " +
                        "ship with release builds.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                )
                if (showImport) {
                    var text by remember { mutableStateOf("") }
                    AlertDialog(
                        onDismissRequest = { showImport = false },
                        title = { Text("Import settings") },
                        text = {
                            Column {
                                Text(
                                    "Paste settings JSON exported from BeeRoom. " +
                                        "Unknown fields are ignored.",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Spacer(Modifier.height(10.dp))
                                OutlinedTextField(
                                    value = text, onValueChange = { text = it },
                                    placeholder = { Text("{\"homepage\":\"https://…\"}") },
                                    minLines = 5, modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        },
                        confirmButton = {
                            Button(
                                enabled = text.isNotBlank(),
                                onClick = {
                                    val ok = importSettingsJson(text, viewModel)
                                    viewModel.setStatus(
                                        if (ok) "Settings imported"
                                        else "Import failed: not valid BeeRoom settings JSON",
                                    )
                                    if (ok) showImport = false
                                },
                            ) { Text("Import") }
                        },
                        dismissButton = {
                            TextButton(onClick = { showImport = false }) { Text("Cancel") }
                        },
                    )
                }
                if (showReset) {
                    AlertDialog(
                        onDismissRequest = { showReset = false },
                        title = { Text("Reset to defaults?") },
                        text = {
                            Text(
                                "Settings and theme return to defaults. Bookmarks, " +
                                    "history, downloads and userscripts are kept.",
                            )
                        },
                        confirmButton = {
                            Button(onClick = {
                                viewModel.updateSettings { SettingsState() }
                                viewModel.updateTheme { ThemeSettings() }
                                viewModel.setStatus("Settings and theme reset to defaults")
                                showReset = false
                            }) { Text("Reset") }
                        },
                        dismissButton = {
                            TextButton(onClick = { showReset = false }) { Text("Cancel") }
                        },
                    )
                }
            }
        }
        Spacer(Modifier.height(28.dp))
    }
}

/** Settings + theme as JSON for clipboard export (real, re-importable). */
private fun exportSettingsJson(state: AppState): String {
    val s = state.settings
    val t = state.theme
    return org.json.JSONObject().apply {
        put("app", "BeeRoom")
        put("toolbarPlacement", s.toolbarPlacement.name)
        put("showStartClock", s.showStartClock)
        put("compactTabs", s.compactTabs)
        put("fontScale", s.fontScale.toDouble())
        put("engineMode", s.engineMode.name)
        put("homepage", s.homepage)
        put("restoreSession", s.restoreSession)
        put("openLinksInNewTab", s.openLinksInNewTab)
        put("desktopModeDefault", s.desktopModeDefault)
        put("pullToRefresh", s.pullToRefresh)
        put("closeTabsOnExit", s.closeTabsOnExit)
        put("searchEngine", s.searchEngine.name)
        put("customSearchTemplate", s.customSearchTemplate)
        put("searxngInstance", s.searxngInstance)
        put("searchSuggestions", s.searchSuggestions)
        put("showRecentSearches", s.showRecentSearches)
        put("trackingProtection", s.trackingProtection.name)
        put("blockThirdPartyCookies", s.blockThirdPartyCookies)
        put("sendDoNotTrack", s.sendDoNotTrack)
        put("clearOnExit", s.clearOnExit)
        put("privateByDefault", s.privateByDefault)
        put("httpsOnly", s.httpsOnly)
        put("safeBrowsing", s.safeBrowsing)
        put("warnOnInsecureForms", s.warnOnInsecureForms)
        put("blockMixedContent", s.blockMixedContent)
        put("extensionsEnabled", s.extensionsEnabled)
        put("devToolsEnabled", s.devToolsEnabled)
        put("proxyEnabled", s.proxyEnabled)
        put("proxyDnsThroughProxy", s.proxyDnsThroughProxy)
        put("proxyBypassLocal", s.proxyBypassLocal)
        put("askDownloadLocation", s.askDownloadLocation)
        put("downloadWifiOnly", s.downloadWifiOnly)
        put("maxParallelDownloads", s.maxParallelDownloads)
        put("hardwareAcceleration", s.hardwareAcceleration)
        put("preloadPages", s.preloadPages)
        put("javascriptEnabled", s.javascriptEnabled)
        put("webGlEnabled", s.webGlEnabled)
        put("userAgentOverride", s.userAgentOverride)
        put("cacheLimitMb", s.cacheLimitMb)
        put("historyRetentionDays", s.historyRetentionDays)
        put("theme", org.json.JSONObject().apply {
            put("mode", t.mode.name)
            put("amoled", t.amoled)
            put("accentArgb", t.accentArgb)
            put("glassBlurDp", t.glassBlurDp.toDouble())
            put("glassTransparency", t.glassTransparency.toDouble())
            put("cornerRadiusDp", t.cornerRadiusDp.toDouble())
            put("wallpaperPreset", t.wallpaperPreset)
            put("toolbarPlacement", t.toolbarPlacement.name)
            put("dynamicColor", t.dynamicColor)
        })
    }.toString(2)
}

/** Apply exported JSON; returns false when it is not a JSON object. */
private fun importSettingsJson(text: String, viewModel: AppViewModel): Boolean {
    val root = runCatching { org.json.JSONObject(text.trim()) }.getOrNull() ?: return false
    fun bool(key: String, current: Boolean) = if (root.has(key)) root.optBoolean(key, current) else current
    fun str(key: String, current: String) = if (root.has(key)) root.optString(key, current) else current
    fun int(key: String, current: Int) = if (root.has(key)) root.optInt(key, current) else current
    fun float(key: String, current: Float) =
        if (root.has(key)) root.optDouble(key, current.toDouble()).toFloat() else current
    fun <E : Enum<E>> enum(key: String, current: E): E =
        current.javaClass.enumConstants?.firstOrNull { it.name == root.optString(key) }
            ?: current

    viewModel.updateSettings { s ->
        s.copy(
            toolbarPlacement = enum("toolbarPlacement", s.toolbarPlacement),
            showStartClock = bool("showStartClock", s.showStartClock),
            compactTabs = bool("compactTabs", s.compactTabs),
            fontScale = float("fontScale", s.fontScale).coerceIn(0.8f, 1.4f),
            engineMode = enum("engineMode", s.engineMode),
            homepage = str("homepage", s.homepage),
            restoreSession = bool("restoreSession", s.restoreSession),
            openLinksInNewTab = bool("openLinksInNewTab", s.openLinksInNewTab),
            desktopModeDefault = bool("desktopModeDefault", s.desktopModeDefault),
            pullToRefresh = bool("pullToRefresh", s.pullToRefresh),
            closeTabsOnExit = bool("closeTabsOnExit", s.closeTabsOnExit),
            searchEngine = enum("searchEngine", s.searchEngine),
            customSearchTemplate = str("customSearchTemplate", s.customSearchTemplate),
            searxngInstance = str("searxngInstance", s.searxngInstance),
            searchSuggestions = bool("searchSuggestions", s.searchSuggestions),
            showRecentSearches = bool("showRecentSearches", s.showRecentSearches),
            trackingProtection = enum("trackingProtection", s.trackingProtection),
            blockThirdPartyCookies = bool("blockThirdPartyCookies", s.blockThirdPartyCookies),
            sendDoNotTrack = bool("sendDoNotTrack", s.sendDoNotTrack),
            clearOnExit = bool("clearOnExit", s.clearOnExit),
            privateByDefault = bool("privateByDefault", s.privateByDefault),
            httpsOnly = bool("httpsOnly", s.httpsOnly),
            safeBrowsing = bool("safeBrowsing", s.safeBrowsing),
            warnOnInsecureForms = bool("warnOnInsecureForms", s.warnOnInsecureForms),
            blockMixedContent = bool("blockMixedContent", s.blockMixedContent),
            extensionsEnabled = bool("extensionsEnabled", s.extensionsEnabled),
            devToolsEnabled = bool("devToolsEnabled", s.devToolsEnabled),
            proxyEnabled = bool("proxyEnabled", s.proxyEnabled),
            proxyDnsThroughProxy = bool("proxyDnsThroughProxy", s.proxyDnsThroughProxy),
            proxyBypassLocal = bool("proxyBypassLocal", s.proxyBypassLocal),
            askDownloadLocation = bool("askDownloadLocation", s.askDownloadLocation),
            downloadWifiOnly = bool("downloadWifiOnly", s.downloadWifiOnly),
            maxParallelDownloads = int("maxParallelDownloads", s.maxParallelDownloads).coerceIn(1, 8),
            hardwareAcceleration = bool("hardwareAcceleration", s.hardwareAcceleration),
            preloadPages = bool("preloadPages", s.preloadPages),
            javascriptEnabled = bool("javascriptEnabled", s.javascriptEnabled),
            webGlEnabled = bool("webGlEnabled", s.webGlEnabled),
            userAgentOverride = str("userAgentOverride", s.userAgentOverride),
            cacheLimitMb = int("cacheLimitMb", s.cacheLimitMb).coerceIn(64, 2048),
            historyRetentionDays = int("historyRetentionDays", s.historyRetentionDays).coerceIn(7, 365),
        )
    }
    root.optJSONObject("theme")?.let { th ->
        viewModel.updateTheme { t ->
            t.copy(
                mode = runCatching { ThemeMode.valueOf(th.optString("mode")) }.getOrDefault(t.mode),
                amoled = if (th.has("amoled")) th.optBoolean("amoled", t.amoled) else t.amoled,
                accentArgb = if (th.has("accentArgb")) th.optLong("accentArgb", t.accentArgb) else t.accentArgb,
                glassBlurDp = th.optDouble("glassBlurDp", t.glassBlurDp.toDouble()).toFloat().coerceIn(0f, 40f),
                glassTransparency = th.optDouble("glassTransparency", t.glassTransparency.toDouble()).toFloat().coerceIn(0f, 0.9f),
                cornerRadiusDp = th.optDouble("cornerRadiusDp", t.cornerRadiusDp.toDouble()).toFloat().coerceIn(0f, 36f),
                wallpaperPreset = th.optString("wallpaperPreset", t.wallpaperPreset),
                toolbarPlacement = runCatching {
                    ToolbarPlacement.valueOf(th.optString("toolbarPlacement"))
                }.getOrDefault(t.toolbarPlacement),
                dynamicColor = if (th.has("dynamicColor")) th.optBoolean("dynamicColor", t.dynamicColor) else t.dynamicColor,
            )
        }
    }
    return true
}
