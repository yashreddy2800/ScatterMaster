package com.scattermaster.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

data class ScatterPalette(
    val canvas: Color,
    val sheet: Color,
    val inset: Color,
    val hairline: Color,
    val ink: Color,
    val graphite: Color,
    val indigo: Color,
    val ritualTeal: Color,
    val ritualTint: Color,
    val rewardBrass: Color,
    val rewardTint: Color,
    val crimsonNote: Color,
)

private val LightScatterPalette = ScatterPalette(
    canvas = Color(0xFFF3F4F0),
    sheet = Color(0xFFFFFFFF),
    inset = Color(0xFFEAECE5),
    hairline = Color(0xFFD7DCD1),
    ink = Color(0xFF181C1A),
    graphite = Color(0xFF58605A),
    indigo = Color(0xFF2B4C7E),
    ritualTeal = Color(0xFF236B5E),
    ritualTint = Color(0xFFE4EFEA),
    rewardBrass = Color(0xFF9A7426),
    rewardTint = Color(0xFFF5EEDB),
    crimsonNote = Color(0xFF9E3A36),
)

private val DarkScatterPalette = ScatterPalette(
    canvas = Color(0xFF111413),
    sheet = Color(0xFF1A1F1D),
    inset = Color(0xFF222825),
    hairline = Color(0xFF2E3531),
    ink = Color(0xFFE6E8E3),
    graphite = Color(0xFF9CA39D),
    indigo = Color(0xFF7CA2DE),
    ritualTeal = Color(0xFF5BB5A2),
    ritualTint = Color(0xFF1A2D28),
    rewardBrass = Color(0xFFD1AE5E),
    rewardTint = Color(0xFF2C2518),
    crimsonNote = Color(0xFFE07A76),
)

val LocalScatterPalette = staticCompositionLocalOf { LightScatterPalette }

object ScatterColors {
    val palette: ScatterPalette
        @Composable get() = LocalScatterPalette.current
}

private val ScatterTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Normal,
        fontSize = 27.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.3).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Medium,
        fontSize = 21.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontFeatureSettings = "tnum",
    ),
)

@Composable
fun ScatterMasterTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) DarkScatterPalette else LightScatterPalette
    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = palette.indigo,
            secondary = palette.ritualTeal,
            tertiary = palette.rewardBrass,
            background = palette.canvas,
            surface = palette.sheet,
            surfaceVariant = palette.inset,
            onPrimary = Color(0xFF0E1520),
            onBackground = palette.ink,
            onSurface = palette.ink,
            onSurfaceVariant = palette.graphite,
            outline = palette.hairline,
        )
    } else {
        lightColorScheme(
            primary = palette.indigo,
            secondary = palette.ritualTeal,
            tertiary = palette.rewardBrass,
            background = palette.canvas,
            surface = palette.sheet,
            surfaceVariant = palette.inset,
            onPrimary = Color.White,
            onBackground = palette.ink,
            onSurface = palette.ink,
            onSurfaceVariant = palette.graphite,
            outline = palette.hairline,
        )
    }

    CompositionLocalProvider(LocalScatterPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ScatterTypography,
            content = content,
        )
    }
}
