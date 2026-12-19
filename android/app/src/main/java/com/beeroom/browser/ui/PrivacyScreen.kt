package com.beeroom.browser.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.beeroom.browser.core.ClearRange
import com.beeroom.browser.core.RustBridge
import com.beeroom.browser.core.TrackingProtection

/**
 * Privacy center: tracking-protection level, cookie controls, clear-data
 * with time ranges (privacy.rs ClearDataPlan), and per-site permissions.
 */
@Composable
fun PrivacyScreen(state: AppState, viewModel: AppViewModel) {
    val s = state.settings
    var showClear by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Text("Your data stays on this device", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(
                "BeeRoom has no account and no sync server. History, bookmarks " +
                    "and settings live in the local Rust-owned store; private tabs " +
                    "never write to it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
            )
            Spacer(Modifier.height(8.dp))
            SampleDataBadge(state.usingSampleData)
        }

        SectionHeader("Tracking protection")
        SettingSelector(
            title = "Level",
            options = TrackingProtection.entries,
            selected = s.trackingProtection,
            label = { it.name.lowercase().replaceFirstChar { c -> c.uppercase() } },
            onSelect = { level ->
                viewModel.updateSettings { it.copy(trackingProtection = level) }
                RustBridge.trackingProtectionSet(level)
            },
        )
        Text(
            when (s.trackingProtection) {
                TrackingProtection.STANDARD ->
                    "Blocks known trackers and third-party cookies."
                TrackingProtection.STRICT ->
                    "Blocks trackers, fingerprinting scripts and cross-site cookies. Some sites may break."
                TrackingProtection.OFF ->
                    "No tracker blocking. Not recommended."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
        )

        SectionHeader("Cookies")
        SettingToggle("Block third-party cookies", null, s.blockThirdPartyCookies) { v ->
            viewModel.updateSettings { it.copy(blockThirdPartyCookies = v) }
        }
        SettingToggle("Send Do Not Track", null, s.sendDoNotTrack) { v ->
            viewModel.updateSettings { it.copy(sendDoNotTrack = v) }
        }
        SettingToggle("Clear data on exit", "History, cookies and cache",
            s.clearOnExit) { v -> viewModel.updateSettings { it.copy(clearOnExit = v) } }
        SettingToggle("Private by default", "New tabs open private",
            s.privateByDefault) { v -> viewModel.updateSettings { it.copy(privateByDefault = v) } }

        SectionHeader("Clear browsing data")
        Button(onClick = { showClear = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Choose what to clear…")
        }

        SectionHeader("Site permissions", "Per-origin camera, mic, location and more")
        if (state.sitePermissions.isEmpty()) {
            Text("No site has been granted anything.",
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f))
        } else {
            state.sitePermissions.forEach { perm ->
                GlassCard(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                    Text(perm.origin, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Spacer(Modifier.height(4.dp))
                    PermissionToggle("Camera", perm.camera) { v ->
                        viewModel.updateSitePermission(perm.copy(camera = v))
                        RustBridge.sitePermissionSet(perm.origin, "camera", v)
                    }
                    PermissionToggle("Microphone", perm.microphone) { v ->
                        viewModel.updateSitePermission(perm.copy(microphone = v))
                        RustBridge.sitePermissionSet(perm.origin, "microphone", v)
                    }
                    PermissionToggle("Location", perm.location) { v ->
                        viewModel.updateSitePermission(perm.copy(location = v))
                        RustBridge.sitePermissionSet(perm.origin, "location", v)
                    }
                    PermissionToggle("Notifications", perm.notifications) { v ->
                        viewModel.updateSitePermission(perm.copy(notifications = v))
                        RustBridge.sitePermissionSet(perm.origin, "notifications", v)
                    }
                    PermissionToggle("JavaScript", perm.javascript) { v ->
                        viewModel.updateSitePermission(perm.copy(javascript = v))
                        RustBridge.sitePermissionSet(perm.origin, "javascript", v)
                    }
                    PermissionToggle("Cookies", perm.cookies) { v ->
                        viewModel.updateSitePermission(perm.copy(cookies = v))
                        RustBridge.sitePermissionSet(perm.origin, "cookies", v)
                    }
                }
            }
        }
        Spacer(Modifier.height(28.dp))
    }

    if (showClear) {
        ClearDataDialog(
            onDismiss = { showClear = false },
            onClear = { range, history, cookies, cache, downloads ->
                val plan = """{"range":"${range.name}","history":$history,""" +
                    """"cookies":$cookies,"cache":$cache,"downloads":$downloads}"""
                if (history) viewModel.clearHistory(range)
                viewModel.clearSiteData(
                    plan,
                    listOfNotNull(
                        if (history) "history" else null,
                        if (cookies) "cookies" else null,
                        if (cache) "cache" else null,
                        if (downloads) "download list" else null,
                    ).joinToString(", ").ifBlank { "nothing" } +
                        " (${range.label})",
                )
                showClear = false
            },
        )
    }
}

@Composable
private fun PermissionToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        androidx.compose.material3.Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ClearDataDialog(
    onDismiss: () -> Unit,
    onClear: (ClearRange, Boolean, Boolean, Boolean, Boolean) -> Unit,
) {
    var range by remember { mutableStateOf(ClearRange.LAST_24H) }
    var history by remember { mutableStateOf(true) }
    var cookies by remember { mutableStateOf(true) }
    var cache by remember { mutableStateOf(true) }
    var downloads by remember { mutableStateOf(false) }
    val anySelected = history || cookies || cache || downloads

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Clear browsing data") },
        text = {
            Column {
                Text("Time range", fontWeight = FontWeight.SemiBold)
                ClearRange.entries.forEach { option ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = range == option, onClick = { range = option })
                        Text(option.label)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("Data types", fontWeight = FontWeight.SemiBold)
                CheckRow("Browsing history", history) { history = it }
                CheckRow("Cookies and site data", cookies) { cookies = it }
                CheckRow("Cached images and files", cache) { cache = it }
                CheckRow("Download history (files stay)", downloads) { downloads = it }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Bookmarks and saved settings are never cleared here.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                )
            }
        },
        confirmButton = {
            Button(
                enabled = anySelected,
                onClick = { onClear(range, history, cookies, cache, downloads) },
            ) { Text("Clear data") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(label)
    }
}
