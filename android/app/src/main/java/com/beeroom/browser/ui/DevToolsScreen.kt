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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.beeroom.browser.engine.ChromiumEngine
import com.beeroom.browser.engine.LightEngine

private enum class DevToolsTab(val label: String) {
    CONSOLE("Console"), DOM("DOM"), NETWORK("Network"), STORAGE("Storage"),
}

/**
 * DevTools for the active tab, all real data:
 * - Console: page console messages ([AppState.consoleLog]) + evaluate JS
 *   in the page through [LightEngine.evaluateJs].
 * - DOM: document.documentElement.outerHTML from the live page.
 * - Network: requests the engine actually made ([AppState.networkRequests]).
 * - Storage: localStorage/sessionStorage/cookies dump from the live page.
 * With no Light engine (Chromium full mode not linked) a plain note is
 * shown instead of any fabricated data.
 */
@Composable
fun DevToolsScreen(state: AppState, viewModel: AppViewModel, engine: ChromiumEngine?) {
    var tab by remember { mutableStateOf(DevToolsTab.CONSOLE) }
    val light = engine as? LightEngine
    val tabId = state.activeTabId

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(
                state.activeTab?.url ?: "No active tab",
                fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.primary, maxLines = 1,
            )
            Text(
                when {
                    !state.settings.devToolsEnabled ->
                        "DevTools are off — enable them below or in Settings → DevTools"
                    light == null ->
                        "No Light engine: full Chromium DevTools need Chromium (full) mode (VPS build)"
                    else -> "Inspecting the active tab in Light mode"
                },
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
            )
        }

        if (!state.settings.devToolsEnabled) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                EmptyState(
                    "DevTools disabled",
                    "Turn DevTools on to inspect the active tab.",
                )
                Button(
                    onClick = { viewModel.updateSettings { it.copy(devToolsEnabled = true) } },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Enable DevTools") }
            }
            return@Column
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
            DevToolsTab.CONSOLE -> ConsolePane(state, viewModel, light, tabId)
            DevToolsTab.DOM -> EvaluatePane(
                light = light, tabId = tabId,
                title = "Live DOM (outerHTML, first 20,000 characters)",
                script = "(function(){return document.documentElement.outerHTML.slice(0,20000)})()",
            )
            DevToolsTab.NETWORK -> NetworkPane(state, viewModel)
            DevToolsTab.STORAGE -> EvaluatePane(
                light = light, tabId = tabId,
                title = "localStorage, sessionStorage and cookies of the active page",
                script = "(function(){function dump(s){var o={};for(var i=0;i<s.length;i++)" +
                    "{var k=s.key(i);o[k]=String(s.getItem(k)).slice(0,500)}return o}" +
                    "return JSON.stringify({localStorage:dump(localStorage)," +
                    "sessionStorage:dump(sessionStorage),cookies:document.cookie},null,2)})()",
            )
        }
    }
}

// ----------------------------------------------------------------- console
@Composable
private fun ConsolePane(
    state: AppState,
    viewModel: AppViewModel,
    light: LightEngine?,
    tabId: Long,
) {
    var filter by remember { mutableStateOf<ConsoleLevel?>(null) }
    var query by remember { mutableStateOf("") }
    var input by remember { mutableStateOf("") }
    val visible = state.consoleLog.filter {
        (filter == null || it.level == filter) &&
            (query.isBlank() || it.message.contains(query, true))
    }

    fun evaluate() {
        val code = input.trim()
        if (code.isEmpty()) return
        input = ""
        viewModel.addConsole(ConsoleLevel.LOG, "> $code")
        if (light == null) {
            viewModel.addConsole(
                ConsoleLevel.WARN,
                "Not evaluated: no Light engine (Chromium full mode needs the VPS build).",
            )
            return
        }
        light.evaluateJs(tabId, code) { result ->
            viewModel.addConsole(ConsoleLevel.LOG, unquoteJsResult(result))
        }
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
            FilterChip(
                selected = filter == null, onClick = { filter = null },
                label = { Text("All (${state.consoleLog.size})") },
            )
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
                item {
                    EmptyState(
                        "Console is empty",
                        "Page console messages appear here. Evaluate JavaScript below.",
                    )
                }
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
                            Text(
                                entry.source, fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                            )
                        }
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                singleLine = true,
                placeholder = { Text("> Evaluate JavaScript in the active tab") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { evaluate() }),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { evaluate() }, enabled = input.isNotBlank()) {
                Text("Run")
            }
        }
    }
}

// ------------------------------------------------------- DOM / storage panes
@Composable
private fun EvaluatePane(
    light: LightEngine?,
    tabId: Long,
    title: String,
    script: String,
) {
    var output by remember(tabId, script) { mutableStateOf<String?>(null) }
    var loading by remember(tabId, script) { mutableStateOf(false) }

    fun refresh() {
        if (light == null) return
        loading = true
        light.evaluateJs(tabId, script) { result ->
            output = if (result == null) "" else unquoteJsResult(result)
            loading = false
        }
    }
    LaunchedEffect(tabId, script, light) { refresh() }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title, fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(onClick = { refresh() }, enabled = light != null && !loading) {
                Icon(Icons.Filled.Refresh, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(if (loading) "Loading…" else "Refresh")
            }
        }
        Spacer(Modifier.height(10.dp))
        when {
            light == null -> EmptyState(
                "No Light engine",
                "This needs the Light engine, or Chromium (full) mode from the VPS build.",
            )
            output == null -> EmptyState("Loading…", "Reading from the active page.")
            output.isNullOrBlank() || output == "null" -> EmptyState(
                "Nothing here",
                "The active page returned no data (open a web page first).",
            )
            else -> Text(
                output!!.take(20_000),
                fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(rememberScrollState()),
            )
        }
    }
}

// ----------------------------------------------------------------- network
@Composable
private fun NetworkPane(state: AppState, viewModel: AppViewModel) {
    var query by remember { mutableStateOf("") }
    val requests = state.networkRequests.filter {
        query.isBlank() || it.url.contains(query, true) || it.type.contains(query, true)
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SearchField(query, { query = it }, "Filter requests", Modifier.weight(1f))
            IconButton(
                onClick = { viewModel.clearNetworkRequests() },
                enabled = state.networkRequests.isNotEmpty(),
            ) {
                Icon(Icons.Filled.Delete, contentDescription = "Clear network log")
            }
        }
        Spacer(Modifier.height(10.dp))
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
        if (requests.isEmpty()) {
            EmptyState(
                if (state.networkRequests.isEmpty()) "No requests yet" else "No matches",
                if (state.networkRequests.isEmpty())
                    "Requests the active page makes will appear here."
                else "Nothing matches your filter.",
            )
        } else {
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
                                req.status == 0 -> MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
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
                        "${requests.size} requests · " +
                            "${formatBytes(requests.sumOf { it.sizeBytes })} transferred",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

/** WebView returns JSON-encoded results; unwrap strings for display. */
private fun unquoteJsResult(result: String?): String = when {
    result == null -> "(no live page for the active tab — open a web page first)"
    result == "null" -> "undefined"
    result.length >= 2 && result.startsWith("\"") && result.endsWith("\"") ->
        runCatching { org.json.JSONArray("[$result]").optString(0, result) }
            .getOrDefault(result)
    else -> result
}
