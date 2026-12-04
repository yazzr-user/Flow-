package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.sonicflow.data.preferences.AccentTheme
import com.example.sonicflow.data.preferences.ButtonCornerStyle
import com.example.sonicflow.data.preferences.ThemeMode

@Composable
fun SonicFlowTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    accentTheme: AccentTheme = AccentTheme.SONIC_CYAN,
    fontScale: Float = 1.0f,
    buttonCornerStyle: ButtonCornerStyle = ButtonCornerStyle.ROUNDED,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val (primaryDark, primaryLight, secondary) = when (accentTheme) {
        AccentTheme.SONIC_CYAN -> Triple(SonicCyan, SonicCyanDark, EmeraldPulse)
        AccentTheme.EMERALD_PULSE -> Triple(EmeraldPulse, EmeraldDark, SonicCyan)
        AccentTheme.AMBER_VOLT -> Triple(AmberVolt, AmberDark, SonicCyan)
        AccentTheme.CRIMSON_OPS -> Triple(CrimsonOps, CrimsonDark, AmberVolt)
    }

    val colorScheme = if (isDark) {
        darkColorScheme(
            primary = primaryDark,
            onPrimary = Color(0xFF041018),
            primaryContainer = primaryDark.copy(alpha = 0.16f),
            onPrimaryContainer = primaryDark,
            secondary = secondary,
            onSecondary = Color(0xFF041018),
            secondaryContainer = secondary.copy(alpha = 0.15f),
            onSecondaryContainer = secondary,
            tertiary = AmberVolt,
            background = ObsidianBg,
            onBackground = Color(0xFFF1F5F9),
            surface = ObsidianSurface,
            onSurface = Color(0xFFF1F5F9),
            surfaceVariant = ObsidianSurfaceVariant,
            onSurfaceVariant = Color(0xFF9FB0C9),
            outline = ObsidianOutline,
            error = EmergencyRed,
            onError = Color.White
        )
    } else {
        lightColorScheme(
            primary = primaryLight,
            onPrimary = Color.White,
            primaryContainer = primaryLight.copy(alpha = 0.12f),
            onPrimaryContainer = primaryLight,
            secondary = EmeraldDark,
            onSecondary = Color.White,
            secondaryContainer = EmeraldDark.copy(alpha = 0.12f),
            onSecondaryContainer = EmeraldDark,
            tertiary = AmberDark,
            background = DaylightBg,
            onBackground = Color(0xFF0F172A),
            surface = DaylightSurface,
            onSurface = Color(0xFF0F172A),
            surfaceVariant = DaylightSurfaceVariant,
            onSurfaceVariant = Color(0xFF475569),
            outline = DaylightOutline,
            error = CrimsonDark,
            onError = Color.White
        )
    }

    val radius = buttonCornerStyle.radiusDp.dp
    val shapes = Shapes(
        small = RoundedCornerShape((radius / 2).coerceAtLeast(4.dp)),
        medium = RoundedCornerShape(radius),
        large = RoundedCornerShape((radius + 4.dp).coerceAtMost(28.dp))
    )

    MaterialTheme(
        colorScheme = colorScheme,
        typography = buildSonicTypography(fontScale),
        shapes = shapes,
        content = content
    )
}
