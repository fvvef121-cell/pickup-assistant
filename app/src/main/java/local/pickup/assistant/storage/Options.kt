package local.pickup.assistant.storage

import android.content.Context
import androidx.core.content.edit

internal enum class ThemeMode(val title: String) { SYSTEM("随系统"), LIGHT("浅色"), DARK("深色") }

internal data class Options(val auto: Boolean = false, val days: Int = 7, val theme: ThemeMode = ThemeMode.SYSTEM)

internal fun Context.options(): Options {
    val prefs = getSharedPreferences("pickup_ui", Context.MODE_PRIVATE)
    return Options(prefs.getBoolean("auto", false), prefs.getInt("days", 7).takeIf { it in listOf(1,7,30) } ?: 7,
        ThemeMode.entries.getOrNull(prefs.getInt("theme", 0)) ?: ThemeMode.SYSTEM)
}

internal fun Context.setOptions(value: Options) {
    getSharedPreferences("pickup_ui", Context.MODE_PRIVATE).edit {
        putBoolean("auto", value.auto)
        putInt("days", value.days)
        putInt("theme", value.theme.ordinal)
    }
}
