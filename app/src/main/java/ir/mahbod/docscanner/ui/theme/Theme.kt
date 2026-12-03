package ir.mahbod.docscanner.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import ir.mahbod.docscanner.data.AppTheme

private val TealLight = lightColorScheme(
    primary = Color(0xFF006A6A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF6FF7F6),
    onPrimaryContainer = Color(0xFF002020),
    secondary = Color(0xFF4A6363),
    background = Color(0xFFF6FAFA),
    surface = Color.White
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF4CDADA),
    onPrimary = Color(0xFF003737),
    primaryContainer = Color(0xFF004F4F),
    onPrimaryContainer = Color(0xFF6FF7F6),
    background = Color(0xFF121414),
    surface = Color(0xFF1A1D1D)
)

private val AmoledScheme = darkColorScheme(
    primary = Color(0xFF4CDADA),
    onPrimary = Color(0xFF003737),
    primaryContainer = Color(0xFF004F4F),
    onPrimaryContainer = Color(0xFF6FF7F6),
    background = Color.Black,
    surface = Color(0xFF0B0B0B),
    surfaceVariant = Color(0xFF161616)
)

private val PurpleGoldScheme = lightColorScheme(
    primary = Color(0xFF6809A2),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF2DAFF),
    onPrimaryContainer = Color(0xFF280045),
    secondary = Color(0xFFFFB800),
    onSecondary = Color(0xFF140321),
    background = Color(0xFFFBF8FD),
    surface = Color.White
)

private val EmeraldScheme = lightColorScheme(
    primary = Color(0xFF006C4C),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF89F8C7),
    onPrimaryContainer = Color(0xFF002114),
    secondary = Color(0xFF4D6357),
    background = Color(0xFFF5FBF7),
    surface = Color.White
)

private val CrimsonScheme = lightColorScheme(
    primary = Color(0xFFB3261E),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF9DEDC),
    onPrimaryContainer = Color(0xFF410E0B),
    secondary = Color(0xFF775652),
    background = Color(0xFFFFF8F7),
    surface = Color.White
)

@Composable
fun DocScannerTheme(
    appTheme: AppTheme,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val isDark = isSystemInDarkTheme()

    val colorScheme: ColorScheme = when (appTheme) {
        AppTheme.SYSTEM -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else {
                if (isDark) DarkScheme else TealLight
            }
        }
        AppTheme.LIGHT -> lightColorScheme()
        AppTheme.DARK -> DarkScheme
        AppTheme.AMOLED -> AmoledScheme
        AppTheme.TEAL -> TealLight
        AppTheme.PURPLE_GOLD -> PurpleGoldScheme
        AppTheme.EMERALD -> EmeraldScheme
        AppTheme.CRIMSON -> CrimsonScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
