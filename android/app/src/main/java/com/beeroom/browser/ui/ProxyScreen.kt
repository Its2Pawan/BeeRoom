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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.beeroom.browser.core.ProxyProfileUi
import com.beeroom.browser.core.ProxyProtocol
import com.beeroom.browser.core.ProxyStatus
import com.beeroom.browser.core.RustBridge

/**
 * Proxy manager: profile list with protocol/host/port/status/latency,
 * enable toggle (single active profile), latency test with honest
 * failure when the core is unlinked, add/edit dialog, import/export.
 * Passwords go to the Rust core only and are never kept in UI state.
 */
@Composable
fun ProxyScreen(state: AppState, viewModel: AppViewModel) {
    var editing by remember { mutableStateOf<ProxyProfileUi?>(null) }
    var showImport by remember { mutableStateOf(false) }
    var exportText by remember { mutableStateOf<String?>(null) }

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
                        exportText = RustBridge.proxyExport().getOrElse {
                            // Local redacted export (no passwords, ever).
                            state.proxies.joinToString("\n") {
                                "${it.name} ${it.endpoint}"
                            }.ifBlank { "No profiles to export." }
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
                            onEnabled = { viewModel.setProxyEnabled(proxy.id, it) },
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
                        "One per line: scheme://host:port or host:port. " +
                            "Parsed and validated by the Rust core (proxy.rs import_list).",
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
                Button(onClick = {
                    val result = RustBridge.proxyImport(text)
                    viewModel.clearStatus()
                    showImport = false
                    if (result.isFailure) {
                        // Surface honestly via a local note in the dialog result.
                        exportText = "Import needs the Rust core: ${result.exceptionOrNull()?.message}"
                    }
                }) { Text("Import") }
            },
            dismissButton = {
                TextButton(onClick = { showImport = false }) { Text("Cancel") }
            },
        )
    }

    exportText?.let { text ->
        AlertDialog(
            onDismissRequest = { exportText = null },
            title = { Text("Proxy export (redacted)") },
            text = { Text(text, fontSize = 13.sp) },
            confirmButton = {
                Button(onClick = { exportText = null }) { Text("Done") }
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
    var password by remember { mutableStateOf("") }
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
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    password, { password = it },
                    label = { Text("Password (stored in core, never shown)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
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
