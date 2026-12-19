package com.beeroom.browser.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.beeroom.browser.core.ThemeMode
import com.beeroom.browser.core.ThemeSettings
import com.beeroom.browser.core.ToolbarPlacement
import kotlin.math.roundToInt

/**
 * Theme editor with live preview. Every control writes straight into
 * [AppState.theme], and the preview card (plus the whole app chrome,
 * since MainActivity themes from the same state) updates immediately.
 * Every control writes through updateTheme and is persisted by the
 * ViewModel; there is no separate apply step.
 */
@Composable
fun ThemeEditorScreen(state: AppState, viewModel: AppViewModel) {
    val theme = state.theme
    fun update(transform: (ThemeSettings) -> ThemeSettings) = viewModel.updateTheme(transform)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        ThemePreviewCard(theme, state)

        SectionHeader("Mode")
        SettingSelector(
            title = "Appearance",
            options = ThemeMode.entries,
            selected = theme.mode,
            label = { it.name.lowercase().replaceFirstChar { c -> c.uppercase() } },
            onSelect = { v -> update { it.copy(mode = v, amoled = v == ThemeMode.AMOLED) } },
        )
        SettingToggle(
            "AMOLED pure black",
            "True black background for OLED screens",
            theme.amoled,
        ) { v -> update { it.copy(amoled = v, mode = if (v) ThemeMode.AMOLED else ThemeMode.DARK) } }

        SectionHeader("Accent color")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AccentSwatches.forEach { (name, color) ->
                val selected = Color(theme.accentArgb) == color
                Box(
                    Modifier.size(40.dp).clip(CircleShape)
                        .background(color)
                        .border(
                            width = if (selected) 3.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.onBackground
                            else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.25f),
                            shape = CircleShape,
                        )
                        .clickable {
                            update { it.copy(accentArgb = (color.value shr 32).toLong()) }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) {
                        Icon(Icons.Filled.Check, contentDescription = name,
                            tint = Color.Black)
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            AccentSwatches.firstOrNull { it.second == Color(theme.accentArgb) }?.first
                ?: "Custom accent",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
        )

        SectionHeader("Glass")
        SettingSlider("Blur radius", theme.glassBlurDp, 0f..40f,
            "${theme.glassBlurDp.roundToInt()} dp") { v ->
            update { it.copy(glassBlurDp = v) }
        }
        SettingSlider("Transparency", theme.glassTransparency, 0f..0.9f,
            "${(theme.glassTransparency * 100).roundToInt()}%") { v ->
            update { it.copy(glassTransparency = v) }
        }
        SettingSlider("Corner radius", theme.cornerRadiusDp, 0f..36f,
            "${theme.cornerRadiusDp.roundToInt()} dp") { v ->
            update { it.copy(cornerRadiusDp = v) }
        }

        SectionHeader("Wallpaper")
        SettingSelector(
            title = "Gradient preset",
            options = WallpaperPresets,
            selected = theme.wallpaperPreset,
            label = { it },
            onSelect = { v -> update { it.copy(wallpaperPreset = v) } },
        )
        // Preset swatch strip
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            WallpaperPresets.forEach { preset ->
                val brush = wallpaperBrush(preset)
                Box(
                    Modifier.size(width = 44.dp, height = 64.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .then(
                            if (brush != null) Modifier.background(brush)
                            else Modifier.background(MaterialTheme.colorScheme.surface),
                        )
                        .border(
                            width = if (theme.wallpaperPreset == preset) 2.dp else 1.dp,
                            color = if (theme.wallpaperPreset == preset)
                                MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.2f),
                            shape = RoundedCornerShape(12.dp),
                        )
                        .clickable { update { it.copy(wallpaperPreset = preset) } },
                )
            }
        }

        SectionHeader("Layout")
        SettingSelector(
            title = "Toolbar placement",
            options = ToolbarPlacement.entries,
            selected = theme.toolbarPlacement,
            label = { it.name.lowercase().replaceFirstChar { c -> c.uppercase() } },
            onSelect = { v -> update { it.copy(toolbarPlacement = v) } },
        )

        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { viewModel.setStatus("Theme is applied live and saved") },
                modifier = Modifier.weight(1f),
            ) { Text("Save theme") }
            OutlinedButton(
                onClick = {
                    viewModel.updateTheme { ThemeSettings() }
                    viewModel.setStatus("Theme reset to default")
                },
                modifier = Modifier.weight(1f),
            ) { Text("Reset to default") }
        }
        Spacer(Modifier.height(28.dp))
    }
}

/** Mini browser mock that reflects every theme value live. */
@Composable
private fun ThemePreviewCard(theme: ThemeSettings, state: AppState) {
    val tokens = tokensFor(theme)
    val brush = wallpaperBrush(theme.wallpaperPreset)
    Box(
        Modifier.fillMaxWidth().height(230.dp)
            .clip(RoundedCornerShape(tokens.cornerRadiusDp.dp))
            .then(
                if (brush != null) Modifier.background(brush)
                else Modifier.background(tokens.background),
            )
            .border(1.dp, tokens.onBackground.copy(alpha = 0.15f),
                RoundedCornerShape(tokens.cornerRadiusDp.dp))
            .padding(16.dp),
    ) {
        Column(Modifier.fillMaxSize()) {
            if (theme.toolbarPlacement == ToolbarPlacement.TOP) {
                PreviewToolbar(tokens, state.tabs.size)
                Spacer(Modifier.height(12.dp))
            }
            Text(
                java.time.LocalTime.now()
                    .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")),
                fontSize = 34.sp, fontWeight = FontWeight.Light,
                color = tokens.onBackground,
            )
            Text("Preview — ${theme.wallpaperPreset}",
                fontSize = 12.sp, color = tokens.onBackground.copy(alpha = 0.65f))
            Spacer(Modifier.height(14.dp))
            // Real shortcut initials (bookmarks/history), BeeRoom fallback.
            val initials = (state.bookmarks.map { it.title } +
                state.history.map { it.title })
                .mapNotNull { it.trim().take(1).uppercase().ifBlank { null } }
                .distinct().take(4).ifEmpty { listOf("B") }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                initials.forEach { letter ->
                    Box(
                        Modifier.size(52.dp)
                            .clip(RoundedCornerShape(tokens.cornerRadiusDp.dp))
                            .background(tokens.surface.copy(alpha = tokens.glassAlpha))
                            .border(1.dp, tokens.accent.copy(alpha = 0.4f),
                                RoundedCornerShape(tokens.cornerRadiusDp.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(letter, color = tokens.accent, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            if (theme.toolbarPlacement == ToolbarPlacement.BOTTOM) {
                PreviewToolbar(tokens, state.tabs.size)
            }
        }
    }
}

@Composable
private fun PreviewToolbar(tokens: BeeRoomTokens, tabCount: Int) {
    Row(
        Modifier.fillMaxWidth().height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(tokens.surface.copy(alpha = (tokens.glassAlpha + 0.2f).coerceAtMost(1f)))
            .border(1.dp, tokens.accent.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, contentDescription = null, tint = tokens.accent)
        Spacer(Modifier.size(8.dp))
        Text("Search or type URL", fontSize = 13.sp,
            color = tokens.onBackground.copy(alpha = 0.7f))
        Spacer(Modifier.weight(1f))
        Box(
            Modifier.size(22.dp).clip(CircleShape).background(tokens.accent),
            contentAlignment = Alignment.Center,
        ) {
            Text("$tabCount", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.Black)
        }
    }
}
