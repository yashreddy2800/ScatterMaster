package com.scattermaster.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scattermaster.app.data.model.DesignPreset
import com.scattermaster.app.data.model.ThemePreference

object MdSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 16.dp
    val lg = 24.dp
    val xl = 32.dp
}

data class ScatterDesignTokens(
    val preset: DesignPreset = DesignPreset.MATERIAL_YOU,
    val listGap: Dp = 12.dp,
    val cardPadding: Dp = 16.dp,
    val cardRadius: Dp = 20.dp,
    val screenHorizontal: Dp = 16.dp,
    val isCompact: Boolean = false,
)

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

private val DefaultPalette = ScatterPalette(
    canvas = Color(0xFFF6F8F5),
    sheet = Color(0xFFFFFFFF),
    inset = Color(0xFFEBEFEA),
    hairline = Color(0xFFD5DBD2),
    ink = Color(0xFF171C19),
    graphite = Color(0xFF56605A),
    indigo = Color(0xFF28558A),
    ritualTeal = Color(0xFF1F6E5F),
    ritualTint = Color(0xFFDFEFEA),
    rewardBrass = Color(0xFF986F1B),
    rewardTint = Color(0xFFF5ECD4),
    crimsonNote = Color(0xFFBA3833),
)

val LocalScatterPalette = staticCompositionLocalOf { DefaultPalette }
val LocalScatterDesignTokens = staticCompositionLocalOf { ScatterDesignTokens() }

object ScatterColors {
    val palette: ScatterPalette
        @Composable get() = LocalScatterPalette.current
    val tokens: ScatterDesignTokens
        @Composable get() = LocalScatterDesignTokens.current
}

private fun editorialLightScheme() = lightColorScheme(
    primary = Color(0xFF254B7C),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD7E2F7),
    onPrimaryContainer = Color(0xFF0E2342),
    secondary = Color(0xFF1F6B5D),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD7EEE8),
    onSecondaryContainer = Color(0xFF0B322B),
    tertiary = Color(0xFF946B1E),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF6E9CC),
    onTertiaryContainer = Color(0xFF332100),
    background = Color(0xFFF7F5EF),
    onBackground = Color(0xFF1A1B18),
    surface = Color(0xFFF7F5EF),
    onSurface = Color(0xFF1A1B18),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFDFCF9),
    surfaceContainer = Color(0xFFF0EDE3),
    surfaceContainerHigh = Color(0xFFE8E4D8),
    surfaceContainerHighest = Color(0xFFDFDACD),
    onSurfaceVariant = Color(0xFF5A5B53),
    outline = Color(0xFF8C8D82),
    outlineVariant = Color(0xFFD8D4C7),
    error = Color(0xFFB33834),
)

private fun editorialDarkScheme() = darkColorScheme(
    primary = Color(0xFF9CC0FA),
    onPrimary = Color(0xFF0B2344),
    primaryContainer = Color(0xFF1B3A66),
    onPrimaryContainer = Color(0xFFDCE7FA),
    secondary = Color(0xFF7AD2BF),
    onSecondary = Color(0xFF082D26),
    secondaryContainer = Color(0xFF16473D),
    onSecondaryContainer = Color(0xFFD0F3EA),
    tertiary = Color(0xFFE5C16C),
    onTertiary = Color(0xFF342300),
    tertiaryContainer = Color(0xFF4F380B),
    onTertiaryContainer = Color(0xFFFBE9BC),
    background = Color(0xFF121310),
    onBackground = Color(0xFFEAE7DF),
    surface = Color(0xFF121310),
    onSurface = Color(0xFFEAE7DF),
    surfaceContainerLowest = Color(0xFF0D0E0B),
    surfaceContainerLow = Color(0xFF191A16),
    surfaceContainer = Color(0xFF1F211C),
    surfaceContainerHigh = Color(0xFF2A2C26),
    surfaceContainerHighest = Color(0xFF353730),
    onSurfaceVariant = Color(0xFFA7A69D),
    outline = Color(0xFF707067),
    outlineVariant = Color(0xFF33352E),
    error = Color(0xFFF28B82),
)

