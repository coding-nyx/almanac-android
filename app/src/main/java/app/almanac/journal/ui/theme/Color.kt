package app.almanac.journal.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import app.almanac.journal.ink.InkColorToken
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

@Immutable
data class AlmanacExtras(
    val bgEditorSheet: Color,
    val bgSubtle: Color,
    val bgElevated: Color,
    val canvas: Color,
    val canvasRule: Color,
    val faint: Color,
    val positive: Color,
    val warn: Color,
    val accentLock: Color,
    val accentLockContainer: Color,
    val accentLockBorder: Color,
    val dockGlassFill: Color,
    val dockBorder: Color,
    val dockSpecularRim: Color,
    val penInk: Color,
    val penTeal: Color,
    val penAmber: Color,
    val penCrimson: Color,
)

object AlmanacColors {
    // Warm Archival Paper (Light)
    val LightPaper = Color(0xFFF7F5F0)
    val LightEditorSheet = Color(0xFFFBF9F5)
    val LightSubtle = Color(0xFFF2EFEB)
    val LightSurface = Color(0xFFFFFFFF)
    val LightElevated = Color(0xFFEAE6DF)
    val LightInk = Color(0xFF1C1917)
    val LightMuted = Color(0xFF57534E)
    val LightFaint = Color(0xFF6E665C)
    val LightLine = Color(0xFFE2DDD5)
    val LightLineStrong = Color(0xFFC5BCAD)
    val LightAccent = Color(0xFF1B5E68)
    val LightOnAccent = Color(0xFFF7FBFC)
    val LightAccentSoft = Color(0xFFE4F0F1)
    val LightAccentContainerText = Color(0xFF144B53)
    val LightPositive = Color(0xFF1E6B4F)
    val LightWarn = Color(0xFF85581A)
    val LightLock = Color(0xFF85581A)
    val LightLockContainer = Color(0xFFFAF3E8)
    val LightLockBorder = Color(0xFFE6D7BD)
    val LightDanger = Color(0xFFB3261E)
    val LightDangerContainer = Color(0xFFF9DEDC)
    val LightCanvas = Color(0xFFFCF9F2)
    val LightCanvasRule = Color(0xFFE4DEC8)
    val LightDockGlassFill = Color(0xE6FAF7F2)
    val LightDockBorder = Color(0xFFD8CFC0)
    val LightDockSpecularRim = Color(0xF0FFFFFF)

    // Mineral Obsidian (Dark)
    val DarkPaper = Color(0xFF121210)
    val DarkEditorSheet = Color(0xFF161614)
    val DarkSubtle = Color(0xFF191917)
    val DarkSurface = Color(0xFF1F1E1C)
    val DarkElevated = Color(0xFF282A26)
    val DarkInk = Color(0xFFEFECE6)
    val DarkMuted = Color(0xFFB8B2A7)
    val DarkFaint = Color(0xFF8E887E)
    val DarkLine = Color(0xFF2D2C28)
    val DarkLineStrong = Color(0xFF46433D)
    val DarkAccent = Color(0xFF6FC2CE)
    val DarkOnAccent = Color(0xFF09181B)
    val DarkAccentSoft = Color(0xFF152B2F)
    val DarkAccentContainerText = Color(0xFF8CD0DA)
    val DarkPositive = Color(0xFF5BC49B)
    val DarkWarn = Color(0xFFE0AE5B)
    val DarkLock = Color(0xFFE0AE5B)
    val DarkLockContainer = Color(0xFF2B2111)
    val DarkLockBorder = Color(0xFF4A381C)
    val DarkDanger = Color(0xFFF28B82)
    val DarkDangerContainer = Color(0xFF531915)
    val DarkCanvas = Color(0xFF131412)
    val DarkCanvasRule = Color(0xFF282A26)
    val DarkDockGlassFill = Color(0xE620231F)
    val DarkDockBorder = Color(0xFF383C35)
    val DarkDockSpecularRim = Color(0x26FFFFFF)

