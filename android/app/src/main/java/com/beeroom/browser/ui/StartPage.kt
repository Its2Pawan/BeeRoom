package com.beeroom.browser.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Start-page dashboard: live clock/date, omnibox search, shortcuts grid
 * (real bookmarks + most-visited history sites), bookmarks + recent rows,
 * and quick actions. No sample/demo content anywhere.
 */
@Composable
fun StartPage(state: AppState, viewModel: AppViewModel, modifier: Modifier = Modifier) {
    val tokens = LocalBeeRoomTokens.current
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = LocalDateTime.now()
            delay(1_000)
        }
    }
    var query by remember { mutableStateOf("") }

    Box(
        modifier.fillMaxSize().then(
            if (tokens.wallpaper != null) Modifier.background(tokens.wallpaper)
            else Modifier.background(MaterialTheme.colorScheme.background),
        ),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("🐝 BeeRoom", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                PillBadge(state.settings.engineMode.label.uppercase())
            }

            if (state.settings.showStartClock) {
                Spacer(Modifier.height(36.dp))
                Text(
                    now.format(DateTimeFormatter.ofPattern("HH:mm")),
                    fontSize = 64.sp, fontWeight = FontWeight.Light,
                )
                Text(
                    now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy")),
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                )
            }

            Spacer(Modifier.height(28.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("Search with ${state.settings.searchEngine.label} or type URL") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                shape = RoundedCornerShape(32.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = {
                    if (query.isNotBlank()) viewModel.openUrl(query)
                }),
                modifier = Modifier.fillMaxWidth(),
            )

            SectionHeader("Quick actions")
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AssistChip(onClick = { viewModel.newTab() },
                    label = { Text("New tab") },
                    leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null) })
                AssistChip(onClick = { viewModel.newTab(private = true) },
                    label = { Text("Private tab") },
                    leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) })
                AssistChip(onClick = { viewModel.navigate(Screen.DevTools) },
                    label = { Text("DevTools") },
                    leadingIcon = { Icon(Icons.Filled.Code, contentDescription = null) })
                AssistChip(onClick = { viewModel.navigate(Screen.Proxy) },
                    label = { Text("Proxy") },
                    leadingIcon = { Icon(Icons.Filled.Language, contentDescription = null) })
                AssistChip(onClick = { viewModel.navigate(Screen.Extensions) },
                    label = { Text("Userscripts") },
                    leadingIcon = { Icon(Icons.Filled.Extension, contentDescription = null) })
                AssistChip(onClick = { viewModel.navigate(Screen.Privacy) },
                    label = { Text("Privacy") },
                    leadingIcon = { Icon(Icons.Filled.Security, contentDescription = null) })
                AssistChip(onClick = { viewModel.navigate(Screen.ThemeEditor) },
                    label = { Text("Theme") },
                    leadingIcon = { Icon(Icons.Filled.Palette, contentDescription = null) })
                AssistChip(onClick = { viewModel.navigate(Screen.Downloads) },
                    label = { Text("Downloads") },
                    leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) })
            }

            if (state.settings.homepage.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                AssistChip(
                    onClick = { viewModel.openUrl(state.settings.homepage) },
                    label = { Text("Homepage · ${hostOf(state.settings.homepage)}") },
                    leadingIcon = { Icon(Icons.Filled.Language, contentDescription = null) },
                )
            }

            SectionHeader("Shortcuts", "Your bookmarks and most-visited sites")
            // Real shortcuts: bookmarks first, then top history sites
            // (by visit count, one per host, bookmark hosts excluded).
            val bookmarkHosts = state.bookmarks.map { hostOf(it.url) }.toSet()
            val shortcuts = (
                state.bookmarks.map { it.title to it.url } +
                    state.history
                        .filter { it.url.startsWith("http") && hostOf(it.url) !in bookmarkHosts }
                        .groupBy { hostOf(it.url) }
                        .values.map { entries ->
                            val best = entries.maxByOrNull { it.visitCount } ?: entries.first()
                            Triple(best.title, best.url, entries.sumOf { it.visitCount })
                        }
                        .sortedByDescending { it.third }
                        .map { it.first to it.second }
                ).distinctBy { hostOf(it.second) }.take(8)
            if (shortcuts.isEmpty()) {
                Text(
                    "No shortcuts yet — bookmark a page or visit a site and it will appear here.",
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                )
                Spacer(Modifier.height(8.dp))
            }
            // 4-column grid built from rows (inside a vertical scroll).
            shortcuts.chunked(4).forEach { rowItems ->
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    rowItems.forEach { (title, url) ->
                        Surface(
                            onClick = { viewModel.openUrl(url) },
                            shape = RoundedCornerShape(tokens.cornerRadiusDp.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = tokens.glassAlpha),
                            modifier = Modifier.weight(1f).height(88.dp)
                                .clip(RoundedCornerShape(tokens.cornerRadiusDp.dp)),
                        ) {
                            Column(
                                Modifier.padding(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                FaviconCircle(title.ifBlank { hostOf(url) }, sizeDp = 40)
                                Spacer(Modifier.height(8.dp))
                                Text(title.ifBlank { hostOf(url) }, fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }
                    repeat(4 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }

            SectionHeader("Bookmarks", "Tap to open · manage in Saved")
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                state.bookmarks.take(8).forEach { bookmark ->
                    GlassCard(onClick = { viewModel.openUrl(bookmark.url) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Bookmark, contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(bookmark.title, maxLines = 1, fontWeight = FontWeight.Medium)
                                Text(bookmark.folder, fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f))
                            }
                        }
                    }
                }
                if (state.bookmarks.isEmpty()) Text("No bookmarks yet")
            }

            SectionHeader("Recent", "From your history")
            if (state.history.isEmpty()) {
                Text("Nothing visited yet",
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f))
            } else {
                state.history.take(5).forEach { entry ->
                    ClickableRow(
                        title = entry.title,
                        subtitle = "${entry.url} · ${formatRelativeTime(entry.visitedAtEpochMs)}",
                        onClick = { viewModel.openUrl(entry.url) },
                        trailing = {
                            Icon(Icons.Filled.History, contentDescription = null,
                                tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f))
                        },
                    )
                }
            }

            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Tab, contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(
                    "${state.tabs.size} open tabs · ${state.tabs.count { it.isPrivate }} private",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
