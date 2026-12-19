package com.beeroom.browser.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.beeroom.browser.core.ThemeMode
import com.beeroom.browser.core.ThemeSettings

/**
 * White + sky blue default design tokens (AMOLED/dark optional). Mirrors ui/themes/default.toml;
 * the theme editor writes values the Rust settings module validates.
 * [BeeRoomThemeMode] is kept for source compatibility; new code uses
 * [ThemeMode] / [ThemeSettings] from core.
 */
enum class BeeRoomThemeMode { AMOLED, DARK, LIGHT }

data class BeeRoomTokens(
    val background: Color,
    val surface: Color,
    val onBackground: Color,
    val accent: Color,
    val glassAlpha: Float,
    val glassBlurDp: Float = 18f,
    val cornerRadiusDp: Int = 20,
    val wallpaper: Brush? = null,
)

val LocalBeeRoomTokens = staticCompositionLocalOf {
    tokensFor(BeeRoomThemeMode.LIGHT)
}

/** Accent swatches offered by the theme editor. */
val AccentSwatches: List<Pair<String, Color>> = listOf(
    "Sky blue" to Color(0xFF2E9BE6),
    "Light sky" to Color(0xFF7EC8F7),
    "Bee amber" to Color(0xFFFFC107),
    "Pure white" to Color.White,
    "Ice blue" to Color(0xFF4FC3F7),
    "Mint" to Color(0xFF69F0AE),
    "Violet" to Color(0xFFB388FF),
    "Rose" to Color(0xFFFF8A80),
    "Orange" to Color(0xFFFFAB40),
    "Teal" to Color(0xFF64FFDA),
)

/** Gradient wallpaper presets (name -> brush). Applied on start page. */
fun wallpaperBrush(preset: String): Brush? = when (preset) {
    "Sky blue" -> Brush.verticalGradient(
        listOf(Color(0xFFFFFFFF), Color(0xFFE3F2FD), Color(0xFFBFE6FF)),
    )
    "Midnight gradient" -> Brush.verticalGradient(
        listOf(Color(0xFF000000), Color(0xFF10131F), Color(0xFF1A1207)),
    )
    "Amber dusk" -> Brush.verticalGradient(
        listOf(Color(0xFF1A0E00), Color(0xFF3A2200), Color(0xFF000000)),
    )
    "Ocean glass" -> Brush.verticalGradient(
        listOf(Color(0xFF00121A), Color(0xFF00303F), Color(0xFF000000)),
    )
    "Violet nebula" -> Brush.verticalGradient(
        listOf(Color(0xFF12001F), Color(0xFF2A0A4A), Color(0xFF000000)),
    )
    "Paper light" -> Brush.verticalGradient(
        listOf(Color(0xFFFFFFFF), Color(0xFFF1EDE4), Color(0xFFE8E2D4)),
    )
    else -> null // "None" / solid background
}

val WallpaperPresets = listOf(
    "Sky blue", "None", "Midnight gradient", "Amber dusk", "Ocean glass",
    "Violet nebula", "Paper light",
)

fun tokensFor(mode: BeeRoomThemeMode, accent: Color = Color(0xFF2E9BE6)): BeeRoomTokens =
    when (mode) {
        BeeRoomThemeMode.AMOLED -> BeeRoomTokens(
            background = Color.Black, surface = Color(0xFF0A0A0A),
            onBackground = Color.White, accent = accent, glassAlpha = 0.55f,
        )
        BeeRoomThemeMode.DARK -> BeeRoomTokens(
            background = Color(0xFF121212), surface = Color(0xFF1C1C1C),
            onBackground = Color(0xFFF5F5F5), accent = accent, glassAlpha = 0.60f,
        )
        BeeRoomThemeMode.LIGHT -> BeeRoomTokens(
            // White + sky blue (default theme)
            background = Color.White, surface = Color(0xFFF2F9FE),
            onBackground = Color(0xFF0B2A3F),
            accent = if (accent == Color.White) Color(0xFF2E9BE6) else accent,
            glassAlpha = 0.75f,
        )
    }

@Composable
fun tokensFor(settings: ThemeSettings): BeeRoomTokens {
    val dark = when (settings.mode) {
        ThemeMode.AMOLED, ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val baseMode = when {
        !dark -> BeeRoomThemeMode.LIGHT
        settings.amoled || settings.mode == ThemeMode.AMOLED -> BeeRoomThemeMode.AMOLED
        else -> BeeRoomThemeMode.DARK
    }
    val base = tokensFor(baseMode, Color(settings.accentArgb))
    return base.copy(
        // Transparency slider drives glass opacity inversely.
        glassAlpha = (1f - settings.glassTransparency).coerceIn(0.05f, 1f),
        glassBlurDp = settings.glassBlurDp,
        cornerRadiusDp = settings.cornerRadiusDp.toInt().coerceIn(0, 40),
        wallpaper = wallpaperBrush(settings.wallpaperPreset),
    )
}

@Composable
fun BeeRoomTheme(
    mode: BeeRoomThemeMode = BeeRoomThemeMode.LIGHT,
    accent: Color = Color(0xFF2E9BE6),
    content: @Composable () -> Unit,
) {
    BeeRoomTheme(tokens = tokensFor(mode, accent), light = mode == BeeRoomThemeMode.LIGHT, content = content)
}

@Composable
fun BeeRoomTheme(settings: ThemeSettings, content: @Composable () -> Unit) {
    val tokens = tokensFor(settings)
    BeeRoomTheme(tokens = tokens, light = tokens.background == Color.White, content = content)
}

@Composable
private fun BeeRoomTheme(
    tokens: BeeRoomTokens,
    light: Boolean,
    content: @Composable () -> Unit,
) {
    val scheme = if (light) {
        lightColorScheme(
            background = tokens.background, surface = tokens.surface,
            surfaceVariant = Color(0xFFE3F2FD),
            onBackground = tokens.onBackground, onSurface = tokens.onBackground,
            primary = tokens.accent, onPrimary = Color.White,
            primaryContainer = Color(0xFFBFE6FF),
            onPrimaryContainer = Color(0xFF0B2A3F),
            secondary = Color(0xFF7EC8F7),
        )
    } else {
        darkColorScheme(
            background = tokens.background, surface = tokens.surface,
            onBackground = tokens.onBackground, onSurface = tokens.onBackground,
            primary = tokens.accent,
        )
    }
    CompositionLocalProvider(LocalBeeRoomTokens provides tokens) {
        MaterialTheme(
            colorScheme = scheme,
            typography = Typography(),
            shapes = Shapes(
                small = RoundedCornerShape(12.dp),
                medium = RoundedCornerShape(tokens.cornerRadiusDp.dp),
                large = RoundedCornerShape(28.dp),
            ),
            content = content,
        )
    }
}