    // True-OLED
    val OledPaper = Color(0xFF000000)
    val OledEditorSheet = Color(0xFF050505)
    val OledSubtle = Color(0xFF0A0B0A)
    val OledSurface = Color(0xFF0C0D0C)
    val OledElevated = Color(0xFF141614)
    val OledInk = Color(0xFFDCD8D0)
    val OledMuted = Color(0xFFA19C93)
    val OledFaint = Color(0xFF8E887E)
    val OledLine = Color(0xFF222520)
    val OledLineStrong = Color(0xFF3F423C)
    val OledAccent = Color(0xFF5EB3BF)
    val OledOnAccent = Color(0xFF071517)
    val OledAccentSoft = Color(0xFF0E2125)
    val OledAccentContainerText = Color(0xFF84CAD4)
    val OledPositive = Color(0xFF52B890)
    val OledWarn = Color(0xFFDDA74F)
    val OledLock = Color(0xFFDDA74F)
    val OledLockContainer = Color(0xFF211709)
    val OledLockBorder = Color(0xFF3D2B10)
    val OledDanger = Color(0xFFE57A71)
    val OledDangerContainer = Color(0xFF401310)
    val OledCanvas = Color(0xFF050505)
    val OledCanvasRule = Color(0xFF1E211E)
    val OledDockGlassFill = Color(0xEB0C0D0C)
    val OledDockBorder = Color(0xFF262A24)
    val OledDockSpecularRim = Color(0x1FFFFFFF)

    // 4 Semantic Ink ARGB pairs (WCAG >= 4.5:1 verified on LightCanvas / DarkCanvas / OledCanvas)
    const val LIGHT_PEN_INK_ARGB: Int = 0xFF1A2024.toInt()
    const val LIGHT_PEN_TEAL_ARGB: Int = 0xFF145A64.toInt()
    const val LIGHT_PEN_AMBER_ARGB: Int = 0xFF8F510A.toInt()
    const val LIGHT_PEN_CRIMSON_ARGB: Int = 0xFF9E2A35.toInt()

    const val DARK_PEN_INK_ARGB: Int = 0xFFEBF0F2.toInt()
    const val DARK_PEN_TEAL_ARGB: Int = 0xFF6FC2CE.toInt()
    const val DARK_PEN_AMBER_ARGB: Int = 0xFFEAB159.toInt()
    const val DARK_PEN_CRIMSON_ARGB: Int = 0xFFF0808A.toInt()

    fun inkArgb(token: InkColorToken, dark: Boolean): Int = when (token) {
        InkColorToken.INK -> if (dark) DARK_PEN_INK_ARGB else LIGHT_PEN_INK_ARGB
        InkColorToken.TEAL -> if (dark) DARK_PEN_TEAL_ARGB else LIGHT_PEN_TEAL_ARGB
        InkColorToken.AMBER -> if (dark) DARK_PEN_AMBER_ARGB else LIGHT_PEN_AMBER_ARGB
        InkColorToken.CRIMSON -> if (dark) DARK_PEN_CRIMSON_ARGB else LIGHT_PEN_CRIMSON_ARGB
    }

