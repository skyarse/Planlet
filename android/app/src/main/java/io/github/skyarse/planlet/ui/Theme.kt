package io.github.skyarse.planlet.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.skyarse.planlet.data.ThemeMode

object PlanletColors {
    // Exact Planlet desktop palette (variables.css / libadwaita)
    val PrimaryBlue = Color(0xFF3584E4)
    val SelectedBlueLight = Color(0xFFDBEAFE)
    val SidebarLight = Color(0xFFF3F4F6)
    val SidebarDark = Color(0xFF1E2024)
    val DividerLight = Color(0xFFE5E7EB)
    val DividerDark = Color(0xFF2C2F36)

    val Priority1 = Color(0xFFE01B24)
    val Priority2 = Color(0xFFE66100)
    val Priority3 = Color(0xFF3584E4)
    val Priority4 = Color(0xFF94A3B8)

    val OverdueRed = Color(0xFFE01B24)
    val TodayGreen = Color(0xFF2EC27E)

    // Sidebar quick-filter accents matching desktop Planlet
    val InboxAccent = Color(0xFF3584E4)
    val TodayAccent = Color(0xFF26A269)
    val UpcomingAccent = Color(0xFF9141AC)
    val LabelsAccent = Color(0xFF986A44)
    val CompletedAccent = Color(0xFFE66100)
    val AllTasksAccent = Color(0xFF1C71D8)

    val ProjectPalette = listOf(
        "#3584E4", "#26A269", "#E66100", "#E01B24",
        "#9141AC", "#0891B2", "#C68600", "#DB2777"
    )
}

private val LightScheme = lightColorScheme(
    primary = PlanletColors.PrimaryBlue,
    onPrimary = Color.White,
    primaryContainer = PlanletColors.SelectedBlueLight,
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = Color(0xFF5E6673),
    secondaryContainer = Color(0xFFEEF2F6),
    onSecondaryContainer = Color(0xFF334155),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF1E1E1E),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1E1E1E),
    surfaceVariant = Color(0xFFF3F4F6),
    onSurfaceVariant = Color(0xFF64748B),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8F9FA),
    surfaceContainer = Color(0xFFF3F4F6),
    surfaceContainerHigh = Color(0xFFECEEF2),
    surfaceContainerHighest = Color(0xFFE5E7EB),
    outline = Color(0xFFCBD5E1),
    outlineVariant = PlanletColors.DividerLight
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF62A0EA),
    onPrimary = Color(0xFF0E1726),
    primaryContainer = Color(0xFF1F3552),
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = Color(0xFF9AA4B2),
    secondaryContainer = Color(0xFF2A2E37),
    onSecondaryContainer = Color(0xFFCBD5E1),
    background = Color(0xFF181A1F),
    onBackground = Color(0xFFEBECEF),
    surface = Color(0xFF181A1F),
    onSurface = Color(0xFFEBECEF),
    surfaceVariant = Color(0xFF22252C),
    onSurfaceVariant = Color(0xFF94A3B8),
    surfaceContainerLowest = Color(0xFF14161A),
    surfaceContainerLow = Color(0xFF1E2026),
    surfaceContainer = Color(0xFF22252C),
    surfaceContainerHigh = Color(0xFF2A2E37),
    surfaceContainerHighest = Color(0xFF323742),
    outline = Color(0xFF475569),
    outlineVariant = PlanletColors.DividerDark
)

private val DarkBlueScheme = darkColorScheme(
    primary = Color(0xFF62A0EA),
    onPrimary = Color(0xFF0A101B),
    primaryContainer = Color(0xFF2A303A),
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = Color(0xFF9AA4B2),
    secondaryContainer = Color(0xFF1E2026),
    onSecondaryContainer = Color(0xFFE6E9EF),
    background = Color(0xFF0C0D12),
    onBackground = Color(0xFFE6E9EF),
    surface = Color(0xFF0C0D12),
    onSurface = Color(0xFFE6E9EF),
    surfaceVariant = Color(0xFF14151A),
    onSurfaceVariant = Color(0xFF94A3B8),
    surfaceContainerLowest = Color(0xFF090A0E),
    surfaceContainerLow = Color(0xFF16171D),
    surfaceContainer = Color(0xFF14151A),
    surfaceContainerHigh = Color(0xFF1E2026),
    surfaceContainerHighest = Color(0xFF2A2D34),
    outline = Color(0xFF3E4452),
    outlineVariant = Color(0xFF2D2F35)
)

/**
 * Single consistent typography scale matching desktop Planlet proportions:
 * uniform SansSerif family, 0sp tracking, crisp compact 100% baseline.
 */
fun buildPlanletTypography(scale: Float): Typography {
    val s = scale.coerceIn(0.8f, 1.4f)
    val family = FontFamily.SansSerif
    return Typography(
        titleLarge = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.SemiBold,
            fontSize = (16f * s).sp,
            lineHeight = (21f * s).sp,
            letterSpacing = 0.sp
        ),
        titleMedium = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.SemiBold,
            fontSize = (14.5f * s).sp,
            lineHeight = (19.5f * s).sp,
            letterSpacing = 0.sp
        ),
        titleSmall = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.SemiBold,
            fontSize = (12.5f * s).sp,
            lineHeight = (16.5f * s).sp,
            letterSpacing = 0.sp
        ),
        bodyLarge = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Normal,
            fontSize = (13f * s).sp,
            lineHeight = (17.5f * s).sp,
            letterSpacing = 0.sp
        ),
        bodyMedium = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Normal,
            fontSize = (12.5f * s).sp,
            lineHeight = (16.5f * s).sp,
            letterSpacing = 0.sp
        ),
        bodySmall = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Normal,
            fontSize = (11f * s).sp,
            lineHeight = (15f * s).sp,
            letterSpacing = 0.sp
        ),
        labelLarge = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Medium,
            fontSize = (12f * s).sp,
            lineHeight = (16f * s).sp,
            letterSpacing = 0.sp
        ),
        labelMedium = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Medium,
            fontSize = (11f * s).sp,
            lineHeight = (14.5f * s).sp,
            letterSpacing = 0.sp
        ),
        labelSmall = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Medium,
            fontSize = (10f * s).sp,
            lineHeight = (13.5f * s).sp,
            letterSpacing = 0.sp
        )
    )
}

@Composable
fun PlanletTheme(
    themeMode: ThemeMode,
    useSystemAccent: Boolean = false,
    fontScale: Float = 1.0f,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.DARK_BLUE -> true
    }
    val context = LocalContext.current
    val colorScheme = when {
        useSystemAccent && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        themeMode == ThemeMode.DARK_BLUE -> DarkBlueScheme
        darkTheme -> DarkScheme
        else -> LightScheme
    }
    val typography = remember(fontScale) { buildPlanletTypography(fontScale) }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = typography,
        content = content
    )
}

fun parseColorHexOrNull(hex: String): Color? {
    val clean = hex.trim().removePrefix("#")
    if (clean.length != 6) return null
    val rgb = clean.toLongOrNull(16) ?: return null
    return Color((0xFF000000L or rgb).toInt())
}
