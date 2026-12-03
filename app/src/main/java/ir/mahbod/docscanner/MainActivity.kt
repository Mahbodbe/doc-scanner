package ir.mahbod.docscanner

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import ir.mahbod.docscanner.data.AppSettings
import ir.mahbod.docscanner.ui.DocScannerApp
import ir.mahbod.docscanner.ui.theme.DocScannerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settings = remember { AppSettings(this) }
            var themeMode by remember { mutableStateOf(settings.getThemeMode()) }
            var accentColor by remember { mutableStateOf(settings.getAccentColor()) }

            DocScannerTheme(themeMode = themeMode, accentColor = accentColor) {
                DocScannerApp(
                    settings = settings,
                    currentThemeMode = themeMode,
                    onThemeModeChange = {
                        settings.setThemeMode(it)
                        themeMode = it
                    },
                    currentAccentColor = accentColor,
                    onAccentColorChange = {
                        settings.setAccentColor(it)
                        accentColor = it
                    }
                )
            }
        }
    }
}
