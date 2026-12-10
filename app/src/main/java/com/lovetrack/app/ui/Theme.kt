package com.lovetrack.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape

/** Rose and blush palette. Warm, soft, and readable in both light and dark mode. */
private val LightColors = lightColorScheme(
    primary = Color(0xFFC2185B),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFD9E5),
    onPrimaryContainer = Color(0xFF3E0021),
    secondary = Color(0xFF8E4A63),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFE1EA),
    onSecondaryContainer = Color(0xFF3A0D22),
    tertiary = Color(0xFF9C4DCC),
    tertiaryContainer = Color(0xFFF1DBFF),
    background = Color(0xFFFFF6F8),
    onBackground = Color(0xFF2B1620),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF2B1620),
    surfaceVariant = Color(0xFFFBE7EE),
    onSurfaceVariant = Color(0xFF5E3F4C),
    outline = Color(0xFFD9A9BA),
    error = Color(0xFFBA1A1A),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB0CB),
    onPrimary = Color(0xFF5E1134),
    primaryContainer = Color(0xFF7A2A4B),
    onPrimaryContainer = Color(0xFFFFD9E5),
    secondary = Color(0xFFE5BCCB),
    onSecondary = Color(0xFF43293A),
    secondaryContainer = Color(0xFF5B3F50),
    onSecondaryContainer = Color(0xFFFFD9E5),
    tertiary = Color(0xFFE0B5FF),
    tertiaryContainer = Color(0xFF5A2D7A),
    background = Color(0xFF1C1116),
    onBackground = Color(0xFFF4DCE4),
    surface = Color(0xFF26181F),
    onSurface = Color(0xFFF4DCE4),
    surfaceVariant = Color(0xFF3E2A34),
    onSurfaceVariant = Color(0xFFD5BFC8),
    outline = Color(0xFF8E6E7B),
    error = Color(0xFFFFB4AB),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val LoveShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

private val LoveTypography = Typography(
    headlineSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 30.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp),
)

@Composable
fun LoveTrackTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        typography = LoveTypography,
        shapes = LoveShapes,
        content = content,
    )
}

/** Short display name for a nickname, or a fallback when none is set. */
fun displayName(nickname: String?, fallback: String): String =
    nickname?.takeIf { it.isNotBlank() } ?: fallback
