package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

data class NexoraExtendedColors(
    val syncGood: Color,
    val syncGoodContainer: Color,
    val syncWarn: Color,
    val syncWarnContainer: Color,
    val syncError: Color,
    val syncErrorContainer: Color,
    val accentTeal: Color,
    val accentTealContainer: Color,
    val brandGradientStart: Color,
    val brandGradientEnd: Color,
    val isDark: Boolean,
)

val LocalNexoraColors = staticCompositionLocalOf {
    DarkExtendedColors
}

private val DarkExtendedColors = NexoraExtendedColors(
    syncGood = SyncEmerald400,
    syncGoodContainer = Color(0xFF064E3B),
    syncWarn = SyncAmber400,
    syncWarnContainer = Color(0xFF451A03),
    syncError = SyncCoral400,
    syncErrorContainer = Color(0xFF450A0A),
    accentTeal = SyncTeal400,
    accentTealContainer = Color(0xFF134E4A),
    brandGradientStart = NexoraPurple600,
    brandGradientEnd = Color(0xFF4F46E5),
    isDark = true,
)

private val LightExtendedColors = NexoraExtendedColors(
    syncGood = SyncEmerald600,
    syncGoodContainer = Color(0xFFD1FAE5),
    syncWarn = SyncAmber600,
    syncWarnContainer = Color(0xFFFEF3C7),
    syncError = SyncCoral600,
    syncErrorContainer = Color(0xFFFEE2E2),
    accentTeal = SyncTeal500,
    accentTealContainer = Color(0xFFCCFBF1),
    brandGradientStart = NexoraPurple700,
    brandGradientEnd = Color(0xFF4338CA),
    isDark = false,
)

private val NexoraDarkColorScheme = darkColorScheme(
    primary = NexoraPurple400,
    onPrimary = Color(0xFF1E0B4B),
    primaryContainer = Color(0xFF3B1F7A),
    onPrimaryContainer = NexoraLavender100,
    secondary = SyncTeal400,
    onSecondary = Color(0xFF042F2E),
    secondaryContainer = Color(0xFF134E4A),
    onSecondaryContainer = Color(0xFFCCFBF1),
    tertiary = Color(0xFFC084FC),
    onTertiary = Color(0xFF2E1065),
    tertiaryContainer = Color(0xFF4C1D95),
    onTertiaryContainer = Color(0xFFF3E8FF),
    background = ObsidianBg,
    onBackground = ObsidianOnSurface,
    surface = ObsidianSurface,
    onSurface = ObsidianOnSurface,
    surfaceVariant = ObsidianSurfaceContainer,
    onSurfaceVariant = ObsidianOnSurfaceVariant,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurfaceContainerLow,
    surfaceContainer = ObsidianSurfaceContainer,
    surfaceContainerHigh = ObsidianSurfaceContainerHigh,
    surfaceContainerHighest = ObsidianSurfaceContainerHighest,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineVariant,
    error = SyncCoral400,
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEE2E2),
)

private val NexoraLightColorScheme = lightColorScheme(
    primary = NexoraPurple700,
    onPrimary = Color.White,
    primaryContainer = NexoraLavender100,
    onPrimaryContainer = NexoraPurple900,
    secondary = SyncTeal500,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCCFBF1),
    onSecondaryContainer = Color(0xFF134E4A),
    tertiary = Color(0xFF9333EA),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF3E8FF),
    onTertiaryContainer = Color(0xFF3B0764),
    background = StudioLightBg,
    onBackground = StudioLightOnSurface,
    surface = StudioLightSurface,
    onSurface = StudioLightOnSurface,
    surfaceVariant = StudioLightSurfaceContainer,
    onSurfaceVariant = StudioLightOnSurfaceVariant,
    surfaceContainerLowest = StudioLightSurface,
    surfaceContainerLow = StudioLightSurfaceLow,
    surfaceContainer = StudioLightSurfaceContainer,
    surfaceContainerHigh = StudioLightSurfaceHigh,
    surfaceContainerHighest = StudioLightSurfaceHighest,
    outline = StudioLightOutline,
    outlineVariant = StudioLightOutlineVariant,
    error = SyncCoral600,
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
)

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    DARK("Dark Studio"),
    LIGHT("Light Studio"),
}

@Composable
fun NexoraAudioSyncTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit,
) {
    val useDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val colorScheme = if (useDark) NexoraDarkColorScheme else NexoraLightColorScheme
    val extendedColors = if (useDark) DarkExtendedColors else LightExtendedColors

    CompositionLocalProvider(LocalNexoraColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = NexoraTypography,
            shapes = NexoraShapes,
            content = content,
        )
    }
}
