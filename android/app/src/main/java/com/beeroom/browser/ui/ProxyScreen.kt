package com.beeroom.browser.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Language
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.beeroom.browser.core.ProxyProfileUi
import com.beeroom.browser.core.ProxyProtocol
import com.beeroom.browser.core.ProxyStatus

/**
 * Proxy manager: profile list with protocol/host/port/status/latency,
 * enable toggle (single active profile; BrowserScreen applies it to the
 * Light engine), real latency test via the ViewModel, add/edit dialog,
 * paste-import of protocol://host:port lines and clipboard export.
 * Proxy passwords are not stored in Light mode (username only).
 */
@Composable
fun ProxyScreen(state: AppState, viewModel: AppViewModel) {
    var editing by remember { mutableStateOf<ProxyProfileUi?>(null) }
    var showImport by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

    Scaffold(
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    editing = ProxyProfileUi(0, "", ProxyProtocol.SOCKS5, "", 1080)
                },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Add proxy") },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(8.dp))
            SettingToggle(
                "Proxy enabled",
                "Master switch; active profile below is used",
                state.settings.proxyEnabled,
            ) { v -> viewModel.updateSettings { it.copy(proxyEnabled = v) } }
            SettingToggle(
                "DNS through proxy",
                "Remote DNS prevents leaks on SOCKS5",
                state.settings.proxyDnsThroughProxy,
            ) { v -> viewModel.updateSettings { it.copy(proxyDnsThroughProxy = v) } }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { showImport = true }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.FileDownload, contentDescription = null)
                    Spacer(Modifier.width(6.dp)); Text("Import list")
                }
                OutlinedButton(
                    onClick = {
                        if (state.proxies.isEmpty()) {
                            viewModel.setStatus("No proxy profiles to export")
                        } else {
                            clipboard.setText(
                                AnnotatedString(
                                    state.proxies.joinToString("\n") { it.endpoint },
                                ),
                            )
                            viewModel.setStatus(
                                "Copied ${state.proxies.size} proxy lines to clipboard",
                            )
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.FileUpload, contentDescription = null)
                    Spacer(Modifier.width(6.dp)); Text("Export")
                }
            }
            Spacer(Modifier.height(12.dp))

            if (state.proxies.isEmpty()) {
                EmptyState("No proxy profiles", "Add a SOCKS5 or HTTP profile to route traffic.")
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(state.proxies, key = { it.id }) { proxy ->
                        ProxyCard(
                            proxy = proxy,
                            onEnabled = { enabled ->
                                viewModel.setProxyEnabled(proxy.id, enabled)
                                viewModel.updateSettings { it.copy(proxyEnabled = enabled) }
                            },
                            onTest = { viewModel.testProxy(proxy.id) },
                            onEdit = { editing = proxy },
                            onDelete = { viewModel.removeProxy(proxy.id) },
                        )
                    }
                    item { Spacer(Modifier.height(84.dp)) }
                }
            }
        }
    }

    editing?.let { profile ->
        ProxyEditDialog(
            initial = profile,
            onDismiss = { editing = null },
            onSave = { saved ->
                viewModel.upsertProxy(saved)
                editing = null
            },
        )
    }

    if (showImport) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showImport = false },
            title = { Text("Import proxy list") },
            text = {
                Column {
                    Text(
                        "One per line: protocol://host:port " +
                            "(http, https, socks4, socks5) or host:port for SOCKS5.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = text, onValueChange = { text = it },
                        placeholder = { Text("socks5://127.0.0.1:1080") },
                        minLines = 4, modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = text.isNotBlank(),
                    onClick = {
                        var imported = 0
                        var skipped = 0
                        text.lines().map { it.trim() }.filter { it.isNotEmpty() }
                            .forEach { line ->
                                val parsed = parseProxyLine(line)
                                if (parsed == null) {
                                    skipped++
                                } else {
                                    viewModel.upsertProxy(parsed)
                                    imported++
                                }
                            }
                        viewModel.setStatus(
                            "Imported $imported proxies" +
                                if (skipped > 0) ", skipped $skipped invalid lines" else "",
                        )
                        showImport = false
                    },
                ) { Text("Import") }
            },
            dismissButton = {
                TextButton(onClick = { showImport = false }) { Text("Cancel") }
            },
        )
    }

}

