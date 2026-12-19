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
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.beeroom.browser.core.RustBridge
import com.beeroom.browser.core.EngineMode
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
    EXTENSIONS("Extensions", "Runtime, developer mode, updates"),
    DEVTOOLS("DevTools", "Console, inspector, network tools"),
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
        SampleDataBadge(state.usingSampleData)
        SectionHeader("Power tools")
        ClickableRow("Theme editor", "Accent, glass, wallpaper, live preview",
            onClick = { viewModel.navigate(Screen.ThemeEditor) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
        ClickableRow("Proxy manager", "SOCKS5 / HTTP profiles, latency test",
            onClick = { viewModel.navigate(Screen.Proxy) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
        ClickableRow("Extension manager", "Enable, permissions, unpacked installs",
            onClick = { viewModel.navigate(Screen.Extensions) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
        ClickableRow("DevTools", "Console, DOM, network, storage, device",
            onClick = { viewModel.navigate(Screen.DevTools) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
        ClickableRow("Privacy center", "Clear data, cookies, site permissions",
            onClick = { viewModel.navigate(Screen.Privacy) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
        ClickableRow("Downloads", "Progress, pause, resume",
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
                    "Certificate viewer and per-site exceptions arrive with the " +
                        "Chromium engine link; nothing is faked here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                )
            }

            SettingsCategory.EXTENSIONS -> {
                SettingToggle("Extensions enabled", "Master switch for the runtime",
                    s.extensionsEnabled) { v -> update { it.copy(extensionsEnabled = v) } }
                SettingToggle("Developer mode", "Allow installing unpacked extensions",
                    s.extensionDevMode) { v -> update { it.copy(extensionDevMode = v) } }
                SettingToggle("Auto-update extensions", null,
                    s.autoUpdateExtensions) { v -> update { it.copy(autoUpdateExtensions = v) } }
                Spacer(Modifier.height(12.dp))
                Button(onClick = { viewModel.navigate(Screen.Extensions) },
                    modifier = Modifier.fillMaxWidth()) { Text("Manage extensions") }
            }

            SettingsCategory.DEVTOOLS -> {
                SettingToggle("DevTools enabled", "Console, DOM, network inspection",
                    s.devToolsEnabled) { v -> update { it.copy(devToolsEnabled = v) } }
                SettingToggle("Localhost only", "CDP endpoint never leaves the device",
                    s.devToolsLocalhostOnly) { v -> update { it.copy(devToolsLocalhostOnly = v) } }
                SettingToggle("Persist console log", "Keep log across navigations",
                    s.consolePersistLog) { v -> update { it.copy(consolePersistLog = v) } }
                SettingSelector(
                    title = "Network throttling",
                    options = listOf("No throttling", "Fast 4G", "Slow 4G", "3G", "Offline"),
                    selected = s.networkThrottling,
                    label = { it },
                    onSelect = { v -> update { it.copy(networkThrottling = v) } },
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
                    "Exact per-origin storage accounting comes from the engine " +
                        "(DevTools → Storage). Clearing is in the privacy center.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                )
                Spacer(Modifier.height(12.dp))
                Button(onClick = { viewModel.navigate(Screen.Privacy) },
                    modifier = Modifier.fillMaxWidth()) { Text("Clear site data") }
            }

            SettingsCategory.ABOUT -> {
                SectionHeader("BeeRoom")
                Text("Version 0.1.0 (scaffold)", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(8.dp))
                ClickableRow("Rust core",
                    if (RustBridge.isAvailable) "Linked" else "Not linked — build with scripts/build-rust.sh",
                    onClick = {})
                ClickableRow("Chromium engine",
                    "Not linked — build with scripts/build-chromium.sh (no WebView fallback)",
                    onClick = {})
                ClickableRow("Data shown",
                    if (state.usingSampleData) "Marked sample data" else "Live core data",
                    onClick = {})
                SectionHeader("Licenses")
                Text(
                    "BeeRoom is open source. Chromium and Rust dependency licenses " +
                        "ship with release builds.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                )
            }
        }
        Spacer(Modifier.height(28.dp))
    }
}
