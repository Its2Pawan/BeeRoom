package com.beeroom.browser.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.beeroom.browser.core.ConsoleLevel
import com.beeroom.browser.core.DomNode
import com.beeroom.browser.core.SampleData

private enum class DevToolsTab(val label: String) {
    CONSOLE("Console"), DOM("DOM"), NETWORK("Network"),
    STORAGE("Storage"), DEVICE("Device"),
}

/**
 * DevTools UI: Console / DOM / Network / Storage / Device.
 * Data is the marked sample set until the engine exposes CDP
 * (localhost only, security.rs devtools_bind_allowed); the shapes here
 * match what the engine interface will stream.
 */
@Composable
fun DevToolsScreen(state: AppState, viewModel: AppViewModel) {
    var tab by remember { mutableStateOf(DevToolsTab.CONSOLE) }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    state.activeTab?.url ?: "No active tab",
                    fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.primary, maxLines = 1,
                )
                Text(
                    if (state.settings.devToolsEnabled) "CDP endpoint: localhost only"
                    else "DevTools disabled in Settings → DevTools",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                )
            }
            SampleDataBadge(state.usingSampleData)
        }
        TabRow(selectedTabIndex = tab.ordinal) {
            DevToolsTab.entries.forEach { entry ->
                Tab(
                    selected = tab == entry,
                    onClick = { tab = entry },
                    text = { Text(entry.label) },
                )
            }
        }
        when (tab) {
            DevToolsTab.CONSOLE -> ConsolePane(state, viewModel)
            DevToolsTab.DOM -> DomPane()
            DevToolsTab.NETWORK -> NetworkPane(state, viewModel)
            DevToolsTab.STORAGE -> StoragePane()
            DevToolsTab.DEVICE -> DevicePane(state, viewModel)
        }
    }
}

// ----------------------------------------------------------------- console
@Composable
private fun ConsolePane(state: AppState, viewModel: AppViewModel) {
    var filter by remember { mutableStateOf<ConsoleLevel?>(null) }
    var query by remember { mutableStateOf("") }
    var input by remember { mutableStateOf("") }
    val visible = state.consoleLog.filter {
        (filter == null || it.level == filter) &&
            (query.isBlank() || it.message.contains(query, true))
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SearchField(query, { query = it }, "Filter console", Modifier.weight(1f))
            IconButton(onClick = { viewModel.clearConsole() }) {
                Icon(Icons.Filled.Delete, contentDescription = "Clear console")
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(selected = filter == null, onClick = { filter = null },
                label = { Text("All (${state.consoleLog.size})") })
            ConsoleLevel.entries.forEach { level ->
                FilterChip(
                    selected = filter == level,
                    onClick = { filter = if (filter == level) null else level },
                    label = { Text(level.name.lowercase()) },
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        LazyColumn(Modifier.weight(1f)) {
            if (visible.isEmpty()) {
                item { EmptyState("Console is empty", "Logs from the page will appear here.") }
            }
            items(visible, key = { it.id }) { entry ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                    Text(
                        entry.level.name,
                        fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = when (entry.level) {
                            ConsoleLevel.ERROR -> MaterialTheme.colorScheme.error
                            ConsoleLevel.WARN -> Color(0xFFFFAB40)
                            ConsoleLevel.INFO -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                        },
                        modifier = Modifier.width(52.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(entry.message, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                        if (entry.source.isNotBlank()) {
                            Text(entry.source, fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f))
                        }
                    }
                }
            }
        }
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            singleLine = true,
            placeholder = { Text("> Evaluate JavaScript (needs engine link)") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                if (input.isNotBlank()) {
                    viewModel.addConsole(ConsoleLevel.LOG, "> $input")
                    viewModel.addConsole(
                        ConsoleLevel.WARN,
                        "Not evaluated: Chromium engine not linked yet.",
                    )
                    input = ""
                }
            }),
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
        )
    }
}

// --------------------------------------------------------------------- DOM
@Composable
private fun DomPane() {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(10.dp))
        Text(
            "Sample tree — real DOM streams from the engine via CDP DOM.getDocument.",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
        )
        Spacer(Modifier.height(10.dp))
        LazyColumn(Modifier.fillMaxSize()) {
            item { DomNodeRow(SampleData.domTree, depth = 0) }
        }
    }
}

