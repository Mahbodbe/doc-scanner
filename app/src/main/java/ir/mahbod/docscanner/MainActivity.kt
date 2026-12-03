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
            var currentTheme by remember { mutableStateOf(settings.getTheme()) }

            DocScannerTheme(appTheme = currentTheme) {
                DocScannerApp(
                    settings = settings,
                    currentTheme = currentTheme,
                    onThemeChange = { newTheme ->
                        settings.setTheme(newTheme)
                        currentTheme = newTheme
                    }
                )
            }
        }
    }
}