    fun relativeLuminance(argb: Int): Double {
        fun channel(c: Int): Double {
            val s = c / 255.0
            return if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        val r = channel((argb ushr 16) and 0xFF)
        val g = channel((argb ushr 8) and 0xFF)
        val b = channel(argb and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    fun contrast(fgArgb: Int, bgArgb: Int): Double {
        val l1 = relativeLuminance(fgArgb)
        val l2 = relativeLuminance(bgArgb)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }
}

object AlmanacInkPalette {
    fun resolve(token: InkColorToken, darkPaper: Boolean): Color =
        Color(AlmanacColors.inkArgb(token, dark = darkPaper))
}

val LightAlmanacColors = lightColorScheme(
    background = AlmanacColors.LightPaper,
    onBackground = AlmanacColors.LightInk,
    surface = AlmanacColors.LightSurface,
    onSurface = AlmanacColors.LightInk,
    surfaceVariant = AlmanacColors.LightSubtle,
    onSurfaceVariant = AlmanacColors.LightMuted,
    surfaceContainerLowest = AlmanacColors.LightEditorSheet,
    surfaceContainerLow = AlmanacColors.LightSubtle,
    surfaceContainer = AlmanacColors.LightSurface,
    surfaceContainerHigh = AlmanacColors.LightElevated,
    surfaceContainerHighest = AlmanacColors.LightLine,
    surfaceTint = Color.Transparent,
    primary = AlmanacColors.LightAccent,
    onPrimary = AlmanacColors.LightOnAccent,
    primaryContainer = AlmanacColors.LightAccentSoft,
    onPrimaryContainer = AlmanacColors.LightAccentContainerText,
    secondary = AlmanacColors.LightPositive,
    onSecondary = AlmanacColors.LightOnAccent,
    secondaryContainer = Color(0xFFE2F1EB),
    onSecondaryContainer = Color(0xFF154D38),
    tertiary = AlmanacColors.LightLock,
    onTertiary = AlmanacColors.LightSurface,
    tertiaryContainer = AlmanacColors.LightLockContainer,
    onTertiaryContainer = AlmanacColors.LightLock,
    error = AlmanacColors.LightDanger,
    onError = AlmanacColors.LightSurface,
    errorContainer = AlmanacColors.LightDangerContainer,
    onErrorContainer = AlmanacColors.LightDanger,
    outline = AlmanacColors.LightLineStrong,
    outlineVariant = AlmanacColors.LightLine,
)

val DarkAlmanacColors = darkColorScheme(
    background = AlmanacColors.DarkPaper,
    onBackground = AlmanacColors.DarkInk,
    surface = AlmanacColors.DarkSurface,
    onSurface = AlmanacColors.DarkInk,
    surfaceVariant = AlmanacColors.DarkSubtle,
    onSurfaceVariant = AlmanacColors.DarkMuted,
    surfaceContainerLowest = AlmanacColors.DarkEditorSheet,
    surfaceContainerLow = AlmanacColors.DarkSubtle,
    surfaceContainer = AlmanacColors.DarkSurface,
    surfaceContainerHigh = AlmanacColors.DarkElevated,
    surfaceContainerHighest = AlmanacColors.DarkLine,
    surfaceTint = Color.Transparent,
    primary = AlmanacColors.DarkAccent,
    onPrimary = AlmanacColors.DarkOnAccent,
    primaryContainer = AlmanacColors.DarkAccentSoft,
    onPrimaryContainer = AlmanacColors.DarkAccentContainerText,
    secondary = AlmanacColors.DarkPositive,
    onSecondary = Color(0xFF072117),
    secondaryContainer = Color(0xFF143127),
    onSecondaryContainer = Color(0xFF86D9B8),
    tertiary = AlmanacColors.DarkLock,
    onTertiary = Color(0xFF261602),
    tertiaryContainer = AlmanacColors.DarkLockContainer,
    onTertiaryContainer = AlmanacColors.DarkLock,
    error = AlmanacColors.DarkDanger,
    onError = Color(0xFF2B0A0A),
    errorContainer = AlmanacColors.DarkDangerContainer,
    onErrorContainer = AlmanacColors.DarkDanger,
    outline = AlmanacColors.DarkLineStrong,
    outlineVariant = AlmanacColors.DarkLine,
)

val OledAlmanacColors = darkColorScheme(
    background = AlmanacColors.OledPaper,
    onBackground = AlmanacColors.OledInk,
    surface = AlmanacColors.OledSurface,
    onSurface = AlmanacColors.OledInk,
    surfaceVariant = AlmanacColors.OledSubtle,
    onSurfaceVariant = AlmanacColors.OledMuted,
    surfaceContainerLowest = AlmanacColors.OledEditorSheet,
    surfaceContainerLow = AlmanacColors.OledSubtle,
    surfaceContainer = AlmanacColors.OledSurface,
    surfaceContainerHigh = AlmanacColors.OledElevated,
    surfaceContainerHighest = AlmanacColors.OledLine,
    surfaceTint = Color.Transparent,
    primary = AlmanacColors.OledAccent,
    onPrimary = AlmanacColors.OledOnAccent,
    primaryContainer = AlmanacColors.OledAccentSoft,
    onPrimaryContainer = AlmanacColors.OledAccentContainerText,
    secondary = AlmanacColors.OledPositive,
    onSecondary = Color(0xFF051C14),
    secondaryContainer = Color(0xFF0E2920),
    onSecondaryContainer = Color(0xFF7FD1AF),
    tertiary = AlmanacColors.OledLock,
    onTertiary = Color(0xFF1E1202),
    tertiaryContainer = AlmanacColors.OledLockContainer,
    onTertiaryContainer = AlmanacColors.OledLock,
    error = AlmanacColors.OledDanger,
    onError = Color(0xFF260808),
    errorContainer = AlmanacColors.OledDangerContainer,
    onErrorContainer = AlmanacColors.OledDanger,
    outline = AlmanacColors.OledLineStrong,
    outlineVariant = AlmanacColors.OledLine,
)

val LightAlmanacExtras = AlmanacExtras(
    bgEditorSheet = AlmanacColors.LightEditorSheet,
    bgSubtle = AlmanacColors.LightSubtle,
    bgElevated = AlmanacColors.LightElevated,
    canvas = AlmanacColors.LightCanvas,
    canvasRule = AlmanacColors.LightCanvasRule,
    faint = AlmanacColors.LightFaint,
    positive = AlmanacColors.LightPositive,
    warn = AlmanacColors.LightWarn,
    accentLock = AlmanacColors.LightLock,
    accentLockContainer = AlmanacColors.LightLockContainer,
    accentLockBorder = AlmanacColors.LightLockBorder,
    dockGlassFill = AlmanacColors.LightDockGlassFill,
    dockBorder = AlmanacColors.LightDockBorder,
    dockSpecularRim = AlmanacColors.LightDockSpecularRim,
    penInk = Color(AlmanacColors.LIGHT_PEN_INK_ARGB),
    penTeal = Color(AlmanacColors.LIGHT_PEN_TEAL_ARGB),
    penAmber = Color(AlmanacColors.LIGHT_PEN_AMBER_ARGB),
    penCrimson = Color(AlmanacColors.LIGHT_PEN_CRIMSON_ARGB),
)

val DarkAlmanacExtras = AlmanacExtras(
    bgEditorSheet = AlmanacColors.DarkEditorSheet,
    bgSubtle = AlmanacColors.DarkSubtle,
    bgElevated = AlmanacColors.DarkElevated,
    canvas = AlmanacColors.DarkCanvas,
    canvasRule = AlmanacColors.DarkCanvasRule,
    faint = AlmanacColors.DarkFaint,
    positive = AlmanacColors.DarkPositive,
    warn = AlmanacColors.DarkWarn,
    accentLock = AlmanacColors.DarkLock,
    accentLockContainer = AlmanacColors.DarkLockContainer,
    accentLockBorder = AlmanacColors.DarkLockBorder,
    dockGlassFill = AlmanacColors.DarkDockGlassFill,
    dockBorder = AlmanacColors.DarkDockBorder,
    dockSpecularRim = AlmanacColors.DarkDockSpecularRim,
    penInk = Color(AlmanacColors.DARK_PEN_INK_ARGB),
    penTeal = Color(AlmanacColors.DARK_PEN_TEAL_ARGB),
    penAmber = Color(AlmanacColors.DARK_PEN_AMBER_ARGB),
    penCrimson = Color(AlmanacColors.DARK_PEN_CRIMSON_ARGB),
)

val OledAlmanacExtras = AlmanacExtras(
    bgEditorSheet = AlmanacColors.OledEditorSheet,
    bgSubtle = AlmanacColors.OledSubtle,
    bgElevated = AlmanacColors.OledElevated,
    canvas = AlmanacColors.OledCanvas,
    canvasRule = AlmanacColors.OledCanvasRule,
    faint = AlmanacColors.OledFaint,
    positive = AlmanacColors.OledPositive,
    warn = AlmanacColors.OledWarn,
    accentLock = AlmanacColors.OledLock,
    accentLockContainer = AlmanacColors.OledLockContainer,
    accentLockBorder = AlmanacColors.OledLockBorder,
    dockGlassFill = AlmanacColors.OledDockGlassFill,
    dockBorder = AlmanacColors.OledDockBorder,
    dockSpecularRim = AlmanacColors.OledDockSpecularRim,
    penInk = Color(AlmanacColors.DARK_PEN_INK_ARGB),
    penTeal = Color(AlmanacColors.DARK_PEN_TEAL_ARGB),
    penAmber = Color(AlmanacColors.DARK_PEN_AMBER_ARGB),
    penCrimson = Color(AlmanacColors.DARK_PEN_CRIMSON_ARGB),
)
