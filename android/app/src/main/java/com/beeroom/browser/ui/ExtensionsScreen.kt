package com.beeroom.browser.ui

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.beeroom.browser.core.ExtensionCompatibility
import com.beeroom.browser.core.ExtensionUi

/**
 * Extension manager: list with enable/disable, permissions detail,
 * compatibility badge (from extensions.rs unsupported_apis), remove,
 * and unpacked installs gated behind developer mode.
 */
@Composable
fun ExtensionsScreen(state: AppState, viewModel: AppViewModel) {
    var detail by remember { mutableStateOf<ExtensionUi?>(null) }
    var confirmRemove by remember { mutableStateOf<ExtensionUi?>(null) }
    var showInstall by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(8.dp))
        SettingToggle(
            "Extensions enabled",
            "Master switch for the extension runtime",
            state.settings.extensionsEnabled,
        ) { v -> viewModel.updateSettings { it.copy(extensionsEnabled = v) } }
        SettingToggle(
            "Developer mode",
            "Required to install unpacked extensions",
            state.settings.extensionDevMode,
        ) { v -> viewModel.updateSettings { it.copy(extensionDevMode = v) } }

        if (state.settings.extensionDevMode) {
            Spacer(Modifier.height(8.dp))
            Button(onClick = { showInstall = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.FolderOpen, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Install unpacked extension")
            }
        }
        Spacer(Modifier.height(12.dp))

        if (state.extensions.isEmpty()) {
            EmptyState("No extensions", "Installed extensions will appear here.")
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(state.extensions, key = { it.id }) { ext ->
                    GlassCard(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Extension, contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(ext.name, fontWeight = FontWeight.SemiBold)
                                Text("v${ext.version} · ${ext.id}", fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f))
                            }
                            Switch(
                                checked = ext.enabled && state.settings.extensionsEnabled,
                                enabled = state.settings.extensionsEnabled,
                                onCheckedChange = { viewModel.setExtensionEnabled(ext.id, it) },
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(ext.description, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.75f))
                        Spacer(Modifier.height(10.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CompatibilityBadge(ext.compatibility)
                            if (ext.fromUnpacked) PillBadge("UNPACKED")
                            if (!ext.enabled) PillBadge("DISABLED")
                        }
                        if (ext.unsupportedApis.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Warning, contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "Unsupported APIs: ${ext.unsupportedApis.joinToString(", ")}",
                                    fontSize = 12.sp, color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { detail = ext }) {
                                Text("Permissions (${ext.permissions.size + ext.hostPermissions.size})")
                            }
                            OutlinedButton(onClick = { confirmRemove = ext }) {
                                Icon(Icons.Filled.Delete, contentDescription = null)
                                Spacer(Modifier.width(6.dp)); Text("Remove")
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }

    detail?.let { ext ->
        AlertDialog(
            onDismissRequest = { detail = null },
            title = { Text(ext.name) },
            text = {
                Column {
                    Text("Version ${ext.version}", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(10.dp))
                    Text("Permissions", fontWeight = FontWeight.SemiBold)
                    if (ext.permissions.isEmpty()) Text("• none", fontSize = 13.sp)
                    ext.permissions.forEach { Text("• $it", fontSize = 13.sp) }
                    Spacer(Modifier.height(10.dp))
                    Text("Host access", fontWeight = FontWeight.SemiBold)
                    if (ext.hostPermissions.isEmpty()) Text("• none", fontSize = 13.sp)
                    ext.hostPermissions.forEach { Text("• $it", fontSize = 13.sp) }
                    if (ext.unsupportedApis.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text("Unsupported on BeeRoom", fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.error)
                        ext.unsupportedApis.forEach {
                            Text("• $it", fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            confirmButton = { Button(onClick = { detail = null }) { Text("Close") } },
        )
    }

    confirmRemove?.let { ext ->
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text("Remove ${ext.name}?") },
            text = { Text("Its data and permissions will be deleted from this profile.") },
            confirmButton = {
                Button(onClick = {
                    viewModel.removeExtension(ext.id)
                    confirmRemove = null
                }) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemove = null }) { Text("Cancel") }
            },
        )
    }

    if (showInstall) {
        var path by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showInstall = false },
            title = { Text("Install unpacked") },
            text = {
                Column {
                    Text(
                        "Folder containing manifest.json. The Rust core parses " +
                            "and risk-checks the manifest before anything runs.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = path, onValueChange = { path = it },
                        label = { Text("Extension folder path") },
                        placeholder = { Text("/sdcard/Download/my-extension") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = path.isNotBlank(),
                    onClick = {
                        viewModel.installUnpacked(path.trim())
                        showInstall = false
                    },
                ) { Text("Install") }
            },
            dismissButton = {
                TextButton(onClick = { showInstall = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun CompatibilityBadge(compatibility: ExtensionCompatibility) {
    when (compatibility) {
        ExtensionCompatibility.FULL -> PillBadge("COMPATIBLE", Color(0xFF69F0AE))
        ExtensionCompatibility.PARTIAL -> PillBadge("PARTIAL", Color(0xFFFFAB40))
        ExtensionCompatibility.UNSUPPORTED ->
            PillBadge("UNSUPPORTED APIs", MaterialTheme.colorScheme.error)
    }
}
