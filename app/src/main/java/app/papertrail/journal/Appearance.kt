package app.papertrail.journal

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color

/** Device-local preference, deliberately separate from journal content and backups. */
object Appearance {
    enum class Mode { SYSTEM, LIGHT, DARK }
    private const val FILE = "appearance"
    private const val KEY = "theme_mode"
    fun mode(context: Context): Mode = runCatching {
        Mode.valueOf(context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, Mode.SYSTEM.name)!!)
    }.getOrDefault(Mode.SYSTEM)
    fun save(context: Context, mode: Mode): Boolean = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        .edit().putString(KEY, mode.name).commit()
    fun isDark(context: Context): Boolean = isDark(mode(context), context.resources.configuration.uiMode)
    fun isDark(mode: Mode, uiMode: Int): Boolean = when (mode) {
        Mode.DARK -> true
        Mode.LIGHT -> false
        Mode.SYSTEM -> uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    }
    data class Palette(val background: Int, val surface: Int, val accent: Int, val text: Int, val muted: Int, val onAccent: Int)
    fun palette(dark: Boolean): Palette = if (dark) Palette(
        Color.rgb(29,23,31), Color.rgb(43,34,46), Color.rgb(229,179,207),
        Color.rgb(249,237,245), Color.rgb(197,176,193), Color.rgb(54,26,46)
    ) else Palette(
        Color.rgb(253,248,246), Color.rgb(255,253,252), Color.rgb(133,66,102),
        Color.rgb(54,39,53), Color.rgb(111,91,108), Color.WHITE
    )
}
