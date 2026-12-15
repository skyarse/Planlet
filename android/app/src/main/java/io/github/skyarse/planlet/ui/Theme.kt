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
    val PrimaryBlue = Color(0xFF2563EB)
    val Priority1 = Color(0xFFDC2626)
    val Priority2 = Color(0xFFEA580C)
    val Priority3 = Color(0xFF2563EB)
    val Priority4 = Color(0xFF64748B)

    val OverdueRed = Color(0xFFDC2626)
    val TodayGreen = Color(0xFF16A34A)

    val InboxAccent = Color(0xFF2563EB)
    val TodayAccent = Color(0xFF16A34A)
    val UpcomingAccent = Color(0xFF9333EA)
    val LabelsAccent = Color(0xFFB45309)
    val CompletedAccent = Color(0xFFEA580C)
    val AllTasksAccent = Color(0xFF0284C7)

    val ProjectPalette = listOf(
        "#2563EB", "#16A34A", "#EA580C", "#DC2626",
        "#9333EA", "#0891B2", "#CA8A04", "#DB2777"
    )
}

private val LightScheme = lightColorScheme(
    primary = PlanletColors.PrimaryBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = Color(0xFF475569),
    surface = Color(0xFFFAFAFC),
    background = Color(0xFFFAFAFC)
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF60A5FA),
    onPrimary = Color(0xFF0F172A),
    primaryContainer = Color(0xFF1E3A8A),
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = Color(0xFF94A3B8),
    surface = Color(0xFF111318),
    background = Color(0xFF111318)
)

/**
 * Single consistent typography scale for the whole app:
 * uniform SansSerif family, clean letterSpacing, and uniform fontScale multiplier.
 */
fun buildPlanletTypography(scale: Float): Typography {
    val s = scale.coerceIn(0.8f, 1.4f)
    val family = FontFamily.SansSerif
    return Typography(
        titleLarge = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.SemiBold,
            fontSize = (18f * s).sp,
            lineHeight = (24f * s).sp,
            letterSpacing = 0.sp
        ),
        titleMedium = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.SemiBold,
            fontSize = (16f * s).sp,
            lineHeight = (22f * s).sp,
            letterSpacing = 0.sp
        ),
        titleSmall = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.SemiBold,
            fontSize = (13.5f * s).sp,
            lineHeight = (18f * s).sp,
            letterSpacing = 0.sp
        ),
        bodyLarge = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Normal,
            fontSize = (14.5f * s).sp,
            lineHeight = (19.5f * s).sp,
            letterSpacing = 0.sp
        ),
        bodyMedium = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Normal,
            fontSize = (13.5f * s).sp,
            lineHeight = (18f * s).sp,
            letterSpacing = 0.sp
        ),
        bodySmall = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Normal,
            fontSize = (12f * s).sp,
            lineHeight = (16f * s).sp,
            letterSpacing = 0.sp
        ),
        labelLarge = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Medium,
            fontSize = (13f * s).sp,
            lineHeight = (17f * s).sp,
            letterSpacing = 0.sp
        ),
        labelMedium = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Medium,
            fontSize = (12f * s).sp,
            lineHeight = (16f * s).sp,
            letterSpacing = 0.sp
        ),
        labelSmall = TextStyle(
            fontFamily = family,
            fontWeight = FontWeight.Medium,
            fontSize = (11f * s).sp,
            lineHeight = (14.5f * s).sp,
            letterSpacing = 0.sp
        )
    )
}

@Composable
fun PlanletTheme(
    themeMode: ThemeMode,
    useSystemAccent: Boolean = true,
    fontScale: Float = 1.0f,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val colorScheme = when {
        useSystemAccent && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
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
