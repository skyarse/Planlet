package io.github.skyarse.planlet.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import io.github.skyarse.planlet.data.ThemeMode

object PlanletColors {
    val PrimaryBlue = Color(0xFF2563EB)
    val Priority1 = Color(0xFFDC2626)
    val Priority2 = Color(0xFFEA580C)
    val Priority3 = Color(0xFF2563EB)
    val Priority4 = Color(0xFF64748B)

    val OverdueRed = Color(0xFFDC2626)
    val TodayGreen = Color(0xFF16A34A)

    // Sidebar quick-filter card tints matching Planlet desktop
    val InboxLight = Color(0xFFDBEAFE)
    val InboxAccent = Color(0xFF2563EB)
    val TodayLight = Color(0xFFDCFCE7)
    val TodayAccent = Color(0xFF16A34A)
    val UpcomingLight = Color(0xFFF3E8FF)
    val UpcomingAccent = Color(0xFF9333EA)
    val LabelsLight = Color(0xFFFEF3C7)
    val LabelsAccent = Color(0xFFB45309)
    val CompletedLight = Color(0xFFFFEDD5)
    val CompletedAccent = Color(0xFFEA580C)
    val AllTasksLight = Color(0xFFE0F2FE)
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

@Composable
fun PlanletTheme(
    themeMode: ThemeMode,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val colorScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkScheme
        else -> LightScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}

fun parseColorHexOrNull(hex: String): Color? {
    val clean = hex.trim().removePrefix("#")
    if (clean.length != 6) return null
    val rgb = clean.toLongOrNull(16) ?: return null
    return Color((0xFF000000L or rgb).toInt())
}