private fun botanicalLightScheme() = lightColorScheme(
    primary = Color(0xFF006A60),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF9EF2E5),
    onPrimaryContainer = Color(0xFF00201C),
    secondary = Color(0xFF3D6657),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFC8EDE0),
    onSecondaryContainer = Color(0xFF0B261C),
    tertiary = Color(0xFF7D5800),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDEA6),
    onTertiaryContainer = Color(0xFF281900),
    background = Color(0xFFF3F8F5),
    onBackground = Color(0xFF161D1A),
    surface = Color(0xFFF3F8F5),
    onSurface = Color(0xFF161D1A),
    surfaceContainerLow = Color(0xFFFAFDFB),
    surfaceContainer = Color(0xFFE8F1EC),
    surfaceContainerHigh = Color(0xFFDFE9E3),
    surfaceContainerHighest = Color(0xFFD5E1DA),
    onSurfaceVariant = Color(0xFF475750),
    outlineVariant = Color(0xFFC2D0C8),
)

private fun botanicalDarkScheme() = darkColorScheme(
    primary = Color(0xFF6FE0D0),
    onPrimary = Color(0xFF003731),
    primaryContainer = Color(0xFF005048),
    onPrimaryContainer = Color(0xFF9EF2E5),
    secondary = Color(0xFF9ACBB8),
    onSecondary = Color(0xFF11372A),
    secondaryContainer = Color(0xFF244D3E),
    onSecondaryContainer = Color(0xFFC8EDE0),
    tertiary = Color(0xFFF5C469),
    onTertiary = Color(0xFF422C00),
    tertiaryContainer = Color(0xFF5E4100),
    onTertiaryContainer = Color(0xFFFFDEA6),
    background = Color(0xFF0F1613),
    onBackground = Color(0xFFE0EAE4),
    surface = Color(0xFF0F1613),
    onSurface = Color(0xFFE0EAE4),
    surfaceContainerLow = Color(0xFF161F1B),
    surfaceContainer = Color(0xFF1D2823),
    surfaceContainerHigh = Color(0xFF26332D),
    surfaceContainerHighest = Color(0xFF303F38),
    onSurfaceVariant = Color(0xFF9EB0A6),
    outlineVariant = Color(0xFF2F3E37),
)

private fun midnightLightScheme() = lightColorScheme(
    primary = Color(0xFF3949AB),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0E5FF),
    onPrimaryContainer = Color(0xFF0F195A),
    secondary = Color(0xFF00796B),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFC8F4EE),
    onSecondaryContainer = Color(0xFF002923),
    tertiary = Color(0xFFB26A00),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE5C2),
    onTertiaryContainer = Color(0xFF3A1E00),
    background = Color(0xFFF4F6FC),
    surface = Color(0xFFF4F6FC),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFE9EDF9),
    surfaceContainerHigh = Color(0xFFDEE4F5),
    surfaceContainerHighest = Color(0xFFD4DBEF),
    onBackground = Color(0xFF141824),
    onSurface = Color(0xFF141824),
    onSurfaceVariant = Color(0xFF4F566E),
    outlineVariant = Color(0xFFCCD2E6),
)

private fun midnightDarkScheme() = darkColorScheme(
    primary = Color(0xFFA7B8FF),
    onPrimary = Color(0xFF0E1D6B),
    primaryContainer = Color(0xFF24358A),
    onPrimaryContainer = Color(0xFFE0E5FF),
    secondary = Color(0xFF6ADCD0),
    onSecondary = Color(0xFF003832),
    secondaryContainer = Color(0xFF0C4F47),
    onSecondaryContainer = Color(0xFFC8F4EE),
    tertiary = Color(0xFFFFC166),
    onTertiary = Color(0xFF462700),
    tertiaryContainer = Color(0xFF663B00),
    onTertiaryContainer = Color(0xFFFFE5C2),
    background = Color(0xFF0D101B),
    surface = Color(0xFF0D101B),
    surfaceContainerLow = Color(0xFF151929),
    surfaceContainer = Color(0xFF1B2034),
    surfaceContainerHigh = Color(0xFF242B42),
    surfaceContainerHighest = Color(0xFF2E3652),
    onBackground = Color(0xFFE6EAF8),
    onSurface = Color(0xFFE6EAF8),
    onSurfaceVariant = Color(0xFF9EA7C4),
    outlineVariant = Color(0xFF2D354D),
)

