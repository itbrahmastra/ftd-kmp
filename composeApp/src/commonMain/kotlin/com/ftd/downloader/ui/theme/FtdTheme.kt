package com.ftd.downloader.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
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

// Palette anchored to the FTD v2 Electric Blue -> Deep Violet -> Vivid Ruby icon
private val FtdLightColors = lightColorScheme(
    primary = Color(0xFF3A49DF),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE0E2FF),
    onPrimaryContainer = Color(0xFF0A146E),
    secondary = Color(0xFF7824BE),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF2DAFF),
    onSecondaryContainer = Color(0xFF2B0052),
    tertiary = Color(0xFFD6225B),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFD9E1),
    onTertiaryContainer = Color(0xFF3E0018),
    background = Color(0xFFF7F8FC),
    onBackground = Color(0xFF171820),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF171820),
    surfaceVariant = Color(0xFFECEEF6),
    onSurfaceVariant = Color(0xFF474957),
    surfaceContainerLow = Color(0xFFF2F3FA),
    surfaceContainer = Color(0xFFECEEF6),
    surfaceContainerHigh = Color(0xFFE5E7F0),
    outline = Color(0xFF787A8A),
    outlineVariant = Color(0xFFD2D5E2),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF)
)

private val FtdDarkColors = darkColorScheme(
    primary = Color(0xFFBDC2FF),
    onPrimary = Color(0xFF15208A),
    primaryContainer = Color(0xFF2835B8),
    onPrimaryContainer = Color(0xFFE0E2FF),
    secondary = Color(0xFFDFB8FF),
    onSecondary = Color(0xFF470082),
    secondaryContainer = Color(0xFF5F139E),
    onSecondaryContainer = Color(0xFFF2DAFF),
    tertiary = Color(0xFFFFB1C3),
    onTertiary = Color(0xFF650028),
    tertiaryContainer = Color(0xFF91003B),
    onTertiaryContainer = Color(0xFFFFD9E1),
    background = Color(0xFF0F1117),
    onBackground = Color(0xFFE5E6EE),
    surface = Color(0xFF151821),
    onSurface = Color(0xFFE5E6EE),
    surfaceVariant = Color(0xFF232734),
    onSurfaceVariant = Color(0xFFC2C5D6),
    surfaceContainerLow = Color(0xFF191C26),
    surfaceContainer = Color(0xFF1E222E),
    surfaceContainerHigh = Color(0xFF262B38),
    outline = Color(0xFF8C8FA1),
    outlineVariant = Color(0xFF333847),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005)
)

private val FtdTypography = Typography(
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    )
)

private val FtdShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp)
)

@Composable
expect fun platformDynamicColorScheme(darkTheme: Boolean): ColorScheme?

@Composable
fun FtdTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    useDynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val dynamicScheme = if (useDynamicColor) platformDynamicColorScheme(darkTheme) else null
    val colorScheme = dynamicScheme ?: if (darkTheme) FtdDarkColors else FtdLightColors

    MaterialTheme(
        colorScheme = colorScheme,
        typography = FtdTypography,
        shapes = FtdShapes,
        content = content
    )
}
