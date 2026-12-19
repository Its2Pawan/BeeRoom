package com.beeroom.browser.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.beeroom.browser.core.ToolbarPlacement
import com.beeroom.browser.engine.ChromiumEngine

/**
 * Browser chrome: content view + glass address bar (top or bottom per
 * theme settings) + overflow menu into every power screen.
 * The content area hosts the Chromium view via AndroidView once the
 * engine is linked; until then it shows an honest placeholder.
 * This is deliberately NOT a WebView.
 */
@Composable
fun BrowserScreen(
    engine: ChromiumEngine?,
    state: AppState,
    viewModel: AppViewModel,
) {
    val tab = state.activeTab
    val tabId = tab?.id ?: 1L
    var address by remember(tab?.url) { mutableStateOf(tab?.url ?: "") }
    var menuOpen by remember { mutableStateOf(false) }
    val toolbarBottom = state.theme.toolbarPlacement == ToolbarPlacement.BOTTOM
    val tokens = LocalBeeRoomTokens.current
    val isBookmarked = state.bookmarks.any { it.url == tab?.url }

    val toolbar: @Composable () -> Unit = {
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = tokens.glassAlpha + 0.2f),
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { viewModel.navigate(Screen.Start) }) {
                    Icon(Icons.Filled.Home, contentDescription = "Start page")
                }
                IconButton(onClick = { engine?.goBack(tabId) }, enabled = engine != null) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                IconButton(onClick = { engine?.goForward(tabId) }, enabled = engine != null) {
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
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { engine?.reload(tabId) }, enabled = engine != null) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Reload")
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
                        item(if (isBookmarked) "Bookmarked" else "Bookmark this page",
                            { Icon(Icons.Filled.Star, contentDescription = null) }) {
                            tab?.let { viewModel.addBookmark(it.title, it.url) }
                        }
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
                        item("Settings", { Icon(Icons.Filled.Settings, contentDescription = null) }) {
                            viewModel.navigate(Screen.Settings)
                        }
                    }
                }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (!toolbarBottom) toolbar()
        if (engine != null) {
            AndroidView(
                factory = { engine.createContentView(tabId) },
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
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
                        "Build it on the VPS with scripts/build-chromium.sh. " +
                            "BeeRoom does not fall back to WebView, so this page " +
                            "cannot render until the fork build is linked. " +
                            "Navigation, tabs, bookmarks and settings above are fully live UI.",
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                    )
                    Spacer(Modifier.height(10.dp))
                    SampleDataBadge(state.usingSampleData)
                }
            }
        }
        if (toolbarBottom) toolbar()
    }
}
