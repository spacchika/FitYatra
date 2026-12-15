package com.fityatra.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Brand: teal for action, violet for the coach, warm neutrals so cards stay calm.
private val Teal = Color(0xFF00A88E)
private val TealLight = Color(0xFF4FE0C4)
private val Violet = Color(0xFF6B4EFF)
private val VioletLight = Color(0xFFB6A6FF)

private val LightColors = lightColorScheme(
    primary = Teal,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCBF5EB),
    onPrimaryContainer = Color(0xFF00382E),
    secondary = Color(0xFF3D5A80),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE3ECF7),
    onSecondaryContainer = Color(0xFF16273D),
    tertiary = Violet,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE8E2FF),
    onTertiaryContainer = Color(0xFF22126B),
    background = Color(0xFFF6F7FB),
    onBackground = Color(0xFF151A24),
    surface = Color(0xFFF6F7FB),
    onSurface = Color(0xFF151A24),
    surfaceVariant = Color(0xFFE7EAF2),
    onSurfaceVariant = Color(0xFF5A6275),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFF0F2F8),
    surfaceContainerHigh = Color(0xFFEAEDF5),
    surfaceContainerHighest = Color(0xFFE3E7F0),
    outlineVariant = Color(0xFFDDE1EA)
)

private val DarkColors = darkColorScheme(
    primary = TealLight,
    onPrimary = Color(0xFF00382E),
    primaryContainer = Color(0xFF0B4F43),
    onPrimaryContainer = Color(0xFFCBF5EB),
    secondary = Color(0xFFA9C2E6),
    secondaryContainer = Color(0xFF26364F),
    onSecondaryContainer = Color(0xFFE3ECF7),
    tertiary = VioletLight,
    tertiaryContainer = Color(0xFF3A2A99),
    onTertiaryContainer = Color(0xFFE8E2FF),
    background = Color(0xFF0B0F1A),
    onBackground = Color(0xFFE6EAF3),
    surface = Color(0xFF0B0F1A),
    onSurface = Color(0xFFE6EAF3),
    surfaceVariant = Color(0xFF232A3A),
    onSurfaceVariant = Color(0xFFA5AEC2),
    surfaceContainerLowest = Color(0xFF080B13),
    surfaceContainerLow = Color(0xFF131927),
    surfaceContainer = Color(0xFF171E2D),
    surfaceContainerHigh = Color(0xFF1E2636),
    surfaceContainerHighest = Color(0xFF252E40),
    outlineVariant = Color(0xFF2C3446)
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

private val AppTypography = Typography().let { t ->
    t.copy(
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.SemiBold)
    )
}

@Composable
fun FitYatraTheme(
    darkTheme: Boolean = androidx.compose.foundation.isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = AppTypography,
        shapes = AppShapes,
        content = content
    )
}
