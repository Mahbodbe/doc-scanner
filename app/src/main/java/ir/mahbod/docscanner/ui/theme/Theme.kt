package ir.mahbod.docscanner.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import ir.mahbod.docscanner.data.AccentColor
import ir.mahbod.docscanner.data.ThemeMode

@Composable
fun DocScannerTheme(
    themeMode: ThemeMode,
    accentColor: AccentColor,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.AMOLED -> true
    }
    val isAmoled = themeMode == ThemeMode.AMOLED
    val isMono = accentColor == AccentColor.MONOCHROME

    val basePrimary = Color(accentColor.primaryHex)
    val baseSecondary = Color(accentColor.secondaryHex)

    val colorScheme: ColorScheme = if (isDark) {
        val darkPrimary = if (isMono) Color.White else Color(
            red = (basePrimary.red + 0.35f).coerceAtMost(1f),
            green = (basePrimary.green + 0.35f).coerceAtMost(1f),
            blue = (basePrimary.blue + 0.35f).coerceAtMost(1f)
        )
        val darkOnPrimary = Color.Black
        val darkContainer = if (isMono) Color(0xFF2E2E2E) else darkPrimary.copy(alpha = 0.24f)
        val darkOnContainer = if (isMono) Color.White else darkPrimary

        val bg = if (isAmoled) Color.Black else Color(0xFF121414)
        val surf = if (isAmoled) Color.Black else Color(0xFF181A1A)
        val surfContainer = if (isAmoled) Color(0xFF0A0A0A) else Color(0xFF1E2020)
        val surfContainerHigh = if (isAmoled) Color(0xFF121212) else Color(0xFF252828)

        darkColorScheme(
            primary = darkPrimary,
            onPrimary = darkOnPrimary,
            primaryContainer = darkContainer,
            onPrimaryContainer = darkOnContainer,
            secondary = if (isMono) Color(0xFFB0B0B0) else baseSecondary,
            onSecondary = Color.Black,
            secondaryContainer = if (isMono) Color(0xFF242424) else darkContainer,
            onSecondaryContainer = if (isMono) Color.White else darkOnContainer,
            background = bg,
            onBackground = Color.White,
            surface = surf,
            onSurface = Color.White,
            surfaceVariant = surfContainerHigh,
            onSurfaceVariant = Color(0xFFB8B8B8),
            surfaceContainerLowest = bg,
            surfaceContainerLow = surf,
            surfaceContainer = surfContainer,
            surfaceContainerHigh = surfContainerHigh,
            surfaceContainerHighest = Color(0xFF1C1C1C),
            outline = Color(0xFF444444)
        )
    } else {
        val lightPrimary = if (isMono) Color(0xFF111111) else basePrimary
        val lightContainer = if (isMono) Color(0xFFE2E2E2) else lightPrimary.copy(alpha = 0.14f)
        val lightOnContainer = if (isMono) Color(0xFF111111) else lightPrimary

        lightColorScheme(
            primary = lightPrimary,
            onPrimary = Color.White,
            primaryContainer = lightContainer,
            onPrimaryContainer = lightOnContainer,
            secondary = if (isMono) Color(0xFF555555) else baseSecondary,
            onSecondary = Color.White,
            secondaryContainer = if (isMono) Color(0xFFEEEEEE) else lightContainer,
            onSecondaryContainer = lightOnContainer,
            background = Color(0xFFF6F7F8),
            surface = Color.White,
            surfaceContainer = Color(0xFFF0F1F2),
            surfaceContainerHigh = Color(0xFFE8EAEC)
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