@Composable
private fun DomNodeRow(node: DomNode, depth: Int) {
    var expanded by remember(node) { mutableStateOf(depth < 2) }
    Column(Modifier.padding(start = (depth * 18).dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (node.children.isNotEmpty()) {
                IconButton(onClick = { expanded = !expanded }) {
                    Icon(
                        if (expanded) Icons.Filled.KeyboardArrowDown
                        else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = if (expanded) "Collapse" else "Expand",
                    )
                }
            } else {
                Spacer(Modifier.width(48.dp))
            }
            Text(
                buildString {
                    append("<${node.tag}")
                    if (node.attributes.isNotBlank()) append(" ${node.attributes}")
                    append(">")
                    if (node.text.isNotBlank()) append(" ${node.text}")
                    if (node.children.isEmpty()) append(" </${node.tag}>")
                },
                fontSize = 13.sp, fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (expanded) {
            node.children.forEach { child -> DomNodeRow(child, depth + 1) }
            if (node.children.isNotEmpty()) {
                Text(
                    "</${node.tag}>",
                    fontSize = 13.sp, fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 48.dp),
                )
            }
        }
    }
}

// ----------------------------------------------------------------- network
@Composable
private fun NetworkPane(state: AppState, viewModel: AppViewModel) {
    var query by remember { mutableStateOf("") }
    val requests = SampleData.networkRequests.filter {
        query.isBlank() || it.url.contains(query, true) || it.type.contains(query, true)
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(10.dp))
        SearchField(query, { query = it }, "Filter requests")
        Spacer(Modifier.height(10.dp))
        SettingSelector(
            title = "Throttling",
            options = listOf("No throttling", "Fast 4G", "Slow 4G", "3G", "Offline"),
            selected = state.settings.networkThrottling,
            label = { it },
            onSelect = { v -> viewModel.updateSettings { it.copy(networkThrottling = v) } },
        )
        // Header row
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            Text("METHOD", fontSize = 10.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.width(56.dp))
            Text("STATUS", fontSize = 10.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.width(56.dp))
            Text("URL", fontSize = 10.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f))
            Text("SIZE", fontSize = 10.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.width(64.dp))
            Text("TIME", fontSize = 10.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.width(56.dp))
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(requests, key = { it.id }) { req ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(req.method, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                        modifier = Modifier.width(56.dp))
                    Text(
                        "${req.status}", fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                        color = when {
                            req.status >= 400 -> MaterialTheme.colorScheme.error
                            req.status >= 300 -> Color(0xFFFFAB40)
                            else -> Color(0xFF69F0AE)
                        },
                        modifier = Modifier.width(56.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(req.url, fontSize = 12.sp, maxLines = 1,
                            fontFamily = FontFamily.Monospace)
                        Text(req.type, fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f))
                    }
                    Text(formatBytes(req.sizeBytes), fontSize = 12.sp,
                        modifier = Modifier.width(64.dp))
                    Text("${req.durationMs} ms", fontSize = 12.sp,
                        modifier = Modifier.width(56.dp))
                }
            }
            item {
                Spacer(Modifier.height(10.dp))
                Text(
                    "${requests.size} requests · ${formatBytes(requests.sumOf { it.sizeBytes })} transferred (sample)",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

// ----------------------------------------------------------------- storage
@Composable
private fun StoragePane() {
    val expanded = remember { mutableStateListOf<String>() }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Spacer(Modifier.height(4.dp)) }
        items(SampleData.storageSections, key = { it.title }) { section ->
            val isOpen = section.title in expanded
            GlassCard(Modifier.fillMaxWidth()) {
                ClickableRow(
                    title = section.title,
                    subtitle = "${section.entries.size} entries",
                    onClick = {
                        if (isOpen) expanded.remove(section.title)
                        else expanded.add(section.title)
                    },
                    trailing = {
                        Icon(
                            if (isOpen) Icons.Filled.KeyboardArrowDown
                            else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                        )
                    },
                )
                if (isOpen) {
                    section.entries.forEach { (key, value) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Text(key, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Text(value, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                                modifier = Modifier.weight(1.4f))
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

// ------------------------------------------------------------------ device
@Composable
private fun DevicePane(state: AppState, viewModel: AppViewModel) {
    var width by remember { mutableStateOf("412") }
    var height by remember { mutableStateOf("915") }
    var dpr by remember { mutableStateOf("2.625") }
    var touch by remember { mutableStateOf(true) }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(10.dp))
        SectionHeader("Viewport emulation", "Applies when the engine is linked")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(width, { width = it.filter { c -> c.isDigit() } },
                label = { Text("Width (dp)") }, singleLine = true,
                modifier = Modifier.weight(1f))
            OutlinedTextField(height, { height = it.filter { c -> c.isDigit() } },
                label = { Text("Height (dp)") }, singleLine = true,
                modifier = Modifier.weight(1f))
            OutlinedTextField(dpr, { dpr = it },
                label = { Text("DPR") }, singleLine = true,
                modifier = Modifier.weight(1f))
        }
        SettingToggle("Touch emulation", null, touch) { touch = it }
        SettingToggle(
            "Desktop mode (active tab)",
            "Sends a desktop user agent and wide viewport",
            state.settings.desktopModeDefault,
        ) { v -> viewModel.updateSettings { it.copy(desktopModeDefault = v) } }
        SectionHeader("Presets")
        SettingSelector(
            title = "Device preset",
            options = listOf("This device", "Pixel 8", "Galaxy S24", "iPhone 15", "Desktop 1440p"),
            selected = "This device",
            label = { it },
            onSelect = { preset ->
                when (preset) {
                    "Pixel 8" -> { width = "412"; height = "915"; dpr = "2.625" }
                    "Galaxy S24" -> { width = "360"; height = "780"; dpr = "3.0" }
                    "iPhone 15" -> { width = "393"; height = "852"; dpr = "3.0" }
                    "Desktop 1440p" -> { width = "2560"; height = "1440"; dpr = "1.0" }
                    else -> { width = "412"; height = "915"; dpr = "2.625" }
                }
            },
        )
        Text(
            "Current: ${width}×${height} @${dpr}x${if (touch) ", touch" else ""}",
            fontSize = 12.sp, fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}
