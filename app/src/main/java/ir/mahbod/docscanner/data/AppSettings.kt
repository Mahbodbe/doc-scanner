package ir.mahbod.docscanner.data

import android.content.Context
import android.net.Uri

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
    AMOLED("AMOLED")
}

enum class AccentColor(val label: String, val primaryHex: Long, val secondaryHex: Long) {
    TEAL("Teal", 0xFF006A6A, 0xFF4A6363),
    PURPLE_GOLD("Purple & Gold", 0xFF6809A2, 0xFFFFB800),
    EMERALD("Emerald", 0xFF006C4C, 0xFF4D6357),
    CRIMSON("Crimson", 0xFFB3261E, 0xFF775652),
    BLUE("Ocean Blue", 0xFF0061A4, 0xFF535F70),
    AMBER("Amber", 0xFF8C5000, 0xFF725A42),
    MONOCHROME("Black & White", 0xFF1A1A1A, 0xFF757575)
}

enum class ScanQuality(val label: String, val jpegQuality: Int, val maxDim: Int) {
    LOW("Low (Small)", 65, 1200),
    MEDIUM("Medium", 80, 1800),
    HIGH("High", 92, 2400),
    ORIGINAL("Max", 100, 3600)
}

class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("docscanner_settings", Context.MODE_PRIVATE)

    fun getThemeMode(): ThemeMode {
        val name = prefs.getString("theme_mode", ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name
        return runCatching { ThemeMode.valueOf(name) }.getOrDefault(ThemeMode.SYSTEM)
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString("theme_mode", mode.name).apply()
    }

    fun getAccentColor(): AccentColor {
        val name = prefs.getString("accent_color", AccentColor.TEAL.name) ?: AccentColor.TEAL.name
        return runCatching { AccentColor.valueOf(name) }.getOrDefault(AccentColor.TEAL)
    }

    fun setAccentColor(accent: AccentColor) {
        prefs.edit().putString("accent_color", accent.name).apply()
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
