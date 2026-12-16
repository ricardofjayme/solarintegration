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

private val DarkColorScheme =
  darkColorScheme(
    primary = SolarAmber,
    onPrimary = Color(0xFF1F1600),
    primaryContainer = SolarAmberContainer,
    onPrimaryContainer = Color(0xFFFFE08A),
    secondary = HyxiCyan,
    onSecondary = Color(0xFF001F29),
    secondaryContainer = HyxiCyanContainer,
    onSecondaryContainer = Color(0xFFB3EEFF),
    tertiary = SolarEmerald,
    onTertiary = Color(0xFF002117),
    tertiaryContainer = SolarEmeraldContainer,
    onTertiaryContainer = Color(0xFFA7F3D0),
    background = MidnightBg,
    onBackground = MidnightTextPrimary,
    surface = MidnightSurface,
    onSurface = MidnightTextPrimary,
    surfaceVariant = MidnightSurfaceHigh,
    onSurfaceVariant = MidnightTextSecondary,
    surfaceContainerLowest = MidnightBg,
    surfaceContainerLow = MidnightSurface,
    surfaceContainer = MidnightSurfaceHigh,
    surfaceContainerHigh = MidnightSurfaceHighest,
    outline = MidnightOutline,
    error = SolarCoralError,
    onError = Color.White,
    errorContainer = SolarCoralErrorContainer,
    onErrorContainer = Color(0xFFFFCCD5),
  )

private val LightColorScheme =
  lightColorScheme(
    primary = SolarAmberDark,
    onPrimary = Color.White,
    primaryContainer = SolarAmberContainerLight,
    onPrimaryContainer = Color(0xFF451A03),
    secondary = HyxiCyanDark,
    onSecondary = Color.White,
    secondaryContainer = HyxiCyanContainerLight,
    onSecondaryContainer = Color(0xFF083344),
    tertiary = SolarEmerald,
    onTertiary = Color.White,
    tertiaryContainer = SolarEmeraldContainerLight,
    onTertiaryContainer = Color(0xFF064E3B),
    background = DaylightBg,
    onBackground = DaylightTextPrimary,
    surface = DaylightSurface,
    onSurface = DaylightTextPrimary,
    surfaceVariant = DaylightSurfaceHigh,
    onSurfaceVariant = DaylightTextSecondary,
    surfaceContainerLowest = DaylightSurface,
    surfaceContainerLow = DaylightBg,
    surfaceContainer = DaylightSurfaceHigh,
    surfaceContainerHigh = DaylightSurfaceHighest,
    outline = DaylightOutline,
    error = SolarCoralError,
    onError = Color.White,
    errorContainer = SolarCoralErrorContainerLight,
    onErrorContainer = Color(0xFF881337),
  )

val SolarShapes =
  Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
  )

@Composable
fun SolarSyncTheme(
  darkTheme: Boolean = isSystemInDarkTheme(),
  content: @Composable () -> Unit,
) {
  val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

  MaterialTheme(
    colorScheme = colorScheme,
    typography = Typography,
    shapes = SolarShapes,
    content = content,
  )
}
