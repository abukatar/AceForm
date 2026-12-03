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

private val DarkColorScheme = darkColorScheme(
    primary = OpticVolt,
    onPrimary = Color(0xFF0A2417),
    primaryContainer = Color(0xFF174A31),
    onPrimaryContainer = Color(0xFFD8FF75),
    secondary = WarmClay,
    onSecondary = Color(0xFF3A1205),
    secondaryContainer = ClayContainerDark,
    onSecondaryContainer = ClayContainerLight,
    tertiary = Color(0xFF5CE1C6),
    onTertiary = Color(0xFF003731),
    background = NightCourtBg,
    onBackground = ChalkTextDark,
    surface = NightCourtSurface,
    onSurface = ChalkTextDark,
    surfaceVariant = NightCourtElevated,
    onSurfaceVariant = CourtSageMuted,
    outline = Color(0xFF3E594B),
    outlineVariant = Color(0xFF233A2E),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF3D0000)
)

private val LightColorScheme = lightColorScheme(
    primary = TournamentPine,
    onPrimary = PureCourtWhite,
    primaryContainer = OpticVoltMuted,
    onPrimaryContainer = DeepCourtPine,
    secondary = RolandClay,
    onSecondary = PureCourtWhite,
    secondaryContainer = ClayContainerLight,
    onSecondaryContainer = Color(0xFF3A1205),
    tertiary = Color(0xFF006A60),
    onTertiary = PureCourtWhite,
    background = ChalkWhite,
    onBackground = InkCourt,
    surface = PureCourtWhite,
    onSurface = InkCourt,
    surfaceVariant = CourtMist,
    onSurfaceVariant = InkCourtMuted,
    outline = Color(0xFF728277),
    outlineVariant = Color(0xFFD3DFD4),
    error = Color(0xFFBA1A1A),
    onError = PureCourtWhite
)

private val AceFormShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun AceFormTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AceFormTypography,
        shapes = AceFormShapes,
        content = content
    )
}