private fun buildTypography(preset: DesignPreset): Typography {
    val displayFamily = if (preset == DesignPreset.EDITORIAL_IVORY) FontFamily.Serif else FontFamily.SansSerif
    return Typography(
        headlineLarge = TextStyle(
            fontFamily = displayFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = if (preset == DesignPreset.COMPACT_DENSE) 24.sp else 28.sp,
            lineHeight = 34.sp,
            letterSpacing = (-0.3).sp,
        ),
        headlineSmall = TextStyle(
            fontFamily = displayFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = if (preset == DesignPreset.COMPACT_DENSE) 19.sp else 22.sp,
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
            fontSize = if (preset == DesignPreset.COMPACT_DENSE) 14.sp else 15.sp,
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
}

private fun derivePalette(scheme: ColorScheme, dark: Boolean): ScatterPalette = ScatterPalette(
    canvas = scheme.surface,
    sheet = scheme.surfaceContainerLow,
    inset = scheme.surfaceContainer,
    hairline = scheme.outlineVariant,
    ink = scheme.onSurface,
    graphite = scheme.onSurfaceVariant,
    indigo = scheme.primary,
    ritualTeal = scheme.secondary,
    ritualTint = scheme.secondaryContainer,
    rewardBrass = scheme.tertiary,
    rewardTint = scheme.tertiaryContainer,
    crimsonNote = if (dark) Color(0xFFF28B82) else scheme.error,
)

@Composable
fun ScatterMasterTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    themePreference: ThemePreference = ThemePreference.SYSTEM,
    designPreset: DesignPreset = DesignPreset.MATERIAL_YOU,
    content: @Composable () -> Unit,
) {
    val isDark = when (themePreference) {
        ThemePreference.SYSTEM -> darkTheme
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
    }
    val context = LocalContext.current

    val colorScheme = when (designPreset) {
        DesignPreset.MATERIAL_YOU -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else {
                if (isDark) botanicalDarkScheme() else botanicalLightScheme()
            }
        }
        DesignPreset.EDITORIAL_IVORY -> if (isDark) editorialDarkScheme() else editorialLightScheme()
        DesignPreset.BOTANICAL_SAGE -> if (isDark) botanicalDarkScheme() else botanicalLightScheme()
        DesignPreset.MIDNIGHT_SLATE -> if (isDark) midnightDarkScheme() else midnightLightScheme()
        DesignPreset.COMPACT_DENSE -> if (isDark) midnightDarkScheme() else editorialLightScheme()
    }

    val tokens = when (designPreset) {
        DesignPreset.MATERIAL_YOU -> ScatterDesignTokens(designPreset, listGap = 12.dp, cardPadding = 16.dp, cardRadius = 20.dp, screenHorizontal = 16.dp)
        DesignPreset.EDITORIAL_IVORY -> ScatterDesignTokens(designPreset, listGap = 10.dp, cardPadding = 16.dp, cardRadius = 12.dp, screenHorizontal = 18.dp)
        DesignPreset.BOTANICAL_SAGE -> ScatterDesignTokens(designPreset, listGap = 14.dp, cardPadding = 18.dp, cardRadius = 24.dp, screenHorizontal = 16.dp)
        DesignPreset.MIDNIGHT_SLATE -> ScatterDesignTokens(designPreset, listGap = 12.dp, cardPadding = 16.dp, cardRadius = 18.dp, screenHorizontal = 16.dp)
        DesignPreset.COMPACT_DENSE -> ScatterDesignTokens(designPreset, listGap = 6.dp, cardPadding = 11.dp, cardRadius = 10.dp, screenHorizontal = 12.dp, isCompact = true)
    }

    val shapes = Shapes(
        small = RoundedCornerShape((tokens.cardRadius - 8.dp).coerceAtLeast(6.dp)),
        medium = RoundedCornerShape((tokens.cardRadius - 4.dp).coerceAtLeast(8.dp)),
        large = RoundedCornerShape(tokens.cardRadius),
        extraLarge = RoundedCornerShape((tokens.cardRadius + 6.dp).coerceAtMost(28.dp)),
    )

    val palette = derivePalette(colorScheme, isDark)

    CompositionLocalProvider(
        LocalScatterPalette provides palette,
        LocalScatterDesignTokens provides tokens,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = buildTypography(designPreset),
            shapes = shapes,
            content = content,
        )
    }
}
