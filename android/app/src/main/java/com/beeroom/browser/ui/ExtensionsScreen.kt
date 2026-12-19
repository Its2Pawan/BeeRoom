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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.beeroom.browser.core.UserScript

/**
 * Extensions in Light mode = userscripts, honestly labelled. A userscript
 * is name + match pattern + JavaScript, injected into matching pages by
 * the Light engine. Full Chromium extensions (manifest.json, chrome.*
 * APIs) need Chromium (full) mode built on the VPS — they cannot run in
 * Light mode, and this screen does not pretend to install them.
 */
@Composable
fun ExtensionsScreen(state: AppState, viewModel: AppViewModel) {
    var showAdd by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<UserScript?>(null) }
    var confirmRemove by remember { mutableStateOf<UserScript?>(null) }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(8.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Text("Extensions (userscripts) — Light mode", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(
                "Light mode runs userscripts: your JavaScript injected into " +
                    "pages whose URL matches the pattern. Full Chromium " +
                    "extensions need Chromium (full) mode (VPS build) and " +
                    "cannot be installed here.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
            )
        }
        SettingToggle(
            "Userscripts enabled",
            "Master switch for all userscripts",
            state.settings.extensionsEnabled,
        ) { v -> viewModel.updateSettings { it.copy(extensionsEnabled = v) } }
        Button(onClick = { showAdd = true }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Add userscript")
        }
        Spacer(Modifier.height(12.dp))

        if (state.userscripts.isEmpty()) {
            EmptyState(
                "No userscripts",
                "Add one with a name, a URL match pattern and JavaScript code.",
            )
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(state.userscripts, key = { it.id }) { script ->
                    GlassCard(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.Code, contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(script.name, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Matches: ${script.matchPattern}",
                                    fontSize = 11.sp, fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                                )
                            }
                            Switch(
                                checked = script.enabled && state.settings.extensionsEnabled,
                                enabled = state.settings.extensionsEnabled,
                                onCheckedChange = {
                                    viewModel.setUserScriptEnabled(script.id, it)
                                },
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (script.enabled && state.settings.extensionsEnabled) {
                                PillBadge("ACTIVE")
                            } else {
                                PillBadge("DISABLED")
                            }
                            Text(
                                "${script.code.lines().size} lines of JavaScript",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { viewing = script }) {
                                Text("View code")
                            }
                            OutlinedButton(onClick = { confirmRemove = script }) {
                                Icon(Icons.Filled.Delete, contentDescription = null)
                                Spacer(Modifier.width(6.dp)); Text("Delete")
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }

    if (showAdd) {
        var name by remember { mutableStateOf("") }
        var pattern by remember { mutableStateOf("*://*/*") }
        var code by remember { mutableStateOf("") }
        val valid = name.isNotBlank() && pattern.isNotBlank() && code.isNotBlank()
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Add userscript") },
            text = {
                Column {
                    OutlinedTextField(
                        value = name, onValueChange = { name = it },
                        label = { Text("Name") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = pattern, onValueChange = { pattern = it },
                        label = { Text("Match pattern") },
                        placeholder = { Text("*://*.example.com/*") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "* matches anything. Example: *://*.example.com/* " +
                            "runs on every example.com page; *://*/* runs everywhere.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = code, onValueChange = { code = it },
                        label = { Text("JavaScript code") },
                        placeholder = { Text("document.body.style.background = '#e3f2fd';") },
                        minLines = 6, modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = valid,
                    onClick = {
                        viewModel.addUserScript(name.trim(), pattern.trim(), code)
                        viewModel.setStatus("Userscript added: ${name.trim()}")
                        showAdd = false
                    },
                ) { Text("Add") }
            },
            dismissButton = {
                TextButton(onClick = { showAdd = false }) { Text("Cancel") }
            },
        )
    }

    viewing?.let { script ->
        AlertDialog(
            onDismissRequest = { viewing = null },
            title = { Text(script.name) },
            text = {
                Column {
                    Text(
                        "Matches: ${script.matchPattern}",
                        fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        script.code.take(4000),
                        fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                    )
                    if (script.code.length > 4000) {
                        Text(
                            "… (${script.code.length - 4000} more characters)",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                        )
                    }
                }
            },
            confirmButton = { Button(onClick = { viewing = null }) { Text("Close") } },
        )
    }

    confirmRemove?.let { script ->
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text("Delete ${script.name}?") },
            text = { Text("The userscript and its code will be removed from this profile.") },
            confirmButton = {
                Button(onClick = {
                    viewModel.removeUserScript(script.id)
                    confirmRemove = null
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemove = null }) { Text("Cancel") }
            },
        )
    }
}
