package com.beeroom.browser.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.beeroom.browser.core.TabUi

/**
 * Visual tab manager: 2-column card grid (real favicon-letter/title/host
 * preview from tab data), group filter chips, private/pinned/active
 * badges, close + new (normal/private), and recently-closed reopen.
 */
@Composable
fun TabsScreen(state: AppState, viewModel: AppViewModel) {
    var groupFilter by remember { mutableStateOf<String?>(null) }
    val groups = state.tabs.mapNotNull { it.group }.distinct()
    val visible = state.tabs.filter { groupFilter == null || it.group == groupFilter }

    Scaffold(
        floatingActionButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ExtendedFloatingActionButton(
                    onClick = { viewModel.newTab(private = true) },
                    icon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                    text = { Text("Private") },
                )
                ExtendedFloatingActionButton(
                    onClick = { viewModel.newTab() },
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text("New tab") },
                )
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${state.tabs.size} tabs · ${state.tabs.count { it.isPrivate }} private",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = groupFilter == null,
                    onClick = { groupFilter = null },
                    label = { Text("All") },
                )
                groups.forEach { group ->
                    FilterChip(
                        selected = groupFilter == group,
                        onClick = { groupFilter = if (groupFilter == group) null else group },
                        label = { Text(group) },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            if (visible.isEmpty() && state.recentlyClosed.isEmpty()) {
                EmptyState("No tabs here", "Open a new tab to get started.")
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    // Group headers when showing all tabs.
                    val grouped: List<Pair<String?, List<TabUi>>> =
                        if (groupFilter == null) {
                            visible.groupBy { it.group }.entries
                                .sortedBy { it.key ?: "￿" }
                                .map { it.key to it.value }
                        } else listOf(groupFilter to visible)

                    grouped.forEach { (group, tabs) ->
                        if (group != null) {
                            item(span = { GridItemSpan(2) }, key = "header-$group") {
                                Text(
                                    group.uppercase(),
                                    fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                        }
                        items(tabs, key = { it.id }) { tab ->
                            TabCard(
                                tab = tab,
                                active = tab.id == state.activeTabId,
                                compact = state.settings.compactTabs,
                                onSelect = { viewModel.selectTab(tab.id) },
                                onClose = { viewModel.closeTab(tab.id) },
                                onTogglePin = { viewModel.setTabPinned(tab.id, !tab.isPinned) },
                            )
                        }
                    }
                    if (state.recentlyClosed.isNotEmpty()) {
                        item(span = { GridItemSpan(2) }, key = "recently-closed-header") {
                            Text(
                                "RECENTLY CLOSED",
                                fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 10.dp),
                            )
                        }
                        items(state.recentlyClosed, key = { "closed-${it.id}" }) { closed ->
                            GlassCard(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { viewModel.reopenClosedTab(closed) },
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    FaviconCircle(closed.title.ifBlank { hostOf(closed.url) }, sizeDp = 32)
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(closed.title.ifBlank { closed.url },
                                            maxLines = 1, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                                        Text(closed.url, maxLines = 1, fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f))
                                    }
                                }
                                TextButton(onClick = { viewModel.reopenClosedTab(closed) }) {
                                    Icon(Icons.Filled.Restore, contentDescription = null)
                                    Text(" Reopen")
                                }
                            }
                        }
                    }
                    item(span = { GridItemSpan(2) }) { Spacer(Modifier.height(84.dp)) }
                }
            }
        }
    }
}

@Composable
private fun TabCard(
    tab: TabUi, active: Boolean, compact: Boolean,
    onSelect: () -> Unit, onClose: () -> Unit, onTogglePin: () -> Unit,
) {
    val tokens = LocalBeeRoomTokens.current
    val borderColor = if (active) tokens.accent
    else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.12f)
    Card(
        onClick = onSelect,
        shape = RoundedCornerShape(tokens.cornerRadiusDp.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = tokens.glassAlpha),
        ),
        modifier = Modifier.fillMaxWidth().height(if (compact) 158.dp else 196.dp)
            .border(if (active) 2.dp else 1.dp, borderColor, RoundedCornerShape(tokens.cornerRadiusDp.dp)),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FaviconCircle(tab.title, sizeDp = 30)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onTogglePin) {
                    Icon(
                        Icons.Filled.PushPin,
                        contentDescription = if (tab.isPinned) "Unpin tab" else "Pin tab",
                        tint = if (tab.isPinned) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.35f),
                    )
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Filled.Close, contentDescription = "Close tab")
                }
            }
            // Real-data preview: favicon letter + host of the actual tab.
            Box(
                Modifier.fillMaxWidth().height(if (compact) 40.dp else 64.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.background.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        tab.title.trim().take(1).uppercase()
                            .ifBlank { hostOf(tab.url).take(1).uppercase() }.ifBlank { "?" },
                        fontSize = 22.sp, fontWeight = FontWeight.Bold,
                        color = tokens.accent,
                    )
                    Text(
                        hostOf(tab.url).ifBlank { tab.url },
                        fontSize = 10.sp, maxLines = 1,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                tab.title.ifBlank { tab.url },
                maxLines = 2, fontWeight = FontWeight.Medium, fontSize = 14.sp,
            )
            Text(
                tab.url, maxLines = 1, fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f),
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (tab.isPrivate) PillBadge("PRIVATE")
                if (active) PillBadge("ACTIVE")
                tab.group?.let { PillBadge(it.uppercase()) }
            }
        }
    }
}