@Composable
private fun ProxyCard(
    proxy: ProxyProfileUi,
    onEnabled: (Boolean) -> Unit,
    onTest: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Language, contentDescription = null,
                tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(proxy.name.ifBlank { proxy.host }, fontWeight = FontWeight.SemiBold)
                Text(
                    "${proxy.protocol.wire}://${proxy.host}:${proxy.port}" +
                        if (proxy.username.isNotBlank()) " · user ${proxy.username}" else "",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                )
            }
            Switch(checked = proxy.enabled, onCheckedChange = onEnabled)
        }
        Spacer(Modifier.height(10.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (proxy.status) {
                ProxyStatus.OK -> PillBadge(
                    "OK${proxy.latencyMs?.let { " · ${it} ms" } ?: ""}", Color(0xFF69F0AE),
                )
                ProxyStatus.FAILED -> PillBadge("FAILED", MaterialTheme.colorScheme.error)
                ProxyStatus.TESTING -> {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text("Testing…", fontSize = 12.sp)
                }
                ProxyStatus.UNTESTED -> PillBadge("UNTESTED")
            }
            if (proxy.enabled) PillBadge("ACTIVE")
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onTest, enabled = proxy.status != ProxyStatus.TESTING) {
                Text("Test")
            }
            IconButton(onClick = onEdit) {
                Icon(Icons.Filled.Edit, contentDescription = "Edit proxy")
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete proxy")
            }
        }
    }
}

@Composable
private fun ProxyEditDialog(
    initial: ProxyProfileUi,
    onDismiss: () -> Unit,
    onSave: (ProxyProfileUi) -> Unit,
) {
    var name by remember { mutableStateOf(initial.name) }
    var protocol by remember { mutableStateOf(initial.protocol) }
    var host by remember { mutableStateOf(initial.host) }
    var port by remember { mutableStateOf(initial.port.toString()) }
    var username by remember { mutableStateOf(initial.username) }
    val portInt = port.toIntOrNull()
    val valid = host.isNotBlank() && portInt != null && portInt in 1..65535

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) "Add proxy" else "Edit proxy") },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text("Name") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                SettingSelector(
                    title = "Protocol",
                    options = ProxyProtocol.entries,
                    selected = protocol,
                    label = { it.wire.uppercase() },
                    onSelect = { protocol = it },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(host, { host = it }, label = { Text("Host") },
                        placeholder = { Text("127.0.0.1") }, singleLine = true,
                        modifier = Modifier.weight(2f))
                    OutlinedTextField(port, { port = it.filter { c -> c.isDigit() } },
                        label = { Text("Port") }, singleLine = true,
                        isError = port.isNotEmpty() && !valid,
                        modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(username, { username = it },
                    label = { Text("Username (optional)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                Text(
                    "Proxy passwords are not stored in Light mode.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                )
                if (!valid && (host.isNotEmpty() || port.isNotEmpty())) {
                    Spacer(Modifier.height(8.dp))
                    Text("Enter a host and a port between 1 and 65535.",
                        color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = valid,
                onClick = {
                    onSave(
                        initial.copy(
                            name = name.ifBlank { host },
                            protocol = protocol,
                            host = host.trim(),
                            port = portInt ?: 1080,
                            username = username.trim(),
                            status = ProxyStatus.UNTESTED,
                            latencyMs = null,
                        ),
                    )
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Parse one import line: protocol://[user@]host:port or host:port (SOCKS5). */
private fun parseProxyLine(line: String): ProxyProfileUi? {
    val withScheme = if ("://" in line) line else "socks5://$line"
    val uri = runCatching { java.net.URI(withScheme) }.getOrNull() ?: return null
    val protocol = ProxyProtocol.entries.firstOrNull {
        it.wire.equals(uri.scheme, ignoreCase = true)
    } ?: return null
    val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
    val port = uri.port.takeIf { it in 1..65535 } ?: return null
    val username = uri.userInfo?.substringBefore(':') ?: ""
    return ProxyProfileUi(
        id = 0, name = host, protocol = protocol, host = host, port = port,
        username = username,
    )
}
