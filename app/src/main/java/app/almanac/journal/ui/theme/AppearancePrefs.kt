package app.almanac.journal.ui.theme

import android.content.Context
import android.content.res.Configuration

object AppearancePrefs {
    private const val PREFS_NAME = "almanac_appearance"
    private const val KEY_MODE = "mode"

    enum class Mode(val wire: String) {
        SYSTEM("system"),
        LIGHT("light"),
        DARK("dark"),
        OLED("oled"),
        ;

        companion object {
            fun fromWire(value: String?): Mode =
                entries.firstOrNull { it.wire == value } ?: SYSTEM
        }
    }

    fun mode(context: Context): Mode {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = runCatching { prefs.getString(KEY_MODE, Mode.SYSTEM.wire) }.getOrNull()
        return Mode.fromWire(raw)
    }

    fun save(context: Context, mode: Mode): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.edit().putString(KEY_MODE, mode.wire).commit()
    }

    fun isDark(mode: Mode, uiMode: Int): Boolean = when (mode) {
        Mode.SYSTEM -> (uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        Mode.LIGHT -> false
        Mode.DARK, Mode.OLED -> true
    }

    fun isOled(mode: Mode): Boolean = mode == Mode.OLED
}
