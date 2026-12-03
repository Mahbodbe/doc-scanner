package ir.mahbod.docscanner.data

import android.content.Context
import android.net.Uri

enum class AppTheme(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
    AMOLED("AMOLED"),
    TEAL("Ocean Teal"),
    PURPLE_GOLD("Royal Purple"),
    EMERALD("Emerald"),
    CRIMSON("Crimson")
}

enum class ScanQuality(val label: String, val jpegQuality: Int, val maxDim: Int) {
    LOW("Low (Small)", 65, 1200),
    MEDIUM("Medium", 80, 1800),
    HIGH("High", 92, 2400),
    ORIGINAL("Max", 100, 3600)
}

class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("docscanner_settings", Context.MODE_PRIVATE)

    fun getTheme(): AppTheme {
        val name = prefs.getString("theme", AppTheme.TEAL.name) ?: AppTheme.TEAL.name
        return runCatching { AppTheme.valueOf(name) }.getOrDefault(AppTheme.TEAL)
    }

    fun setTheme(theme: AppTheme) {
        prefs.edit().putString("theme", theme.name).apply()
    }

    fun getQuality(): ScanQuality {
        val name = prefs.getString("quality", ScanQuality.HIGH.name) ?: ScanQuality.HIGH.name
        return runCatching { ScanQuality.valueOf(name) }.getOrDefault(ScanQuality.HIGH)
    }

    fun setQuality(quality: ScanQuality) {
        prefs.edit().putString("quality", quality.name).apply()
    }

    fun getBatchIntervalSeconds(): Int {
        return prefs.getInt("batch_interval", 3).coerceIn(1, 15)
    }

    fun setBatchIntervalSeconds(seconds: Int) {
        prefs.edit().putInt("batch_interval", seconds.coerceIn(1, 15)).apply()
    }

    fun getSaveTreeUri(): Uri? {
        val str = prefs.getString("save_tree_uri", null) ?: return null
        return runCatching { Uri.parse(str) }.getOrNull()
    }

    fun setSaveTreeUri(uri: Uri?) {
        prefs.edit().putString("save_tree_uri", uri?.toString()).apply()
    }
}
